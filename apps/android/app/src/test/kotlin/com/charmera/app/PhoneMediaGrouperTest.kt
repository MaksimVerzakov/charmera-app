package com.charmera.app

import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneMediaGrouperTest {

  @Test
  fun formatsVideoDurationsCleanly() {
    assertNull(PhoneMediaGrouper.formatDuration(null))
    assertNull(PhoneMediaGrouper.formatDuration(0L))
    assertEquals("0:01", PhoneMediaGrouper.formatDuration(400L))
    assertEquals("0:06", PhoneMediaGrouper.formatDuration(6_230L))
    assertEquals("1:07", PhoneMediaGrouper.formatDuration(67_000L))
    assertEquals("1:02:05", PhoneMediaGrouper.formatDuration(3_725_000L))
  }

  @Test
  fun detectsAviVideosByExtensionOrMimeAndDeduplicatesFileStoreFallback() {
    val aviByExt = PhoneMediaItem("vid:1", 101L, "content://media/video/101", "MOVI0004.AVI", MediaType.Video, 4_200_000L, 1_797_970_000_000L, mimeType = "")
    val aviByMime = PhoneMediaItem("vid:2", 102L, "content://media/video/102", "clip", MediaType.Video, 2_100_000L, 1_797_970_000_000L, mimeType = "video/x-msvideo")
    val mp4Video = PhoneMediaItem("vid:3", 103L, "content://media/video/103", "MOVI0005.mp4", MediaType.Video, 3_000_000L, 1_797_970_000_000L, mimeType = "video/mp4")

    assertEquals(true, aviByExt.isAvi)
    assertEquals(true, aviByMime.isAvi)
    assertEquals(false, mp4Video.isAvi)

    val dupInFiles = PhoneMediaItem("avi:101", 101L, "content://media/file/101", "MOVI0004.AVI", MediaType.Video, 4_200_000L, 1_797_970_000_000L, mimeType = "video/x-msvideo")
    val uniqueInFiles = PhoneMediaItem("avi:205", 205L, "content://media/file/205", "MOVI0009.avi", MediaType.Video, 5_100_000L, 1_797_970_000_000L, mimeType = "video/x-msvideo")

    val merged = PhoneMediaGrouper.mergeVideosDeduplicated(
      videoStoreItems = listOf(aviByExt, mp4Video),
      fileStoreAviItems = listOf(dupInFiles, uniqueInFiles),
    )
    assertEquals(listOf("MOVI0004.AVI", "MOVI0005.mp4", "MOVI0009.avi"), merged.map { it.displayName })
  }
}
