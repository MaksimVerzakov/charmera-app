package com.charmera.app.data.media

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.core.avi.AviDemuxer
import com.charmera.core.avi.AviParseResult
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Memory-bounded asynchronous thumbnail decoder for both JPEG photos and Charmera MJPEG `.avi`
 * videos (via [AviDemuxer.extractFirstThumbnailJpeg]).
 */
class ThumbnailLoader(
  private val context: Context,
) {
  private val cache = LruCache<String, ImageBitmap>(120)

  fun getCached(uriString: String): ImageBitmap? = cache.get(uriString)

  suspend fun loadThumbnail(
    uriString: String,
    targetPx: Int = 360,
  ): ImageBitmap? {
    cache.get(uriString)?.let { return it }

    return withContext(Dispatchers.IO) {
      runCatching {
        val uri = Uri.parse(uriString)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        val decodeOpts = BitmapFactory.Options().apply {
          inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
        }
        val bitmap = openStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
          ?: return@runCatching null

        val imageBitmap = bitmap.asImageBitmap()
        cache.put(uriString, imageBitmap)
        imageBitmap
      }.getOrNull()
    }
  }

  suspend fun loadVideoThumbnail(
    uriString: String,
    targetPx: Int = 360,
  ): ImageBitmap? {
    cache.get(uriString)?.let { return it }

    return withContext(Dispatchers.IO) {
      runCatching {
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

          val imageBitmap = bitmap.asImageBitmap()
          cache.put(uriString, imageBitmap)
          imageBitmap
        }
      }.getOrNull()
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
