package com.charmera.app.data.media

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.charmera.core.avi.RandomAccessByteSource
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Streaming read-only [RandomAccessByteSource] backed by [FileChannel] for both
 * SAF `content://` camera URIs and local `file://` Demo Roll URIs.
 */
class UriByteSource private constructor(
  private val channel: FileChannel,
  private val closeableOwner: Closeable,
  override val sizeBytes: Long,
) : RandomAccessByteSource, Closeable {

  @Synchronized
  override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
    if (offset < 0L || offset >= sizeBytes || length <= 0) return 0
    val byteBuffer = ByteBuffer.wrap(buffer, destOffset, length)
    var totalRead = 0
    var pos = offset
    while (totalRead < length && pos < sizeBytes) {
      val n = channel.read(byteBuffer, pos)
      if (n <= 0) break
      totalRead += n
      pos += n.toLong()
    }
    return totalRead
  }

  @Synchronized
  override fun close() {
    runCatching { channel.close() }
    runCatching { closeableOwner.close() }
  }

  companion object {
    fun openReadOnly(context: Context, uriString: String): UriByteSource? = runCatching {
      val uri = Uri.parse(uriString)
      if (uri.scheme == "file") {
        val file = uri.path?.let(::File)?.takeIf(File::exists) ?: return@runCatching null
        val raf = RandomAccessFile(file, "r")
        UriByteSource(
          channel = raf.channel,
          closeableOwner = raf,
          sizeBytes = file.length(),
        )
      } else {
        // SECURITY.md §1: Strictly read-only ("r") descriptor on camera SAF volume.
        val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r")
          ?: return@runCatching null
        val fis = FileInputStream(pfd.fileDescriptor)
        val ch = fis.channel
        val size = pfd.statSize.takeIf { it > 0L } ?: ch.size()
        UriByteSource(
          channel = ch,
          closeableOwner = Closeable {
            runCatching { fis.close() }
            runCatching { pfd.close() }
          },
          sizeBytes = size,
        )
      }
    }.getOrNull()
  }
}
