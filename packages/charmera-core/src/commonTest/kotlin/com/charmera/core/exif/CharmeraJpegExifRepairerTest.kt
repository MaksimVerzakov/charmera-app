package com.charmera.core.exif

import com.charmera.core.date.CaptureDateSource
import com.charmera.core.forEachDamagedCopy
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class CharmeraJpegExifRepairerTest {

  private val utc = TimeZone.UTC

  @Test
  fun repairsAllFiveVerifiedCharmeraDefectsLosslessly() {
    val scanPayload = byteArrayOf(
      0xFF.toByte(), 0xDA.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00,
      0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88.toByte(),
      0xFF.toByte(), 0xD9.toByte(),
    )
    val syntheticCharmeraJpeg = buildSyntheticCharmeraJpeg(
      sofWidth = 1440,
      sofHeight = 1080,
      malformedDate = "2026:12:21:19:12:35",
      scanPayload = scanPayload,
    )

    val mtimeMs = LocalDateTime(2026, 12, 21, 19, 12, 36).toInstant(utc).toEpochMilliseconds()

    // 1. Inspect before repair confirms all 5 defects detected
    val inspectBefore = assertIs<ExifInspectResult.Success>(
      CharmeraJpegExifRepairer.inspect(syntheticCharmeraJpeg, "PICT0000.jpg", mtimeMs, utc),
    ).inspection

    assertEquals(1440, inspectBefore.width)
    assertEquals(1080, inspectBefore.height)
    assertEquals(640, inspectBefore.existingExifWidth)
    assertEquals(480, inspectBefore.existingExifHeight)
    assertEquals("Generalplus", inspectBefore.existingMake)
    assertEquals("CBB3", inspectBefore.existingModel)
    assertEquals(CaptureDateSource.ExifRepairedColon, inspectBefore.resolvedDate.source)
    assertTrue(inspectBefore.hadMisplacedApp1)
    assertTrue(inspectBefore.hadOutOfBoundsTags)
    assertTrue(inspectBefore.hadWrongDimensions)
    assertTrue(inspectBefore.needsRepair)

    // 2. Repair losslessly
    val repaired = assertIs<ExifRepairResult.Success>(
      CharmeraJpegExifRepairer.repair(syntheticCharmeraJpeg, "PICT0000.jpg", mtimeMs, utc),
    )
    val outBytes = repaired.repairedBytes

    // Verify SOI followed immediately by clean APP1 (0xFF 0xE1)
    assertEquals(0xFF, outBytes[0].toInt() and 0xFF)
    assertEquals(0xD8, outBytes[1].toInt() and 0xFF)
    assertEquals(0xFF, outBytes[2].toInt() and 0xFF)
    assertEquals(0xE1, outBytes[3].toInt() and 0xFF)

    // Verify compressed SOS..EOI scan payload is byte-for-byte identical (lossless!)
    val outTail = outBytes.copyOfRange(outBytes.size - scanPayload.size, outBytes.size)
    assertContentEquals(scanPayload, outTail)

    // 3. Re-inspect repaired bytes confirms 0 defects remain and exposure tags preserved
    val inspectAfter = assertIs<ExifInspectResult.Success>(
      CharmeraJpegExifRepairer.inspect(outBytes, "PICT0000.jpg", mtimeMs, utc),
    ).inspection

    assertEquals(1440, inspectAfter.width)
    assertEquals(1080, inspectAfter.height)
    assertEquals(1440, inspectAfter.existingExifWidth)
    assertEquals(1080, inspectAfter.existingExifHeight)
    assertEquals("KODAK", inspectAfter.existingMake)
    assertEquals("CHARMERA", inspectAfter.existingModel)
    assertEquals(CaptureDateSource.ExifOriginal, inspectAfter.resolvedDate.source)
    assertEquals("2026:12:21 19:12:35", inspectAfter.resolvedDate.exifFormatted)
    assertFalse(inspectAfter.hadMisplacedApp1)
    assertFalse(inspectAfter.hadOutOfBoundsTags)
    assertFalse(inspectAfter.hadWrongDimensions)
    assertFalse(inspectAfter.needsRepair)

    // Preserved real camera exposure metadata
    assertEquals(ExifRational(1, 50), inspectAfter.preservedExposure.exposureTime)
    assertEquals(ExifRational(30, 10), inspectAfter.preservedExposure.fNumber)
    assertEquals(153, inspectAfter.preservedExposure.isoSpeedRatings)
    assertEquals(ExifRational(50, 10), inspectAfter.preservedExposure.focalLength)
  }

  @Test
  fun injectsCleanExifWhenSourceJpegHasNoApp1Block() {
    val scan = byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0xAA.toByte(), 0xFF.toByte(), 0xD9.toByte())
    val sof0 = buildSof0Segment(1440, 1080)
    val bareJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + sof0 + scan
    val mtimeMs = LocalDateTime(2026, 12, 22, 11, 30, 0).toInstant(utc).toEpochMilliseconds()

    val repaired = assertIs<ExifRepairResult.Success>(
      CharmeraJpegExifRepairer.repair(bareJpeg, "PICT0009.jpg", mtimeMs, utc),
    )

    val after = assertIs<ExifInspectResult.Success>(
      CharmeraJpegExifRepairer.inspect(repaired.repairedBytes, "PICT0009.jpg", mtimeMs, utc),
    ).inspection
    assertEquals("KODAK", after.existingMake)
    assertEquals("CHARMERA", after.existingModel)
    assertEquals("2026:12:22 11:30:00", after.resolvedDate.exifFormatted)
    assertEquals(1440, after.existingExifWidth)
    assertEquals(1080, after.existingExifHeight)
  }

  @Test
  fun rejectsMalformedTruncatedAndNonJpegInputsSafely() {
    assertIs<ExifRepairResult.Failure>(CharmeraJpegExifRepairer.repair(byteArrayOf()))
    assertIs<ExifRepairResult.Failure>(CharmeraJpegExifRepairer.repair("RIFF....AVI ".encodeToByteArray()))
    // Truncated segment claiming length 0xFFFF
    val truncated = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x00)
    assertIs<ExifRepairResult.Failure>(CharmeraJpegExifRepairer.repair(truncated))
    // Missing SOS marker
    val noSos = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + buildSof0Segment(1440, 1080) + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    assertIs<ExifRepairResult.Failure>(CharmeraJpegExifRepairer.repair(noSos))
  }

  @Test
  fun damagedPhotosNeverCrashTheRepair() {
    val jpeg = buildSyntheticCharmeraJpeg(
      sofWidth = 1440,
      sofHeight = 1080,
      malformedDate = "2026:12:21:19:12:35",
      scanPayload = byteArrayOf(
        0xFF.toByte(), 0xDA.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00,
        0x11, 0x22, 0xFF.toByte(), 0xD9.toByte(),
      ),
    )
    forEachDamagedCopy(jpeg) { damaged ->
      CharmeraJpegExifRepairer.inspect(damaged, "PICT0000.jpg", 0L, utc)
      CharmeraJpegExifRepairer.repair(damaged, "PICT0000.jpg", 0L, utc)
    }
  }

  /**
   * Builds a synthetic JPEG byte-for-byte modeled on real Charmera DCIM/PICT0000.jpg:
   * SOI -> SOF0(1440x1080) -> APP1(misplaced, extra-colon dates, OOB MakerNote & InteropIFD, 640x480) -> SOS..EOI.
   */
  private fun buildSyntheticCharmeraJpeg(
    sofWidth: Int,
    sofHeight: Int,
    malformedDate: String,
    scanPayload: ByteArray,
  ): ByteArray {
    val sof0 = buildSof0Segment(sofWidth, sofHeight)
    val brokenApp1 = buildBrokenCharmeraApp1(malformedDate)
    return byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + sof0 + brokenApp1 + scanPayload
  }

  private fun buildSof0Segment(width: Int, height: Int): ByteArray = byteArrayOf(
    0xFF.toByte(), 0xC0.toByte(),
    0x00, 0x0B, // length = 11
    0x08, // precision
    ((height ushr 8) and 0xFF).toByte(), (height and 0xFF).toByte(),
    ((width ushr 8) and 0xFF).toByte(), (width and 0xFF).toByte(),
    0x03, // components
    0x01, 0x22, 0x00,
  )

  private fun buildBrokenCharmeraApp1(malformedDate: String): ByteArray {
    // Little-endian TIFF with IFD0 (Make=Generalplus, Model=CBB3, DateTime=malformed, ExifIFDPtr)
    // + ExifIFD (ExposureTime=1/50, FNumber=30/10, ISO=153, DateTimeOriginal/Digitized=malformed,
    //            FocalLength=50/10, OOB MakerNote off=784 len=1164, 640x480, OOB InteropIFD=1948)
    val tiff = ByteArray(512)
    fun u16(off: Int, v: Int) {
      tiff[off] = (v and 0xFF).toByte()
      tiff[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }
    fun u32(off: Int, v: Int) {
      tiff[off] = (v and 0xFF).toByte()
      tiff[off + 1] = ((v ushr 8) and 0xFF).toByte()
      tiff[off + 2] = ((v ushr 16) and 0xFF).toByte()
      tiff[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    fun putBytes(off: Int, bytes: ByteArray) = bytes.copyInto(tiff, off)

    tiff[0] = 'I'.code.toByte(); tiff[1] = 'I'.code.toByte()
    u16(2, 42); u32(4, 8)

    // IFD0 at offset 8 (4 entries)
    val ifd0 = 8
    u16(ifd0, 4)
    val makeOff = 80; putBytes(makeOff, "Generalplus\u0000".encodeToByteArray())
    val modelOff = 100; putBytes(modelOff, "CBB3\u0000".encodeToByteArray())
    val dateOff = 120; putBytes(dateOff, (malformedDate + "\u0000").encodeToByteArray())
    val exifIfd = 160

    // entry 0: Make (0x010F)
    u16(ifd0 + 2, 0x010F); u16(ifd0 + 4, 2); u32(ifd0 + 6, 12); u32(ifd0 + 10, makeOff)
    // entry 1: Model (0x0110)
    u16(ifd0 + 14, 0x0110); u16(ifd0 + 16, 2); u32(ifd0 + 18, 5); u32(ifd0 + 22, modelOff)
    // entry 2: DateTime (0x0132)
    u16(ifd0 + 26, 0x0132); u16(ifd0 + 28, 2); u32(ifd0 + 30, 20); u32(ifd0 + 34, dateOff)
    // entry 3: ExifIFDPtr (0x8769)
    u16(ifd0 + 38, 0x8769); u16(ifd0 + 40, 4); u32(ifd0 + 42, 1); u32(ifd0 + 46, exifIfd)
    u32(ifd0 + 50, 0)

    // ExifIFD at offset 160 (10 entries)
    u16(exifIfd, 10)
    val expTimeOff = 320; u32(expTimeOff, 1); u32(expTimeOff + 4, 50)
    val fNumOff = 328; u32(fNumOff, 30); u32(fNumOff + 4, 10)
    val focalOff = 336; u32(focalOff, 50); u32(focalOff + 4, 10)

    var e = exifIfd + 2
    fun entry(tag: Int, type: Int, cnt: Int, valOrOff: Int) {
      u16(e, tag); u16(e + 2, type); u32(e + 4, cnt); u32(e + 8, valOrOff)
      e += 12
    }
    entry(0x829A, 5, 1, expTimeOff) // ExposureTime 1/50
    entry(0x829D, 5, 1, fNumOff)    // FNumber 3.0
    entry(0x8827, 3, 1, 153)        // ISO 153
    entry(0x9003, 2, 20, dateOff)   // DateTimeOriginal (extra colon)
    entry(0x9004, 2, 20, dateOff)   // DateTimeDigitized (extra colon)
    entry(0x920A, 5, 1, focalOff)   // FocalLength 5.0
    entry(0x927C, 7, 1164, 784)     // OOB MakerNote (real Charmera bug!)
    entry(0xA002, 3, 1, 640)        // Wrong width 640
    entry(0xA003, 3, 1, 480)        // Wrong height 480
    entry(0xA005, 4, 1, 1948)       // OOB InteropIFD pointer (real Charmera bug!)
    u32(e, 0)

    val exifHdr = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0)
    val segLen = 2 + exifHdr.size + tiff.size
    return byteArrayOf(
      0xFF.toByte(), 0xE1.toByte(),
      ((segLen ushr 8) and 0xFF).toByte(), (segLen and 0xFF).toByte(),
    ) + exifHdr + tiff
  }
}
