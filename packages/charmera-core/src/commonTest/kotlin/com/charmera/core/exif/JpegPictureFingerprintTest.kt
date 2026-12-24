package com.charmera.core.exif

import com.charmera.core.forEachDamagedCopy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.datetime.TimeZone

class JpegPictureFingerprintTest {

  private val camera = listOf(
    0xFF, 0xD8,
    0xFF, 0xC0, 0x00, 0x0B, 0x08, 0x04, 0x38, 0x05, 0xA0, 0x03, 0x01, 0x22, 0x00,
    0xFF, 0xDA, 0x00, 0x04, 0x00, 0x00, 0x2A, 0xFF, 0xD9,
  ).map { it.toByte() }.toByteArray()

  private fun imported(zone: TimeZone) =
    assertIs<ExifRepairResult.Success>(CharmeraJpegExifRepairer.repair(camera, "PICT0000.jpg", 1_790_000_000_000L, zone))
      .repairedBytes

  @Test
  fun otherMetadataAndATurnedPhotoAreTheSamePicture() {
    val expected = assertNotNull(JpegPictureFingerprint.of(camera))
    val photo = imported(TimeZone.UTC)
    val turned = photo.copyOf().also { it[assertNotNull(JpegOrientation.find(photo)).offset] = 6 }

    assertEquals(expected, JpegPictureFingerprint.of(photo))
    assertEquals(expected, JpegPictureFingerprint.of(turned))
    assertEquals(expected, JpegPictureFingerprint.of(imported(TimeZone.of("Pacific/Auckland"))))
  }

  @Test
  fun oneChangedOrMissingPictureByteIsAnotherPicture() {
    val expected = JpegPictureFingerprint.of(camera)
    assertNotEquals(expected, JpegPictureFingerprint.of(camera.copyOf().also { it[21] = 0x2B }))
    assertNotEquals(expected, JpegPictureFingerprint.of(camera.copyOf(camera.size - 1)))
  }

  @Test
  fun damagedAndOtherFilesDoNotCrash() {
    assertNull(JpegPictureFingerprint.of(ByteArray(0)))
    assertNull(JpegPictureFingerprint.of(ByteArray(100)))
    forEachDamagedCopy(imported(TimeZone.UTC)) { JpegPictureFingerprint.of(it) }
  }
}
