package com.charmera.app.data.media

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.CancellationSignal
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.core.avi.AviDemuxer
import com.charmera.core.avi.AviParseResult
import com.charmera.core.exif.JpegOrientation
import com.charmera.core.gallery.FocalPoint
import com.charmera.core.gallery.SmartCropFocalPoint
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.lang.ref.WeakReference
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Memory-bounded, LIFO-prioritized asynchronous thumbnail decoder for JPEG photos, synced phone
 * `.mp4` videos, and raw Charmera MJPEG `.avi` clips (via [AviDemuxer.extractFirstThumbnailJpeg]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ThumbnailLoader(
  private val context: Context,
) {
  private val decodeConcurrency = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
  private val thumbDispatcher = Dispatchers.IO.limitedParallelism(decodeConcurrency)
  private val fullPhotoDispatcher = Dispatchers.IO.limitedParallelism(2)
  private val thumbLimiter = LifoLimiter(decodeConcurrency)

  private val totalCacheKb = imageCacheKilobytes(Runtime.getRuntime().maxMemory())
  private val fullCacheKb = (totalCacheKb / 4).coerceAtLeast(1)
  private val thumbCacheKb = (totalCacheKb - fullCacheKb).coerceAtLeast(1)

  // Separate thumbnail and full-photo caches so swiping in the viewer never evicts gallery tiles.
  private val thumbCache = object : LruCache<String, ImageBitmap>(thumbCacheKb) {
    override fun sizeOf(key: String, value: ImageBitmap): Int = imageKilobytes(value)
  }
  private val fullCache = object : LruCache<String, ImageBitmap>(fullCacheKb) {
    override fun sizeOf(key: String, value: ImageBitmap): Int = imageKilobytes(value)
  }

  // The size each thumbnail was made for, since a small one looks blurry in a large tile
  private val thumbnailPx = LruCache<String, Int>(10_000)
  private val focalCache = LruCache<String, FocalPoint>(10_000)
  private val revisions = mutableStateMapOf<String, Int>()

  init {
    registerMemoryTrimCallback(context.applicationContext, this)
  }

  fun getCached(uriString: String): ImageBitmap? = thumbCache.get(uriString)

  fun getCachedFocalPoint(uriString: String): FocalPoint? = focalCache.get(uriString)

  fun getCachedFullPhoto(uriString: String): ImageBitmap? = fullCache.get(uriString)

  /** Releases cached full-screen bitmaps and shrinks the thumbnail cache under memory pressure. */
  fun trimMemory(level: Int) {
    when {
      level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> {
        fullCache.evictAll()
        thumbCache.trimToSize(thumbCache.maxSize() / 4)
      }
      level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
        fullCache.evictAll()
        thumbCache.trimToSize(thumbCache.maxSize() / 2)
      }
    }
  }

  fun onLowMemory() {
    fullCache.evictAll()
    thumbCache.evictAll()
  }

  suspend fun loadFullPhoto(
    uriString: String,
    maxPx: Int = FULL_PHOTO_PX,
  ): ImageBitmap? {
    fullCache.get(uriString)?.let { return it }

    val revision = revisionOf(uriString)
    return withContext(fullPhotoDispatcher) {
      currentCoroutineContext().ensureActive()
      fullCache.get(uriString)?.let { return@withContext it }
      runCatching { decodePhoto(Uri.parse(uriString), maxPx, Bitmap.Config.ARGB_8888) }.getOrNull()
        ?.asImageBitmap()
        ?.also { if (revisionOf(uriString) == revision) fullCache.put(uriString, it) }
    }
  }

  /** Goes up each time the photo is turned, so whatever shows it knows to take the new picture. */
  fun revisionOf(uriString: String): Int = revisions[uriString] ?: 0

  /** Reads a photo again after it was turned, for full screen and for its gallery tile. */
  suspend fun reloadPhoto(uriString: String) {
    val full = withContext(fullPhotoDispatcher) {
      runCatching { decodePhoto(Uri.parse(uriString), FULL_PHOTO_PX, Bitmap.Config.ARGB_8888) }.getOrNull()
    }
    // Android refreshes its own small version a little later, so the tile gets one made here
    val small = full?.let { photo -> withContext(Dispatchers.Default) { photo.scaledTo(TILE_PHOTO_PX) } }
    focalCache.remove(uriString)
    if (full != null && small != null) {
      fullCache.put(uriString, full.asImageBitmap())
      cacheThumbnail(uriString, small.asImageBitmap(), TILE_PHOTO_PX)
      cacheFocalPoint(uriString, small)
    } else {
      fullCache.remove(uriString)
      thumbCache.remove(uriString)
      thumbnailPx.remove(uriString)
    }
    revisions[uriString] = revisionOf(uriString) + 1
  }

  suspend fun loadThumbnail(
    uriString: String,
    targetPx: Int = 360,
  ): ImageBitmap? {
    cachedThumbnail(uriString, targetPx)?.let { return it }

    return thumbLimiter.withPermit {
      cachedThumbnail(uriString, targetPx)?.let { return@withPermit it }
      withContext(thumbDispatcher) {
        currentCoroutineContext().ensureActive()
        val uri = Uri.parse(uriString)
        val decoded = runCatching {
          decodePhoto(uri, targetPx, Bitmap.Config.RGB_565)
        }.getOrNull()
        val bitmap = decoded ?: if (uri.scheme == "content" && targetPx <= 512) {
          currentCoroutineContext().ensureActive()
          runCatching {
            withCancellationSignal { signal ->
              context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), signal)
            }
          }.getOrNull()
        } else {
          null
        } ?: return@withContext null

        cacheFocalPoint(uriString, bitmap)
        val imageBitmap = bitmap.asImageBitmap()
        cacheThumbnail(uriString, imageBitmap, targetPx)
        imageBitmap
      }
    }
  }

  suspend fun loadVideoThumbnail(
    uriString: String,
    targetPx: Int = 360,
    isAvi: Boolean = false,
  ): ImageBitmap? {
    cachedThumbnail(uriString, targetPx)?.let { return it }

    return thumbLimiter.withPermit {
      cachedThumbnail(uriString, targetPx)?.let { return@withPermit it }
      withContext(thumbDispatcher) {
        currentCoroutineContext().ensureActive()
        val uri = Uri.parse(uriString)
        val isCharmeraAvi = isAvi ||
          uri.scheme == UsbMassStorageSessionManager.URI_SCHEME ||
          uriString.lowercase().endsWith(".avi")

        if (!isCharmeraAvi) {
          if (uri.scheme == "content") {
            val fastThumb = runCatching {
              withCancellationSignal { signal ->
                context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), signal)
              }
            }.getOrNull()
            if (fastThumb != null) {
              cacheFocalPoint(uriString, fastThumb)
              val imageBitmap = fastThumb.asImageBitmap()
              cacheThumbnail(uriString, imageBitmap, targetPx)
              return@withContext imageBitmap
            }
          }

          currentCoroutineContext().ensureActive()
          val retriever = MediaMetadataRetriever()
          try {
            retriever.setDataSource(context, uri)
            val frame = retriever.getScaledFrameAtTime(
              0L,
              MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
              targetPx,
              targetPx,
            )
            if (frame != null) {
              cacheFocalPoint(uriString, frame)
              val imageBitmap = frame.asImageBitmap()
              cacheThumbnail(uriString, imageBitmap, targetPx)
              return@withContext imageBitmap
            }
          } catch (_: Exception) {
            // Fall through to null when a video cannot provide a frame
          } finally {
            try {
              retriever.release()
            } catch (_: Exception) {
              // Ignore release errors on broken streams
            }
          }
          return@withContext null
        }

        runCatching {
          UriByteSource.openReadOnly(context, uriString)?.use { source ->
            val parsed = AviDemuxer.parse(source) as? AviParseResult.Success ?: return@use null
            val frameJpeg = AviDemuxer.extractFirstThumbnailJpeg(source, parsed.index) ?: return@use null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(frameJpeg, 0, frameJpeg.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null

            val decodeOpts = BitmapFactory.Options().apply {
              inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
              inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bitmap = BitmapFactory.decodeByteArray(frameJpeg, 0, frameJpeg.size, decodeOpts)
              ?: return@use null

            cacheFocalPoint(uriString, bitmap)
            val imageBitmap = bitmap.asImageBitmap()
            cacheThumbnail(uriString, imageBitmap, targetPx)
            imageBitmap
          }
        }.getOrNull()
      }
    }
  }

  private fun cachedThumbnail(uriString: String, targetPx: Int): ImageBitmap? =
    thumbCache.get(uriString)?.takeIf { (thumbnailPx.get(uriString) ?: 0) >= targetPx }

  private fun cacheThumbnail(uriString: String, bitmap: ImageBitmap, targetPx: Int) {
    thumbCache.put(uriString, bitmap)
    thumbnailPx.put(uriString, targetPx)
  }

  /**
   * Decodes a JPEG with EXIF orientation applied using a single open file descriptor whenever
   * possible (avoiding repeated Binder IPC opens per tile).
   */
  private suspend fun decodePhoto(
    uri: Uri,
    targetPx: Int,
    preferredConfig: Bitmap.Config,
  ): Bitmap? {
    currentCoroutineContext().ensureActive()
    if (uri.scheme == UsbMassStorageSessionManager.URI_SCHEME) {
      return decodePhotoFromStreams(uri, targetPx, preferredConfig)
    }

    if (uri.scheme == "file") {
      val file = uri.path?.let(::File)?.takeIf(File::exists) ?: return null
      return FileInputStream(file).use { fis ->
        decodeSeekablePhoto(fis, targetPx, preferredConfig)
      }
    }

    return context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
      FileInputStream(pfd.fileDescriptor).use { fis ->
        decodeSeekablePhoto(fis, targetPx, preferredConfig)
      }
    } ?: decodePhotoFromStreams(uri, targetPx, preferredConfig)
  }

  private suspend fun decodeSeekablePhoto(
    fis: FileInputStream,
    targetPx: Int,
    preferredConfig: Bitmap.Config,
  ): Bitmap? {
    val channel = fis.channel
    val header = fis.readStart(JpegOrientation.HEADER_BYTES)
    val orientation = JpegOrientation.find(header)?.value ?: JpegOrientation.UPRIGHT

    currentCoroutineContext().ensureActive()
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(header, 0, header.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
      channel.position(0L)
      BitmapFactory.decodeStream(fis, null, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    currentCoroutineContext().ensureActive()
    channel.position(0L)
    val decodeOpts = BitmapFactory.Options().apply {
      inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
      inPreferredConfig = preferredConfig
    }
    val decoded = BitmapFactory.decodeStream(fis, null, decodeOpts) ?: return null
    val upright = decoded.upright(orientation)
    if (upright !== decoded) decoded.recycle()
    return upright
  }

  private suspend fun decodePhotoFromStreams(
    uri: Uri,
    targetPx: Int,
    preferredConfig: Bitmap.Config,
  ): Bitmap? {
    val header = openStream(uri)?.use { it.readStart(JpegOrientation.HEADER_BYTES) } ?: return null
    currentCoroutineContext().ensureActive()
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    currentCoroutineContext().ensureActive()
    val decodeOpts = BitmapFactory.Options().apply {
      inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
      inPreferredConfig = preferredConfig
    }
    val decoded = openStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) } ?: return null
    val upright = decoded.upright(JpegOrientation.find(header)?.value ?: JpegOrientation.UPRIGHT)
    if (upright !== decoded) decoded.recycle()
    return upright
  }

  private fun cacheFocalPoint(uriString: String, bitmap: Bitmap) {
    if (focalCache.get(uriString) != null) return
    runCatching {
      val sampleW = 32
      val sampleH = 24
      val scaled = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)
      try {
        val pixels = IntArray(sampleW * sampleH)
        scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        val focal = SmartCropFocalPoint.estimate(pixels, sampleW, sampleH)
        focalCache.put(uriString, focal)
      } finally {
        if (scaled !== bitmap) scaled.recycle()
      }
    }
  }

  private fun openStream(uri: Uri) = when (uri.scheme) {
    UsbMassStorageSessionManager.URI_SCHEME ->
      UsbMassStorageSessionManager.extractRelativePath(uri.toString())?.let { relPath ->
        UsbMassStorageSessionManager.getInstance().openReadOnlyInputStream(relPath)
      }
    "file" -> uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
    else -> context.contentResolver.openInputStream(uri)
  }
}

