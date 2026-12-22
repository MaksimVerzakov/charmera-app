package com.charmera.core.date

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class BatchDateOffsetCalculatorTest {

  private val utc = TimeZone.UTC

  @Test
  fun shiftsUnsetCameraBatchWhilePreservingExactRelativeIntervals() {
    // Camera RTC stuck at 2020-01-01 00:00:00; 3 shots taken 15s and 90s apart
    val shot0Original = LocalDateTime(2020, 1, 1, 0, 0, 0).toInstant(utc).toEpochMilliseconds()
    val shot1Original = shot0Original + 15_000L
    val shot2Original = shot0Original + 90_000L

    val desiredShot0 = LocalDateTime(2026, 12, 22, 13, 20, 0).toInstant(utc).toEpochMilliseconds()
    val offset = BatchDateOffsetCalculator.computeOffsetMillis(shot0Original, desiredShot0)

    val shifted0 = BatchDateOffsetCalculator.applyOffset(shot0Original, offset)
    val shifted1 = BatchDateOffsetCalculator.applyOffset(shot1Original, offset)
    val shifted2 = BatchDateOffsetCalculator.applyOffset(shot2Original, offset)

    assertEquals(desiredShot0, shifted0)
    assertEquals(15_000L, shifted1 - shifted0)
    assertEquals(90_000L, shifted2 - shifted0)

    val resolved = CaptureDateResolver.resolve(
      exifDateTimeOriginal = "2020:01:01:00:01:30",
      timeZone = utc,
      overrideEpochMs = shifted2,
    )
    assertEquals(CaptureDateSource.UserBatchOffset, resolved.source)
    assertEquals("2026:12:22 13:21:30", resolved.exifFormatted)
  }

  @Test
  fun formatsPositiveNegativeAndZeroOffsetsClearly() {
    assertEquals("No offset", BatchDateOffsetCalculator.formatOffsetSummary(0L))
    val twoDaysThreeHoursTenMin = ((2L * 24L + 3L) * 60L + 10L) * 60_000L
    assertEquals("+2d 3h 10m", BatchDateOffsetCalculator.formatOffsetSummary(twoDaysThreeHoursTenMin))
    assertEquals("-2d 3h 10m", BatchDateOffsetCalculator.formatOffsetSummary(-twoDaysThreeHoursTenMin))
  }
}
