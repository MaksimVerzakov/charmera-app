package com.charmera.core.exif

import com.charmera.core.forEachDamagedCopy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.TimeZone

class JpegOrientationTest {

  private val bareJpeg = bytes(
    0xFF, 0xD8,
    0xFF, 0xC0, 0x00, 0x0B, 0x08, 0x04, 0x38, 0x05, 0xA0, 0x03, 0x01, 0x22, 0x00,
    0xFF, 0xDA, 0x00, 0x04, 0x00, 0x00, 0x2A, 0xFF, 0xD9,
  )
  private val importedJpeg =
    assertIs<ExifRepairResult.Success>(CharmeraJpegExifRepairer.repair(bareJpeg, "PICT0000.jpg", 0L, TimeZone.UTC))
      .repairedBytes

  @Test
  fun changingTheFoundByteTurnsAnImportedPhoto() {
    val tag = assertNotNull(JpegOrientation.find(importedJpeg))
    assertEquals(JpegOrientation.UPRIGHT, tag.value)

    val turned = importedJpeg.copyOf().also { it[tag.offset] = 6 }

    assertEquals(6, JpegOrientation.find(turned)?.value)
    val inspected = assertIs<ExifInspectResult.Success>(CharmeraJpegExifRepairer.inspect(turned)).inspection
    assertEquals(6, inspected.preservedExposure.orientation)
    assertEquals(1, turned.indices.count { turned[it] != importedJpeg[it] })
  }

  @Test
  fun readsBothByteOrders() {
    assertEquals(6, JpegOrientation.find(jpegWithOrientation(littleEndian = true, value = 6))?.value)
    val bigEndian = jpegWithOrientation(littleEndian = false, value = 8)
    val tag = assertNotNull(JpegOrientation.find(bigEndian))
    assertEquals(8, tag.value)
    assertEquals(8, bigEndian[tag.offset])
  }

  @Test
  fun fourQuarterTurnsEndWhereTheyStarted() {
    assertEquals(listOf(6, 3, 8, 1), generateSequence(6, JpegOrientation::turnedClockwise).take(4).toList())
    for (start in 1..8) {
      val seen = generateSequence(start, JpegOrientation::turnedClockwise).take(5).toList()
      assertEquals(start, seen.last())
      assertEquals(4, seen.distinct().size)
    }
  }

  @Test
  fun filesWithoutAnOrientationHaveNoTag() {
    assertNull(JpegOrientation.find(byteArrayOf()))
    assertNull(JpegOrientation.find(bareJpeg))
    assertNull(JpegOrientation.find("RIFF....AVI ".encodeToByteArray()))
  }

  @Test
  fun damagedPhotosNeverCrashOrPointOutsideTheFile() {
    forEachDamagedCopy(importedJpeg) { damaged ->
      JpegOrientation.find(damaged)?.let { assertTrue(it.offset in damaged.indices) }
    }
  }

  private fun jpegWithOrientation(littleEndian: Boolean, value: Int): ByteArray {
    fun u16(v: Int) = if (littleEndian) bytes(v, 0) else bytes(0, v)
    fun u32(v: Int) = if (littleEndian) bytes(v, 0, 0, 0) else bytes(0, 0, 0, v)
    val order = if (littleEndian) "II" else "MM"
    val entry = (if (littleEndian) bytes(0x12, 0x01) else bytes(0x01, 0x12)) + u16(3) + u32(1) + u16(value) + u16(0)
    val exif = "Exif".encodeToByteArray() + bytes(0, 0) + order.encodeToByteArray() + u16(42) + u32(8) + u16(1) + entry + u32(0)
    return bytes(0xFF, 0xD8, 0xFF, 0xE1, 0, exif.size + 2) + exif + bareJpeg.drop(2)
  }

  private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
