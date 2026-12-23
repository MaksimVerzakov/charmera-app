package com.charmera.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.core.avi.AviDemuxer
import com.charmera.core.avi.AviParseResult
import com.charmera.core.gallery.FocalPoint
import com.charmera.core.gallery.SmartCropFocalPoint
import java.io.File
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
  private val focalCache = LruCache<String, FocalPoint>(240)

  fun getCached(uriString: String): ImageBitmap? = cache.get(uriString)

  fun getCachedFocalPoint(uriString: String): FocalPoint? = focalCache.get(uriString)

  fun getCachedFullPhoto(uriString: String): ImageBitmap? = cache.get("full:$uriString")

  suspend fun loadFullPhoto(
    uriString: String,
    maxPx: Int = 1600,
  ): ImageBitmap? {
    val key = "full:$uriString"
    cache.get(key)?.let { return it }

    return withContext(Dispatchers.IO) {
      runCatching {
        val uri = Uri.parse(uriString)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        val decodeOpts = BitmapFactory.Options().apply {
          inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxPx)
        }
        val bitmap = openStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
          ?: return@runCatching null

        val imageBitmap = bitmap.asImageBitmap()
        cache.put(key, imageBitmap)
        imageBitmap
      }.getOrNull()
    }
  }

  suspend fun loadThumbnail(
    uriString: String,
    targetPx: Int = 360,
  ): ImageBitmap? {
    cache.get(uriString)?.let { return it }

    return withContext(Dispatchers.IO) {
      runCatching {
        val uri = Uri.parse(uriString)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content" && targetPx <= 512) {
          val fastThumb = runCatching {
            context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
          }.getOrNull()
          if (fastThumb != null) {
            cacheFocalPoint(uriString, fastThumb)
            val imageBitmap = fastThumb.asImageBitmap()
            cache.put(uriString, imageBitmap)
            return@runCatching imageBitmap
          }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        val decodeOpts = BitmapFactory.Options().apply {
          inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
        }
        val bitmap = openStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
          ?: return@runCatching null

        cacheFocalPoint(uriString, bitmap)
        val imageBitmap = bitmap.asImageBitmap()
        cache.put(uriString, imageBitmap)
        imageBitmap
      }.getOrNull()
    }
  }

  suspend fun loadVideoThumbnail(
    uriString: String,
    targetPx: Int = 360,
    isAvi: Boolean = false,
  ): ImageBitmap? {
    cache.get(uriString)?.let { return it }

    return withContext(Dispatchers.IO) {
      runCatching {
        val uri = Uri.parse(uriString)
        val isCharmeraAvi = isAvi ||
          uri.scheme == UsbMassStorageSessionManager.URI_SCHEME ||
          uriString.lowercase().endsWith(".avi")

        if (!isCharmeraAvi) {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            val fastThumb = runCatching {
              context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
            }.getOrNull()
            if (fastThumb != null) {
              cacheFocalPoint(uriString, fastThumb)
              val imageBitmap = fastThumb.asImageBitmap()
              cache.put(uriString, imageBitmap)
              return@runCatching imageBitmap
            }
          }

          val retriever = MediaMetadataRetriever()
          try {
            retriever.setDataSource(context, uri)
            val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
              retriever.getScaledFrameAtTime(
                0L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                targetPx,
                targetPx,
              )
            } else {
              retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            if (frame != null) {
              cacheFocalPoint(uriString, frame)
              val imageBitmap = frame.asImageBitmap()
              cache.put(uriString, imageBitmap)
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
          cache.put(uriString, imageBitmap)
          imageBitmap
        }
      }.getOrNull()
    }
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

/** A quarter of the memory Android gives the app. */
internal fun imageCacheKilobytes(maxMemoryBytes: Long): Int =
  (maxMemoryBytes / 4 / 1024).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()

internal fun imageKilobytes(width: Int, height: Int): Int =
  (width.toLong() * height * BYTES_PER_PIXEL / 1024).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()

private const val BYTES_PER_PIXEL = 4
