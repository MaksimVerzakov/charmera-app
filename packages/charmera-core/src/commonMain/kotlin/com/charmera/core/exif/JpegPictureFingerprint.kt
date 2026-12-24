package com.charmera.core.exif

import com.charmera.core.sync.Sha256

/**
 * Identifies a JPEG by its picture alone. Every other byte of the file counts, but the metadata (APPn and
 * comment segments) doesn't, so a repaired date, another time zone or a turned photo changes nothing.
 */
object JpegPictureFingerprint {

  /** Returns null when [jpeg] is not a complete JPEG up to its picture data. */
  fun of(jpeg: ByteArray): String? {
    if (jpeg.size < 4 || u8(jpeg, 0) != 0xFF || u8(jpeg, 1) != 0xD8) return null
    val picture = ByteArray(jpeg.size)
    var kept = 0
    var pos = 2
    while (pos + 4 <= jpeg.size && u8(jpeg, pos) == 0xFF) {
      val marker = u8(jpeg, pos + 1)
      if (marker == 0xFF) {
        pos++
        continue
      }
      if (marker == 0xDA) {
        jpeg.copyInto(picture, kept, pos, jpeg.size)
        return Sha256.hex(picture.copyOf(kept + jpeg.size - pos))
      }
      val length = (u8(jpeg, pos + 2) shl 8) or u8(jpeg, pos + 3)
      val end = pos + 2 + length
      if (length < 2 || end > jpeg.size) return null
      val isMetadata = marker in 0xE0..0xEF || marker == 0xFE
      if (!isMetadata) {
        jpeg.copyInto(picture, kept, pos, end)
        kept += end - pos
      }
      pos = end
    }
    return null
  }

  private fun u8(data: ByteArray, offset: Int): Int = data[offset].toInt() and 0xFF
}
