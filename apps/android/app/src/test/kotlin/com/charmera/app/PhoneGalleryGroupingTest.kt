package com.charmera.app

import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.core.model.MediaType
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneGalleryGroupingTest {

  @Test
  fun groupsMediaNewestFirstByLocalDate() {
    val dec22Morning = LocalDate.of(2026, 12, 22).atTime(9, 15).toInstant(ZoneOffset.UTC).toEpochMilli()
    val dec22Evening = LocalDate.of(2026, 12, 22).atTime(18, 40).toInstant(ZoneOffset.UTC).toEpochMilli()
    val dec23Noon = LocalDate.of(2026, 12, 23).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    val items = listOf(
      PhoneMediaItem("img:1", 1L, "content://media/1", "PICT0001.jpg", MediaType.Photo, 120_000, dec22Morning),
      PhoneMediaItem("img:2", 2L, "content://media/2", "PICT0002.jpg", MediaType.Photo, 130_000, dec23Noon),
      PhoneMediaItem("img:3", 3L, "content://media/3", "PICT0003.jpg", MediaType.Photo, 140_000, dec22Evening),
    )

    val groups = PhoneMediaGrouper.groupChronologically(items, ZoneOffset.UTC)
    assertEquals(2, groups.size)
    assertEquals(LocalDate.of(2026, 12, 23), groups[0].date)
    assertEquals(listOf("PICT0002.jpg"), groups[0].items.map { it.displayName })

    assertEquals(LocalDate.of(2026, 12, 22), groups[1].date)
    assertEquals(listOf("PICT0003.jpg", "PICT0001.jpg"), groups[1].items.map { it.displayName })
  }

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
