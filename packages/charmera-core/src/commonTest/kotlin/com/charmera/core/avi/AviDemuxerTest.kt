package com.charmera.core.avi

import com.charmera.core.forEachDamagedCopy
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AviDemuxerTest {

  @Test
  fun parsesCharmeraAviPackerV3WithRepeatedIdx1FrameHoldTiming() {
    // Reproduces real hardware DCIM/MOVI0004.avi structure:
    // 3 unique 00dc JPEG frames (with 16 trailing bytes after FFD9) repeated 3x each in idx1 -> 9 logical frames @ 30fps,
    // interleaved with JUNK chunks + 16kHz mono 16-bit PCM 01wb audio + trailing LIST INFO ICRD=2010-06-29.
    val cleanJpeg0 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xC0.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
    val cleanJpeg1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xC0.toByte(), 0x03, 0x04, 0xFF.toByte(), 0xD9.toByte())
    val cleanJpeg2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xC0.toByte(), 0x05, 0x06, 0xFF.toByte(), 0xD9.toByte())
    val trailingPad = ByteArray(16) { 0x7E }

    val aviBytes = buildSyntheticCharmeraAvi(
      width = 1440,
      height = 1080,
      fps = 30,
      physicalFrames = listOf(cleanJpeg0 + trailingPad, cleanJpeg1 + trailingPad, cleanJpeg2 + trailingPad),
      repeatEachFrame = 3,
      pcmBytes = ByteArray(9600) { (it and 0x7F).toByte() }, // 300ms @ 16kHz 16-bit mono
      includeIdx1 = true,
      icrd = "2010-06-29",
    )

    val source = ByteArrayByteSource(aviBytes)
    val parsed = assertIs<AviParseResult.Success>(AviDemuxer.parse(source)).index

    assertEquals(1440, parsed.video.width)
    assertEquals(1080, parsed.video.height)
    assertEquals(30.0, parsed.video.fps, 0.001)
    assertEquals("MJPG", parsed.video.fourCc)

    val audio = assertNotNull(parsed.audio)
    assertTrue(audio.isPcm16)
    assertEquals(1, audio.channels)
    assertEquals(16_000, audio.sampleRateHz)
    assertEquals(16, audio.bitsPerSample)

    // Critical idx1 frame-hold check: 9 logical frames backed by 3 unique physical frames!
    assertTrue(parsed.usedIdx1Timeline)
    assertEquals(9, parsed.videoFrames.size)
    assertEquals(3, parsed.uniquePhysicalVideoFrames)
    assertEquals(300L, parsed.durationMs)
    assertFalse(parsed.videoFrames[0].isDuplicateOfPrevious)
    assertTrue(parsed.videoFrames[1].isDuplicateOfPrevious)
    assertTrue(parsed.videoFrames[2].isDuplicateOfPrevious)
    assertFalse(parsed.videoFrames[3].isDuplicateOfPrevious)
    assertTrue(parsed.videoFrames[4].isDuplicateOfPrevious)

    // Diagnostics captured accurately
    assertEquals("GP\$322 Generalplus AviPackerV3 20140916", parsed.muxerSignature)
    assertEquals("2010-06-29", parsed.ignoredContainerIcrd)

    // Frame reader trims the 16 trailing alignment bytes after FFD9!
    val frame0 = assertNotNull(AviDemuxer.readVideoFrameJpeg(source, parsed.videoFrames[0]))
    assertContentEquals(cleanJpeg0, frame0)

    val thumb = assertNotNull(AviDemuxer.extractFirstThumbnailJpeg(source, parsed))
    assertContentEquals(cleanJpeg0, thumb)

    // Audio chunk readable
    assertEquals(1, parsed.audioChunks.size)
    assertEquals(9600, AviDemuxer.readAudioChunk(source, parsed.audioChunks[0])?.size)
  }

  @Test
  fun fallsBackToSequentialMoviScanWhenIdx1IsMissing() {
    val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xAA.toByte(), 0xFF.toByte(), 0xD9.toByte())
    val aviBytes = buildSyntheticCharmeraAvi(
      width = 1440,
      height = 1080,
      fps = 30,
      physicalFrames = listOf(jpeg, jpeg),
      repeatEachFrame = 1,
      pcmBytes = ByteArray(3200),
      includeIdx1 = false,
      icrd = null,
    )

    val parsed = assertIs<AviParseResult.Success>(AviDemuxer.parse(ByteArrayByteSource(aviBytes))).index
    assertFalse(parsed.usedIdx1Timeline)
    assertEquals(2, parsed.videoFrames.size)
    assertEquals(2, parsed.uniquePhysicalVideoFrames)
    assertEquals(1, parsed.audioChunks.size)
  }

  @Test
  fun rejectsMalformedTruncatedAndOversizedAviInputsSafely() {
    assertIs<AviParseResult.Failure>(AviDemuxer.parse(ByteArrayByteSource(byteArrayOf())))
    assertIs<AviParseResult.Failure>(AviDemuxer.parse(ByteArrayByteSource("NOT_AN_AVI_FILE_AT_ALL".encodeToByteArray())))
    // RIFF/AVI claiming 0x7FFFFFFF size with no movi
    val hugeHeader = "RIFF".encodeToByteArray() + u32(0x7FFFFFFF) + "AVI ".encodeToByteArray() +
      "JUNK".encodeToByteArray() + u32(0x7FFFFFFF)
    assertIs<AviParseResult.Failure>(AviDemuxer.parse(ByteArrayByteSource(hugeHeader)))
  }

  @Test
  fun damagedVideosNeverCrashTheParser() {
    val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xAA.toByte(), 0xFF.toByte(), 0xD9.toByte())
    for (includeIdx1 in listOf(true, false)) {
      val avi = buildSyntheticCharmeraAvi(
        width = 1440,
        height = 1080,
        fps = 30,
        physicalFrames = listOf(jpeg, jpeg),
        repeatEachFrame = 2,
        pcmBytes = ByteArray(320),
        includeIdx1 = includeIdx1,
        icrd = "2010-06-29",
      )
      forEachDamagedCopy(avi) { damaged ->
        val source = ByteArrayByteSource(damaged)
        val parsed = AviDemuxer.parse(source)
        if (parsed is AviParseResult.Success) {
          parsed.index.videoFrames.forEach { AviDemuxer.readVideoFrameJpeg(source, it) }
          parsed.index.audioChunks.forEach { AviDemuxer.readAudioChunk(source, it) }
        }
      }
    }
  }

  private fun buildSyntheticCharmeraAvi(
    width: Int,
    height: Int,
    fps: Int,
    physicalFrames: List<ByteArray>,
    repeatEachFrame: Int,
    pcmBytes: ByteArray,
    includeIdx1: Boolean,
    icrd: String?,
  ): ByteArray {
    val logicalFrameCount = physicalFrames.size * repeatEachFrame
    val avih = ByteArray(56).apply {
      putU32(this, 0, 1_000_000 / fps)
      putU32(this, 16, logicalFrameCount)
      putU32(this, 24, 2) // 2 streams
      putU32(this, 32, width)
      putU32(this, 36, height)
    }

    val vidStrh = ByteArray(56).apply {
      "vids".encodeToByteArray().copyInto(this, 0)
      "mjpg".encodeToByteArray().copyInto(this, 4)
      putU32(this, 20, 1) // scale
      putU32(this, 24, fps) // rate
      putU32(this, 32, logicalFrameCount)
    }
    val vidStrf = ByteArray(40).apply {
      putU32(this, 0, 40)
      putU32(this, 4, width)
      putU32(this, 8, height)
      putU16(this, 12, 1)
      putU16(this, 14, 24)
      "MJPG".encodeToByteArray().copyInto(this, 16)
    }
    val vidStrl = listChunk("strl", chunk("strh", vidStrh) + chunk("strf", vidStrf))

    val audStrh = ByteArray(56).apply {
      "auds".encodeToByteArray().copyInto(this, 0)
      putU32(this, 20, 2) // scale
      putU32(this, 24, 32_000) // rate -> 16000 Hz
      putU32(this, 32, pcmBytes.size / 2)
      putU32(this, 44, 2)
    }
    val audStrf = ByteArray(16).apply {
      putU16(this, 0, 0x0001) // PCM
      putU16(this, 2, 1) // mono
      putU32(this, 4, 16_000)
      putU32(this, 8, 32_000)
      putU16(this, 12, 2)
      putU16(this, 14, 16)
    }
    val audStrl = listChunk("strl", chunk("strh", audStrh) + chunk("strf", audStrf))
    val junkSig = chunk("JUNK", "GP\$322 Generalplus AviPackerV3 20140916\u0000".encodeToByteArray())
    val hdrl = listChunk("hdrl", chunk("avih", avih) + vidStrl + audStrl + junkSig)

    // Build movi payload & record relative offsets (from 'movi' 4cc start, so first chunk is at offset 4)
    val moviChunks = mutableListOf<ByteArray>()
    val idxEntries = mutableListOf<ByteArray>()
    var relCursor = 4

    physicalFrames.forEachIndexed { idx, jpeg ->
      val dcChunk = chunk("00dc", jpeg)
      val dcOffset = relCursor
      moviChunks += dcChunk
      relCursor += dcChunk.size

      repeat(repeatEachFrame) {
        idxEntries += idx1Entry("00dc", 0x10, dcOffset, jpeg.size)
      }

      // Interleave Generalplus JUNK chunk just like real DCIM/MOVI0004.avi
      val junk = chunk("JUNK", ByteArray(20))
      moviChunks += junk
      relCursor += junk.size

      if (idx == 0 && pcmBytes.isNotEmpty()) {
        val wbChunk = chunk("01wb", pcmBytes)
        val wbOffset = relCursor
        moviChunks += wbChunk
        relCursor += wbChunk.size
        idxEntries += idx1Entry("01wb", 0x10, wbOffset, pcmBytes.size)
      }
    }

    val moviBody = concat(moviChunks)
    val movi = listChunk("movi", moviBody)
    val idx1 = if (includeIdx1) chunk("idx1", concat(idxEntries)) else byteArrayOf()
    val info = if (icrd != null) listChunk("INFO", chunk("ICRD", (icrd + "\u0000").encodeToByteArray())) else byteArrayOf()

    val body = "AVI ".encodeToByteArray() + hdrl + movi + idx1 + info
    return "RIFF".encodeToByteArray() + u32(body.size) + body
  }

  private fun chunk(id: String, payload: ByteArray): ByteArray {
    val pad = if (payload.size % 2 == 1) byteArrayOf(0) else byteArrayOf()
    return id.encodeToByteArray() + u32(payload.size) + payload + pad
  }

  private fun listChunk(type: String, payload: ByteArray): ByteArray =
    chunk("LIST", type.encodeToByteArray() + payload)

  private fun idx1Entry(id: String, flags: Int, offset: Int, size: Int): ByteArray =
    id.encodeToByteArray() + u32(flags) + u32(offset) + u32(size)

  private fun concat(parts: List<ByteArray>): ByteArray {
    val out = ByteArray(parts.sumOf { it.size })
    var pos = 0
    for (p in parts) {
      p.copyInto(out, pos)
      pos += p.size
    }
    return out
  }

  private fun u32(v: Int): ByteArray = ByteArray(4).also { putU32(it, 0, v) }
  private fun putU16(buf: ByteArray, off: Int, v: Int) {
    buf[off] = (v and 0xFF).toByte()
    buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
  }
  private fun putU32(buf: ByteArray, off: Int, v: Int) {
    buf[off] = (v and 0xFF).toByte()
    buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
    buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
    buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
  }
}