/**
 * Bounded concurrency gate that wakes the most recently queued coroutine first (LIFO).
 * During fast gallery flings, cancelled off-screen tiles drop out of the queue immediately while
 * the newly visible tiles jump straight to the front instead of waiting behind stale requests.
 */
internal class LifoLimiter(
  maxPermits: Int,
) {
  init {
    require(maxPermits > 0) { "maxPermits must be positive" }
  }

  private val lock = Any()
  private var available = maxPermits
  private val waiters = ArrayDeque<CancellableContinuation<Unit>>()

  suspend fun <T> withPermit(block: suspend () -> T): T {
    acquire()
    return try {
      block()
    } finally {
      release()
    }
  }

  private suspend fun acquire() {
    currentCoroutineContext().ensureActive()
    val acquiredImmediately = synchronized(lock) {
      if (available > 0) {
        available--
        true
      } else {
        false
      }
    }
    if (acquiredImmediately) return

    suspendCancellableCoroutine<Unit> { cont ->
      val granted = synchronized(lock) {
        if (available > 0) {
          available--
          true
        } else {
          waiters.addLast(cont)
          false
        }
      }
      if (granted) {
        cont.resume(Unit) { _, _, _ -> release() }
      } else {
        cont.invokeOnCancellation {
          synchronized(lock) { waiters.remove(cont) }
        }
      }
    }
  }

  @OptIn(InternalCoroutinesApi::class)
  private fun release() {
    while (true) {
      val next = synchronized(lock) {
        var found: CancellableContinuation<Unit>? = null
        while (waiters.isNotEmpty()) {
          val candidate = waiters.removeLast()
          if (candidate.isActive) {
            found = candidate
            break
          }
        }
        if (found == null) {
          available++
        }
        found
      } ?: return

      val token = next.tryResume(Unit, idempotent = null) { _, _, _ -> release() }
      if (token != null) {
        next.completeResume(token)
        return
      }
    }
  }
}

