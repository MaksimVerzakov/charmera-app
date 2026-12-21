package com.charmera.core.mp4

import com.charmera.core.avi.RandomAccessByteSource

/**
 * Platform-agnostic random-access read/write target for in-place ISO-BMFF atom patching
 * without loading large MP4 videos into RAM.
 */
interface RandomAccessReadWriteTarget : RandomAccessByteSource {
  fun writeAt(offset: Long, bytes: ByteArray)
}

class ByteArrayReadWriteTarget(
  val bytes: ByteArray,
) : RandomAccessReadWriteTarget {
  override val sizeBytes: Long = bytes.size.toLong()

  override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
    if (offset < 0L || offset >= sizeBytes || length <= 0) return 0
    val available = (sizeBytes - offset).coerceAtMost(length.toLong()).toInt()
    val start = offset.toInt()
    bytes.copyInto(buffer, destOffset, start, start + available)
    return available
  }

  override fun writeAt(offset: Long, bytes: ByteArray) {
    if (offset < 0L || offset + bytes.size.toLong() > sizeBytes) return
    bytes.copyInto(this.bytes, destinationOffset = offset.toInt())
  }
}

data class Mp4PatchSummary(
  val patchedBoxes: Int,
  val mp4EpochSeconds: Long,
)

/**
 * Pure Kotlin Multiplatform ISO-BMFF (MP4) `creation_time` & `modification_time` patcher.
 *
 * Android's `MediaMuxer` writes `mvhd`, `tkhd`, and `mdhd` timestamps using the current wall clock
 * ("today"). Patching these boxes in-place sets the true Charmera shot date inside the MP4 container
 * so Google Photos, Android Gallery, macOS, and desktop players sort transcoded clips accurately.
 */
object Mp4CreationTimePatcher {
  /** Exact seconds between 1904-01-01T00:00:00Z (QuickTime/ISO-BMFF epoch) and 1970-01-01T00:00:00Z. */
  const val MP4_EPOCH_OFFSET_SECONDS: Long = 2_082_844_800L

  private const val MAX_BOX_DEPTH = 8
  private const val MAX_BOXES_VISITED = 10_000
  private val containerBoxTypes = setOf("moov", "trak", "mdia")
  private val timestampBoxTypes = setOf("mvhd", "tkhd", "mdhd")

  fun unixMillisToMp4Seconds(unixEpochMillis: Long): Long =
    ((unixEpochMillis / 1000L) + MP4_EPOCH_OFFSET_SECONDS).coerceAtLeast(0L)

  fun patchInPlace(
    target: RandomAccessReadWriteTarget,
    shotUnixEpochMillis: Long,
  ): Mp4PatchSummary {
    val mp4Seconds = unixMillisToMp4Seconds(shotUnixEpochMillis)
    var patched = 0
    var visited = 0

    fun walkBoxes(start: Long, end: Long, depth: Int) {
      if (depth > MAX_BOX_DEPTH || start >= end) return
      var pos = start
      val hdr = ByteArray(8)
      val largeSizeBuf = ByteArray(8)

      while (pos + 8L <= end && visited < MAX_BOXES_VISITED) {
        if (target.readAt(pos, hdr, 0, 8) < 8) break
        visited++

        val size32 = readU32BE(hdr, 0)
        val boxType = ascii4(hdr, 4)

        val headerLen: Long
        val boxSize: Long
        when (size32) {
          0L -> {
            headerLen = 8L
            boxSize = end - pos
          }
          1L -> {
            if (pos + 16L > end || target.readAt(pos + 8L, largeSizeBuf, 0, 8) < 8) break
            headerLen = 16L
            boxSize = readI64BE(largeSizeBuf, 0)
          }
          else -> {
            headerLen = 8L
            boxSize = size32
          }
        }

        if (boxSize < headerLen || pos + boxSize > end) break
        val payloadStart = pos + headerLen
        val boxEnd = pos + boxSize

        when (boxType) {
          in containerBoxTypes -> walkBoxes(payloadStart, boxEnd, depth + 1)
          in timestampBoxTypes -> {
            if (patchFullBoxTimestamps(target, payloadStart, boxEnd, mp4Seconds)) {
              patched++
            }
          }
        }

        pos = boxEnd
      }
    }

    walkBoxes(0L, target.sizeBytes, 0)
    return Mp4PatchSummary(patchedBoxes = patched, mp4EpochSeconds = mp4Seconds)
  }

  private fun patchFullBoxTimestamps(
    target: RandomAccessReadWriteTarget,
    payloadStart: Long,
    boxEnd: Long,
    mp4Seconds: Long,
  ): Boolean {
    if (payloadStart + 4L > boxEnd) return false
    val versionFlags = ByteArray(4)
    if (target.readAt(payloadStart, versionFlags, 0, 4) < 4) return false

    val version = versionFlags[0].toInt() and 0xFF
    val timeStart = payloadStart + 4L
    return when (version) {
      0 -> {
        if (timeStart + 8L > boxEnd) return false
        val clamped = mp4Seconds.coerceIn(0L, 0xFFFFFFFFL)
        val encoded = ByteArray(8)
        writeU32BE(encoded, 0, clamped)
        writeU32BE(encoded, 4, clamped)
        target.writeAt(timeStart, encoded)
        true
      }
      1 -> {
        if (timeStart + 16L > boxEnd) return false
        val encoded = ByteArray(16)
        writeI64BE(encoded, 0, mp4Seconds)
        writeI64BE(encoded, 8, mp4Seconds)
        target.writeAt(timeStart, encoded)
        true
      }
      else -> false
    }
  }

  private fun ascii4(buf: ByteArray, offset: Int): String =
    charArrayOf(
      (buf[offset].toInt() and 0xFF).toChar(),
      (buf[offset + 1].toInt() and 0xFF).toChar(),
      (buf[offset + 2].toInt() and 0xFF).toChar(),
      (buf[offset + 3].toInt() and 0xFF).toChar(),
    ).concatToString()

  private fun readU32BE(buf: ByteArray, offset: Int): Long =
    ((buf[offset].toInt() and 0xFF).toLong() shl 24) or
      ((buf[offset + 1].toInt() and 0xFF).toLong() shl 16) or
      ((buf[offset + 2].toInt() and 0xFF).toLong() shl 8) or
      (buf[offset + 3].toInt() and 0xFF).toLong()

  private fun readI64BE(buf: ByteArray, offset: Int): Long =
    (readU32BE(buf, offset) shl 32) or readU32BE(buf, offset + 4)

  private fun writeU32BE(buf: ByteArray, offset: Int, value: Long) {
    buf[offset] = ((value ushr 24) and 0xFFL).toByte()
    buf[offset + 1] = ((value ushr 16) and 0xFFL).toByte()
    buf[offset + 2] = ((value ushr 8) and 0xFFL).toByte()
    buf[offset + 3] = (value and 0xFFL).toByte()
  }

  private fun writeI64BE(buf: ByteArray, offset: Int, value: Long) {
    writeU32BE(buf, offset, (value ushr 32) and 0xFFFFFFFFL)
    writeU32BE(buf, offset + 4, value and 0xFFFFFFFFL)
  }
}
