package com.charmera.app.data.media

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.core.avi.RandomAccessByteSource
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Streaming read-only [RandomAccessByteSource] supporting direct USB Mass Storage
 * (`charmera-usb:///...`), SAF `content://` URIs, and local `file://` URIs.
 */
class UriByteSource private constructor(
  private val delegate: RandomAccessByteSource,
  private val closeableOwner: Closeable,
) : RandomAccessByteSource, Closeable {

  override val sizeBytes: Long = delegate.sizeBytes

  @Synchronized
  override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int =
    delegate.readAt(offset, buffer, destOffset, length)

  @Synchronized
  override fun close() {
    runCatching { closeableOwner.close() }
  }

  private class FileChannelByteSource(
    private val channel: FileChannel,
    override val sizeBytes: Long,
  ) : RandomAccessByteSource {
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
  }

  companion object {
    fun openReadOnly(context: Context, uriString: String): UriByteSource? = runCatching {
      val usbRelPath = UsbMassStorageSessionManager.extractRelativePath(uriString)
      if (usbRelPath != null) {
        val usbSource = UsbMassStorageSessionManager.getInstance(context)
          .openReadOnlyByteSource(usbRelPath) ?: return@runCatching null
        return@runCatching UriByteSource(
          delegate = usbSource,
          closeableOwner = Closeable { },
        )
      }

      val uri = Uri.parse(uriString)
      if (uri.scheme == "file") {
        val file = uri.path?.let(::File)?.takeIf(File::exists) ?: return@runCatching null
        val raf = RandomAccessFile(file, "r")
        UriByteSource(
          delegate = FileChannelByteSource(raf.channel, file.length()),
          closeableOwner = Closeable {
            runCatching { raf.channel.close() }
            runCatching { raf.close() }
          },
        )
      } else {
        // SECURITY.md §1: Strictly read-only ("r") descriptor on camera volume.
        val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r")
          ?: return@runCatching null
        val fis = FileInputStream(pfd.fileDescriptor)
        val ch = fis.channel
        val size = pfd.statSize.takeIf { it > 0L } ?: ch.size()
        UriByteSource(
          delegate = FileChannelByteSource(ch, size),
          closeableOwner = Closeable {
            runCatching { ch.close() }
            runCatching { fis.close() }
            runCatching { pfd.close() }
          },
        )
      }
    }.getOrNull()
  }
}
