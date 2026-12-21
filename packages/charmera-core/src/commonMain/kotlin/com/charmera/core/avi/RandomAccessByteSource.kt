package com.charmera.core.avi

/**
 * Platform-agnostic random-access read-only byte source so large AVI files can be demuxed
 * and streamed without loading the entire file into memory.
 */
interface RandomAccessByteSource {
  val sizeBytes: Long

  /**
   * Reads up to [length] bytes starting at [offset] into [buffer] at [destOffset].
   * Returns the actual number of bytes read, or 0 if [offset] is at/past EOF.
   */
  fun readAt(
    offset: Long,
    buffer: ByteArray,
    destOffset: Int = 0,
    length: Int = buffer.size - destOffset,
  ): Int
}

class ByteArrayByteSource(
  private val bytes: ByteArray,
) : RandomAccessByteSource {
  override val sizeBytes: Long = bytes.size.toLong()

  override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
    if (offset < 0L || offset >= sizeBytes || length <= 0) return 0
    val available = (sizeBytes - offset).coerceAtMost(length.toLong()).toInt()
    val start = offset.toInt()
    bytes.copyInto(buffer, destinationOffset = destOffset, startIndex = start, endIndex = start + available)
    return available
  }
}
