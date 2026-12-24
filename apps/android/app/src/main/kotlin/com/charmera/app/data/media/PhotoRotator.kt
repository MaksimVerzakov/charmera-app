package com.charmera.app.data.media

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import com.charmera.core.exif.JpegOrientation
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class RotationResult { Rotated, Failed, NeedsConsent }

/**
 * Turns a photo saved on the phone by changing the one orientation byte in its EXIF data. The picture
 * itself is never rewritten, so nothing is lost and an interrupted save can't damage the file.
 *
 * The file keeps its modified time. Galleries sort by it when Android can't read a photo's date, as with
 * files copied straight from the camera, so a turned photo would otherwise become the newest one.
 */
class PhotoRotator(
  private val context: Context,
  private val scanFile: suspend (File) -> Unit = { it.scanWith(context) },
) {

  /**
   * Fails, with the file unchanged, when the photo has no orientation data. A photo from an earlier
   * installation needs the user's consent first. [onTurned] runs as soon as the photo can be shown turned,
   * before its modified time is put back.
   */
  suspend fun rotateClockwise(uriString: String, onTurned: suspend () -> Unit = {}): RotationResult {
    val file = withContext(Dispatchers.IO) { findFile(uriString) }
    val modifiedMs = file?.lastModified() ?: 0L
    val result = turn(uriString)
    if (result != RotationResult.Rotated) return result
    try {
      onTurned()
    } finally {
      if (file != null && modifiedMs > 0L) {
        withContext(NonCancellable + Dispatchers.IO) { restoreModifiedTime(file, modifiedMs) }
      }
    }
    return result
  }

  /**
   * Android skips a file whose time and size look unchanged, so it has to notice the new orientation
   * before the old time is back.
   */
  private suspend fun restoreModifiedTime(file: File, modifiedMs: Long) {
    scanFile(file)
    if (file.setLastModified(modifiedMs)) scanFile(file)
  }

  private fun findFile(uriString: String): File? = runCatching {
    context.contentResolver.query(Uri.parse(uriString), arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
      ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0)?.let(::File) else null }
  }.getOrNull()

  private suspend fun turn(uriString: String): RotationResult = withContext(Dispatchers.IO) {
    try {
      context.contentResolver.openFileDescriptor(Uri.parse(uriString), "rw")?.use { file ->
        val input = FileInputStream(file.fileDescriptor).channel
        val tag = JpegOrientation.find(input.readStart(JpegOrientation.HEADER_BYTES)) ?: return@use RotationResult.Failed
        val turned = byteArrayOf(JpegOrientation.turnedClockwise(tag.value).toByte())
        val written = FileOutputStream(file.fileDescriptor).channel.write(ByteBuffer.wrap(turned), tag.offset.toLong())
        if (written == 1) RotationResult.Rotated else RotationResult.Failed
      } ?: RotationResult.Failed
    } catch (_: IOException) {
      RotationResult.Failed
    } catch (_: SecurityException) {
      RotationResult.NeedsConsent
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

/** Has Android read the file again, and waits until it did. */
private suspend fun File.scanWith(context: Context) {
  withTimeoutOrNull(SCAN_TIMEOUT_MS) {
    suspendCancellableCoroutine { continuation ->
      MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, _ -> continuation.resume(Unit) }
    }
  }
}

private const val SCAN_TIMEOUT_MS = 3_000L
