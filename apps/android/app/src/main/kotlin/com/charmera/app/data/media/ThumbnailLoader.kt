package com.charmera.app.data.media

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Memory-bounded asynchronous JPEG thumbnail decoder for SAF `content://` and local `file://` URIs.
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

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > targetPx * 2 && bounds.outHeight / sampleSize > targetPx * 2) {
          sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = openStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
          ?: return@runCatching null

        val imageBitmap = bitmap.asImageBitmap()
        cache.put(uriString, imageBitmap)
        imageBitmap
      }.getOrNull()
    }
  }

  private fun openStream(uri: Uri) = when (uri.scheme) {
    "file" -> uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
    else -> context.contentResolver.openInputStream(uri)
  }
}
