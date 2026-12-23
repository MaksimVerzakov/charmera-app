package com.charmera.app.data.media

import com.charmera.core.model.MediaType
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaDescriptionsTest {
  @Test
  fun describesTypeAndDateInsteadOfTheFileName() {
    val item = PhoneMediaItem("vid:1", 1L, "", "MOVI0003.mp4", MediaType.Video, 1L, 1_797_942_900_000L)

    assertEquals("Video, Tuesday 22 December 2026, 12:35", item.spokenDescription(ZoneOffset.UTC, Locale.UK))
  }

  @Test
  fun imageMemoryIsCountedByPixels() {
    assertEquals(6_075, imageKilobytes(1440, 1080))
    assertEquals(1, imageKilobytes(1, 1))
    assertEquals(64 * 1024, imageCacheKilobytes(256L * 1024 * 1024))
  }
}