private suspend inline fun <T> withCancellationSignal(
  crossinline block: (CancellationSignal) -> T,
): T {
  val signal = CancellationSignal()
  val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
    if (cause != null) signal.cancel()
  }
  return try {
    currentCoroutineContext().ensureActive()
    block(signal)
  } finally {
    handle?.dispose()
  }
}

private fun registerMemoryTrimCallback(appContext: Context?, loader: ThumbnailLoader) {
  if (appContext == null) return
  val ref = WeakReference(loader)
  val callback = object : ComponentCallbacks2 {
    override fun onTrimMemory(level: Int) {
      val target = ref.get()
      if (target == null) {
        runCatching { appContext.unregisterComponentCallbacks(this) }
      } else {
        target.trimMemory(level)
      }
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
      val target = ref.get()
      if (target == null) {
        runCatching { appContext.unregisterComponentCallbacks(this) }
      } else {
        target.onLowMemory()
      }
    }
  }
  runCatching { appContext.registerComponentCallbacks(callback) }
}

/**
 * Largest power-of-2 subsampling factor whose resulting longest side is still at least [targetPx].
 * Keeps hero tiles (`targetPx = 720`) at `720×540` instead of decoding the full `1440×1080` photo,
 * while preserving full resolution for viewer decodes (`targetPx = 1600`).
 */
