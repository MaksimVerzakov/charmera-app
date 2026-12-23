package com.charmera.core.mp4

import com.charmera.core.forEachDamagedCopy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class Mp4CreationTimePatcherTest {

  @Test
  fun patchesMvhdTkhdAndMdhdVersion0AndVersion1Boxes() {
    val shotMillis = LocalDateTime(2026, 12, 22, 12, 36, 8)
      .toInstant(TimeZone.UTC)
      .toEpochMilliseconds()
    val expectedMp4Sec = Mp4CreationTimePatcher.unixMillisToMp4Seconds(shotMillis)

    // Construct minimal synthetic MP4: ftyp + mdat + moov(mvhd v0 + trak(tkhd v1 + mdia(mdhd v0)))
    val ftyp = box("ftyp", "isom\u0000\u0000\u0002\u0000".encodeToByteArray())
    val mdat = box("mdat", ByteArray(16) { 0x55 })
    val mvhd = fullBox("mvhd", version = 0, payload = ByteArray(96))
    val tkhd = fullBox("tkhd", version = 1, payload = ByteArray(92))
    val mdhd = fullBox("mdhd", version = 0, payload = ByteArray(20))
    val mdia = box("mdia", mdhd)
    val trak = box("trak", tkhd + mdia)
    val moov = box("moov", mvhd + trak)

    val target = ByteArrayReadWriteTarget(ftyp + mdat + moov)
    val summary = Mp4CreationTimePatcher.patchInPlace(target, shotMillis)

    assertEquals(3, summary.patchedBoxes)
    assertEquals(expectedMp4Sec, summary.mp4EpochSeconds)

    // Verify mvhd (v0: 32-bit creation_time & modification_time)
    val mvhdTimeOff = ftyp.size + mdat.size + 8 + 12
    assertEquals(expectedMp4Sec, readU32BE(target.bytes, mvhdTimeOff))
    assertEquals(expectedMp4Sec, readU32BE(target.bytes, mvhdTimeOff + 4))

    // Verify tkhd (v1: 64-bit creation_time & modification_time)
    val tkhdTimeOff = ftyp.size + mdat.size + 8 + mvhd.size + 8 + 12
    assertEquals(expectedMp4Sec, readI64BE(target.bytes, tkhdTimeOff))
    assertEquals(expectedMp4Sec, readI64BE(target.bytes, tkhdTimeOff + 8))

    // Verify mdhd (v0: 32-bit creation_time & modification_time)
    val mdhdTimeOff = ftyp.size + mdat.size + 8 + mvhd.size + 8 + tkhd.size + 8 + 12
    assertEquals(expectedMp4Sec, readU32BE(target.bytes, mdhdTimeOff))
    assertEquals(expectedMp4Sec, readU32BE(target.bytes, mdhdTimeOff + 4))
  }

  @Test
  fun handlesMalformedAndTruncatedBoxesSafelyWithoutThrowing() {
    val truncated = ByteArrayReadWriteTarget(byteArrayOf(0x00, 0x00, 0x00, 0xFF.toByte(), 'm'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte(), 'v'.code.toByte()))
    val result = Mp4CreationTimePatcher.patchInPlace(truncated, 1_700_000_000_000L)
    assertEquals(0, result.patchedBoxes)

    val empty = ByteArrayReadWriteTarget(byteArrayOf())
    assertEquals(0, Mp4CreationTimePatcher.patchInPlace(empty, 1_700_000_000_000L).patchedBoxes)
  }

  @Test
  fun damagedVideosNeverCrashThePatcher() {
    val trak = box("trak", fullBox("tkhd", version = 1, payload = ByteArray(92)))
    val mp4 = box("ftyp", ByteArray(8)) + box("moov", fullBox("mvhd", version = 0, payload = ByteArray(96)) + trak)
    forEachDamagedCopy(mp4) { damaged ->
      Mp4CreationTimePatcher.patchInPlace(ByteArrayReadWriteTarget(damaged), 1_700_000_000_000L)
    }
  }

  private fun box(type: String, payload: ByteArray): ByteArray {
    val size = 8 + payload.size
    val out = ByteArray(size)
    out[0] = ((size ushr 24) and 0xFF).toByte()
    out[1] = ((size ushr 16) and 0xFF).toByte()
    out[2] = ((size ushr 8) and 0xFF).toByte()
    out[3] = (size and 0xFF).toByte()
    type.encodeToByteArray().copyInto(out, 4)
    payload.copyInto(out, 8)
    return out
  }

  private fun fullBox(type: String, version: Int, payload: ByteArray): ByteArray {
    val full = ByteArray(4 + payload.size)
    full[0] = version.toByte()
    payload.copyInto(full, 4)
    return box(type, full)
  }

  private fun readU32BE(buf: ByteArray, offset: Int): Long =
    ((buf[offset].toInt() and 0xFF).toLong() shl 24) or
      ((buf[offset + 1].toInt() and 0xFF).toLong() shl 16) or
      ((buf[offset + 2].toInt() and 0xFF).toLong() shl 8) or
      (buf[offset + 3].toInt() and 0xFF).toLong()

  private fun readI64BE(buf: ByteArray, offset: Int): Long =
    (readU32BE(buf, offset) shl 32) or readU32BE(buf, offset + 4)
}
