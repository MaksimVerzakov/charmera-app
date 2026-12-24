package com.charmera.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.core.avi.AviDemuxer
import com.charmera.core.avi.AviParseResult
import com.charmera.core.exif.JpegOrientation
import com.charmera.core.gallery.FocalPoint
import com.charmera.core.gallery.SmartCropFocalPoint
import java.io.File
import java.io.InputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Memory-bounded asynchronous thumbnail decoder for JPEG photos, synced phone `.mp4` videos,
 * and raw Charmera MJPEG `.avi` clips (via [AviDemuxer.extractFirstThumbnailJpeg]).
 */
class ThumbnailLoader(
  private val context: Context,
) {
  // Counted in kilobytes: one full photo takes as much memory as dozens of small thumbnails.
  private val cache = object : LruCache<String, ImageBitmap>(imageCacheKilobytes(Runtime.getRuntime().maxMemory())) {
    override fun sizeOf(key: String, value: ImageBitmap): Int = imageKilobytes(value.width, value.height)
  }
  // The size each thumbnail was made for, since a small one looks blurry in a large tile
  private val thumbnailPx = LruCache<String, Int>(2_000)
  private val focalCache = LruCache<String, FocalPoint>(240)
  private val revisions = mutableStateMapOf<String, Int>()

  fun getCached(uriString: String): ImageBitmap? = cache.get(uriString)

  fun getCachedFocalPoint(uriString: String): FocalPoint? = focalCache.get(uriString)

  fun getCachedFullPhoto(uriString: String): ImageBitmap? = cache.get("full:$uriString")

  suspend fun loadFullPhoto(
    uriString: String,
    maxPx: Int = FULL_PHOTO_PX,
  ): ImageBitmap? {
    val key = "full:$uriString"
    cache.get(key)?.let { return it }

    val revision = revisionOf(uriString)
    return withContext(Dispatchers.IO) {
      runCatching { decodePhoto(Uri.parse(uriString), maxPx) }.getOrNull()
        ?.asImageBitmap()
        ?.also { if (revisionOf(uriString) == revision) cache.put(key, it) }
    }
  }

  /** Goes up each time the photo is turned, so whatever shows it knows to take the new picture. */
  fun revisionOf(uriString: String): Int = revisions[uriString] ?: 0

  /** Reads a photo again after it was turned, for full screen and for its gallery tile. */
  suspend fun reloadPhoto(uriString: String) {
    val full = withContext(Dispatchers.IO) {
      runCatching { decodePhoto(Uri.parse(uriString), FULL_PHOTO_PX) }.getOrNull()
    }
    // Android refreshes its own small version a little later, so the tile gets one made here
    val small = full?.let { photo -> withContext(Dispatchers.Default) { photo.scaledTo(TILE_PHOTO_PX) } }
    focalCache.remove(uriString)
    if (full != null && small != null) {
      cache.put("full:$uriString", full.asImageBitmap())
      cacheThumbnail(uriString, small.asImageBitmap(), TILE_PHOTO_PX)
      cacheFocalPoint(uriString, small)
    } else {
      cache.remove("full:$uriString")
      cache.remove(uriString)
    }
    revisions[uriString] = revisionOf(uriString) + 1
  }

  suspend fun loadThumbnail(
    uriString: String,
    targetPx: Int = 360,
  ): ImageBitmap? {
    cachedThumbnail(uriString, targetPx)?.let { return it }

    return withContext(Dispatchers.IO) {
      runCatching {
        val uri = Uri.parse(uriString)
        if (uri.scheme == "content" && targetPx <= 512) {
          val fastThumb = runCatching {
            context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
          }.getOrNull()
          if (fastThumb != null) {
            cacheFocalPoint(uriString, fastThumb)
            val imageBitmap = fastThumb.asImageBitmap()
            cacheThumbnail(uriString, imageBitmap, targetPx)
            return@runCatching imageBitmap
          }
        }

        val bitmap = decodePhoto(uri, targetPx) ?: return@runCatching null
        cacheFocalPoint(uriString, bitmap)
        val imageBitmap = bitmap.asImageBitmap()
        cacheThumbnail(uriString, imageBitmap, targetPx)
        imageBitmap
      }.getOrNull()
    }
  }

  suspend fun loadVideoThumbnail(
    uriString: String,
    targetPx: Int = 360,
    isAvi: Boolean = false,
  ): ImageBitmap? {
    cachedThumbnail(uriString, targetPx)?.let { return it }

    return withContext(Dispatchers.IO) {
      runCatching {
        val uri = Uri.parse(uriString)
        val isCharmeraAvi = isAvi ||
          uri.scheme == UsbMassStorageSessionManager.URI_SCHEME ||
          uriString.lowercase().endsWith(".avi")

        if (!isCharmeraAvi) {
          if (uri.scheme == "content") {
            val fastThumb = runCatching {
              context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
            }.getOrNull()
            if (fastThumb != null) {
              cacheFocalPoint(uriString, fastThumb)
              val imageBitmap = fastThumb.asImageBitmap()
              cacheThumbnail(uriString, imageBitmap, targetPx)
              return@runCatching imageBitmap
            }
          }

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
              return@runCatching imageBitmap
            }
          } finally {
            runCatching { retriever.release() }
          }
          return@runCatching null
        }

        UriByteSource.openReadOnly(context, uriString)?.use { source ->
          val parsed = AviDemuxer.parse(source) as? AviParseResult.Success ?: return@use null
          val frameJpeg = AviDemuxer.extractFirstThumbnailJpeg(source, parsed.index) ?: return@use null

          val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
          BitmapFactory.decodeByteArray(frameJpeg, 0, frameJpeg.size, bounds)
          if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null

          val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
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

  private fun cachedThumbnail(uriString: String, targetPx: Int): ImageBitmap? =
    cache.get(uriString)?.takeIf { (thumbnailPx.get(uriString) ?: 0) >= targetPx }

  private fun cacheThumbnail(uriString: String, bitmap: ImageBitmap, targetPx: Int) {
    cache.put(uriString, bitmap)
    thumbnailPx.put(uriString, targetPx)
  }

  /** Decodes a JPEG the way it should be viewed. Android's decoder ignores the EXIF orientation. */
  private fun decodePhoto(uri: Uri, targetPx: Int): Bitmap? {
    val header = openStream(uri)?.use { it.readStart(JpegOrientation.HEADER_BYTES) } ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    val decodeOpts = BitmapFactory.Options().apply {
      inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
    }
    return openStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
      ?.upright(JpegOrientation.find(header)?.value ?: JpegOrientation.UPRIGHT)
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

  private fun computeSampleSize(width: Int, height: Int, targetPx: Int): Int {
    var sampleSize = 1
    while (width / sampleSize > targetPx * 2 && height / sampleSize > targetPx * 2) {
      sampleSize *= 2
    }
    return sampleSize
  }

  private fun openStream(uri: Uri) = when (uri.scheme) {
    UsbMassStorageSessionManager.URI_SCHEME ->
      UsbMassStorageSessionManager.extractRelativePath(uri.toString())?.let { relPath ->
        UsbMassStorageSessionManager.getInstance(context).openReadOnlyInputStream(relPath)
      }
    "file" -> uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
    else -> context.contentResolver.openInputStream(uri)
  }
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

private const val BYTES_PER_PIXEL = 4
private const val FULL_PHOTO_PX = 1600
private const val TILE_PHOTO_PX = 720