internal fun computeSampleSize(width: Int, height: Int, targetPx: Int): Int {
  if (width <= 0 || height <= 0 || targetPx <= 0) return 1
  val longest = maxOf(width, height)
  var sampleSize = 1
  while (longest / (sampleSize * 2) >= targetPx) {
    sampleSize *= 2
  }
  return sampleSize
}

/** Applies an EXIF orientation: first the turn, then the mirroring. */
internal fun Bitmap.upright(orientation: Int): Bitmap {
  val degrees = when (orientation) {
    3, 4 -> 180f
    5, 6 -> 90f
    7, 8 -> 270f
    else -> 0f
  }
  val isMirrored = orientation in setOf(2, 4, 5, 7)
  if (degrees == 0f && !isMirrored) return this
  val matrix = Matrix().apply {
    setRotate(degrees)
    if (isMirrored) postScale(-1f, 1f)
  }
  return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
}

private fun Bitmap.scaledTo(longestSide: Int): Bitmap {
  val scale = longestSide.toFloat() / maxOf(width, height)
  if (scale >= 1f) return this
  return Bitmap.createScaledBitmap(
    this,
    (width * scale).roundToInt().coerceAtLeast(1),
    (height * scale).roundToInt().coerceAtLeast(1),
    true,
  )
}

private fun InputStream.readStart(maxBytes: Int): ByteArray {
  val buffer = ByteArray(maxBytes)
  var filled = 0
  while (filled < maxBytes) {
    val count = read(buffer, filled, maxBytes - filled)
    if (count <= 0) break
    filled += count
  }
  return buffer.copyOf(filled)
}

/** A quarter of the memory Android gives the app. */
internal fun imageCacheKilobytes(maxMemoryBytes: Long): Int =
  (maxMemoryBytes / 4 / 1024).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()

internal fun imageKilobytes(width: Int, height: Int): Int =
  (width.toLong() * height * BYTES_PER_PIXEL / 1024).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()

internal fun imageKilobytes(bitmap: ImageBitmap): Int =
  runCatching {
    (bitmap.asAndroidBitmap().allocationByteCount / 1024).coerceAtLeast(1)
  }.getOrElse { imageKilobytes(bitmap.width, bitmap.height) }

private const val BYTES_PER_PIXEL = 4
private const val FULL_PHOTO_PX = 1600
private const val TILE_PHOTO_PX = 720
