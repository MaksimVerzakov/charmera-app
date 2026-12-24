package com.charmera.app.data.media

import android.content.Context
import android.net.Uri
import com.charmera.core.exif.JpegOrientation
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Turns a photo saved on the phone by changing the one orientation byte in its EXIF data. The picture
 * itself is never rewritten, so nothing is lost and an interrupted save can't damage the file.
 */
class PhotoRotator(private val context: Context) {

  /** Returns false, with the file unchanged, when Android refuses or the photo has no orientation data. */
  suspend fun rotateClockwise(uriString: String): Boolean = withContext(Dispatchers.IO) {
    try {
      context.contentResolver.openFileDescriptor(Uri.parse(uriString), "rw")?.use { file ->
        val input = FileInputStream(file.fileDescriptor).channel
        val tag = JpegOrientation.find(input.readStart(JpegOrientation.HEADER_BYTES)) ?: return@use false
        val turned = byteArrayOf(JpegOrientation.turnedClockwise(tag.value).toByte())
        val written = FileOutputStream(file.fileDescriptor).channel.write(ByteBuffer.wrap(turned), tag.offset.toLong())
        written == 1
      } ?: false
    } catch (_: IOException) {
      false
    } catch (_: SecurityException) {
      false
    }
  }

  private fun FileChannel.readStart(maxBytes: Int): ByteArray {
    val buffer = ByteBuffer.allocate(maxBytes)
    do {
      val count = read(buffer, buffer.position().toLong())
    } while (count > 0 && buffer.hasRemaining())
    return buffer.array().copyOf(buffer.position())
  }
}
