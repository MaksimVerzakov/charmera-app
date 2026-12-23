package com.charmera.app.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvertedVideoCheckTest {
  private val tenSeconds = 10_000_000L

  private fun check(videoUs: Long?, audioUs: Long?, expectedAudioUs: Long? = tenSeconds) =
    findConvertedVideoProblem(tenSeconds, expectedAudioUs, TrackDurations(videoUs, audioUs))

  @Test
  fun completeVideoIsAccepted() {
    assertNull(check(videoUs = tenSeconds, audioUs = tenSeconds + 64_000L))
    assertNull(check(videoUs = tenSeconds - 33_333L, audioUs = null, expectedAudioUs = null))
  }

  @Test
  fun missingTracksAreRejected() {
    assertEquals("The converted video has no picture.", check(videoUs = null, audioUs = tenSeconds))
    assertEquals("The converted video has no sound.", check(videoUs = tenSeconds, audioUs = null))
  }

  @Test
  fun shortTracksAreRejected() {
    assertEquals("The converted video has the wrong length.", check(videoUs = 9_000_000L, audioUs = tenSeconds))
    assertEquals("The converted sound has the wrong length.", check(videoUs = tenSeconds, audioUs = 5_000_000L))
    assertEquals("The converted video has the wrong length.", check(videoUs = 0L, audioUs = tenSeconds))
  }

  @Test
  fun aVeryShortClipStillNeedsALength() {
    assertEquals(
      "The converted video has the wrong length.",
      findConvertedVideoProblem(33_333L, null, TrackDurations(videoUs = 0L, audioUs = null)),
    )
  }

  @Test
  fun onlyAFewDamagedFramesAreTolerated() {
    assertFalse(hasTooManyDamagedFrames(damaged = 1, total = 10))
    assertFalse(hasTooManyDamagedFrames(damaged = 6, total = 300))
    assertTrue(hasTooManyDamagedFrames(damaged = 7, total = 300))
  }
}
