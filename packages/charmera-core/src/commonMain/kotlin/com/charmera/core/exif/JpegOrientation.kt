package com.charmera.core.exif

/**
 * Finds the EXIF orientation inside a JPEG, so a photo can be turned by changing that one byte.
 * Values are the eight from the EXIF standard: 1 is upright, 6 means "turn 90° clockwise to view".
 */
object JpegOrientation {
  const val UPRIGHT = 1

  /** Enough of the start of a file to hold the EXIF block, also where the camera puts it. */
  const val HEADER_BYTES = 70 * 1024

  /** [offset] is the file position of the single byte that holds [value]. */
  data class Tag(val offset: Int, val value: Int)

  private const val TAG_ORIENTATION = 0x0112
  private const val TYPE_SHORT = 3
  private const val MAX_IFD_ENTRIES = 128
  private val exifMarker = "Exif".encodeToByteArray() + byteArrayOf(0, 0)

  /** Looks through the start of a JPEG file. Returns null when it has no usable orientation. */
  fun find(header: ByteArray): Tag? {
    if (header.size < 4 || u8(header, 0) != 0xFF || u8(header, 1) != 0xD8) return null
    var pos = 2
    while (pos + 4 <= header.size && u8(header, pos) == 0xFF) {
      val marker = u8(header, pos + 1)
      if (marker == 0xFF) {
        pos++
        continue
      }
      if (marker == 0xDA || marker == 0xD9) return null
      if (marker == 0x01 || marker in 0xD0..0xD8) {
        pos += 2
        continue
      }
      val length = u16(header, pos + 2, littleEndian = false)
      if (length < 2) return null
      val payload = pos + 4
      val end = minOf(pos + 2 + length, header.size)
      if (marker == 0xE1 && startsWithExif(header, payload, end)) {
        return findInTiff(header, payload + exifMarker.size, end)
      }
      pos += 2 + length
    }
    return null
  }

  /** The orientation after turning the picture a quarter clockwise, for any starting value. */
  fun turnedClockwise(orientation: Int): Int = when (orientation) {
    6 -> 3
    3 -> 8
    8 -> 1
    2 -> 7
    7 -> 4
    4 -> 5
    5 -> 2
    else -> 6
  }

  private fun findInTiff(data: ByteArray, start: Int, end: Int): Tag? {
    if (start + 8 > end) return null
    val littleEndian = when {
      u8(data, start) == 'I'.code && u8(data, start + 1) == 'I'.code -> true
      u8(data, start) == 'M'.code && u8(data, start + 1) == 'M'.code -> false
      else -> return null
    }
    if (u16(data, start + 2, littleEndian) != 42) return null
    val ifdOffset = u32(data, start + 4, littleEndian)
    if (ifdOffset < 8 || start + ifdOffset + 2 > end) return null
    val ifd = start + ifdOffset.toInt()
    val count = u16(data, ifd, littleEndian)
    if (count > MAX_IFD_ENTRIES) return null

    for (index in 0 until count) {
      val entry = ifd + 2 + index * 12
      if (entry + 12 > end) return null
      if (u16(data, entry, littleEndian) != TAG_ORIENTATION) continue
      val isOneShort = u16(data, entry + 2, littleEndian) == TYPE_SHORT && u32(data, entry + 4, littleEndian) == 1L
      val value = u16(data, entry + 8, littleEndian)
      if (!isOneShort || value > 0xFF) return null
      return Tag(
        offset = if (littleEndian) entry + 8 else entry + 9,
        value = if (value in 1..8) value else UPRIGHT,
      )
    }
    return null
  }

  private fun startsWithExif(data: ByteArray, start: Int, end: Int): Boolean =
    start + exifMarker.size <= end && exifMarker.indices.all { data[start + it] == exifMarker[it] }

  private fun u8(data: ByteArray, offset: Int): Int = data[offset].toInt() and 0xFF

  private fun u16(data: ByteArray, offset: Int, littleEndian: Boolean): Int {
    val first = u8(data, offset)
    val second = u8(data, offset + 1)
    return if (littleEndian) first or (second shl 8) else (first shl 8) or second
  }

  private fun u32(data: ByteArray, offset: Int, littleEndian: Boolean): Long {
    val first = u16(data, offset, littleEndian).toLong()
    val second = u16(data, offset + 2, littleEndian).toLong()
    return if (littleEndian) first or (second shl 16) else (first shl 16) or second
  }
}
