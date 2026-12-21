package com.charmera.core.date

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class CaptureDateResolverTest {

  private val utc = TimeZone.UTC

  @Test
  fun repairsCharmeraExtraColonExifTimestamp() {
    val resolved = CaptureDateResolver.resolve(
      exifDateTimeOriginal = "2026:12:21:19:12:35",
      fileName = "PICT0000.jpg",
      fileLastModifiedEpochMs = LocalDateTime(2026, 12, 21, 19, 12, 36).toInstant(utc).toEpochMilliseconds(),
      timeZone = utc,
    )

    assertEquals(CaptureDateSource.ExifRepairedColon, resolved.source)
    assertTrue(resolved.wasColonBugRepaired)
    assertEquals("2026:12:21 19:12:35", resolved.exifFormatted)
    assertEquals(LocalDateTime(2026, 12, 21, 19, 12, 35), resolved.localDateTime)
    assertEquals("+00:00", resolved.offsetTime)
  }

  @Test
  fun acceptsValidStandardExifTimestampWithoutMarkingRepaired() {
    val resolved = CaptureDateResolver.resolve(
      exifDateTimeOriginal = "2026:12:22 10:15:00",
      timeZone = TimeZone.of("UTC+13"),
    )

    assertEquals(CaptureDateSource.ExifOriginal, resolved.source)
    assertFalse(resolved.wasColonBugRepaired)
    assertEquals("2026:12:22 10:15:00", resolved.exifFormatted)
    assertEquals("+13:00", resolved.offsetTime)
  }

  @Test
  fun rejectsBogus2010FactoryExifDateWhenMtimeIsPlausible() {
    val plausibleMtime = LocalDateTime(2026, 12, 22, 12, 36, 8).toInstant(utc).toEpochMilliseconds()
    val resolved = CaptureDateResolver.resolve(
      exifDateTimeOriginal = "2010:06:29 00:00:00",
      fileName = "MOVI0004.avi",
      fileLastModifiedEpochMs = plausibleMtime,
      timeZone = utc,
    )

    assertEquals(CaptureDateSource.FileMtime, resolved.source)
    assertEquals("2026:12:22 12:36:08", resolved.exifFormatted)
  }

  @Test
  fun fallsBackToFilenameTimestampBeforeMtime() {
    val mtime = LocalDateTime(2026, 12, 25, 0, 0, 0).toInstant(utc).toEpochMilliseconds()
    val resolved = CaptureDateResolver.resolve(
      exifDateTimeOriginal = null,
      fileName = "IMG_20261221_191235.jpg",
      fileLastModifiedEpochMs = mtime,
      timeZone = utc,
    )

    assertEquals(CaptureDateSource.Filename, resolved.source)
    assertEquals("2026:12:21 19:12:35", resolved.exifFormatted)
  }

  @Test
  fun rejectsInvalidCalendarDatesSafely() {
    assertNull(CaptureDateResolver.parseExifDateString("0000:00:00 00:00:00"))
    assertNull(CaptureDateResolver.parseExifDateString("2026:13:01 12:00:00"))
    assertNull(CaptureDateResolver.parseExifDateString("2025:02:29 12:00:00")) // non-leap year
    assertEquals(
      LocalDateTime(2024, 2, 29, 12, 0, 0),
      CaptureDateResolver.parseExifDateString("2024:02:29:12:00:00")?.first, // leap year
    )
  }
}
