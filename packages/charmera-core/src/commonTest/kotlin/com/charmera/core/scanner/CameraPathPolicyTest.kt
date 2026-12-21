package com.charmera.core.scanner

import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaFilter
import com.charmera.core.model.MediaType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class CameraPathPolicyTest {

  @Test
  fun classifiesSupportedCharmeraMediaCaseInsensitively() {
    assertEquals(MediaType.Photo, CameraPathPolicy.classifyMediaType("PICT0000.jpg"))
    assertEquals(MediaType.Photo, CameraPathPolicy.classifyMediaType("IMG_0001.JPG"))
    assertEquals(MediaType.Photo, CameraPathPolicy.classifyMediaType("shot.JPEG"))
    assertEquals(MediaType.Video, CameraPathPolicy.classifyMediaType("MOVI0004.avi"))
    assertEquals(MediaType.Video, CameraPathPolicy.classifyMediaType("MOV00000.AVI"))
    assertNull(CameraPathPolicy.classifyMediaType("VIDEO.LST"))
    assertNull(CameraPathPolicy.classifyMediaType("._PICT0000.jpg"))
  }

  @Test
  fun rejectsPathTraversalAndUnsafeCharacters() {
    assertFalse(CameraPathPolicy.isSafeRelativePath("../secret.jpg"))
    assertFalse(CameraPathPolicy.isSafeRelativePath("DCIM/../../etc/passwd"))
    assertFalse(CameraPathPolicy.isSafeRelativePath("/DCIM/PICT0000.jpg"))
    assertFalse(CameraPathPolicy.isSafeRelativePath("DCIM\\PICT0000.jpg"))
    assertFalse(CameraPathPolicy.isSafeRelativePath("DCIM/bad\u0000name.jpg"))
    assertTrue(CameraPathPolicy.isSafeRelativePath("DCIM/PICT0000.jpg"))
    assertTrue(CameraPathPolicy.isSafeRelativePath("DCIM/MOVI0004.avi"))
  }

  @Test
  fun ignoresSystemAndHiddenEntries() {
    assertTrue(CameraPathPolicy.shouldIgnoreEntry("System Volume Information"))
    assertTrue(CameraPathPolicy.shouldIgnoreEntry("LOST.DIR"))
    assertTrue(CameraPathPolicy.shouldIgnoreEntry(".fseventsd"))
    assertTrue(CameraPathPolicy.shouldIgnoreEntry(".Spotlight-V100"))
    assertTrue(CameraPathPolicy.shouldIgnoreEntry("._MOVI0004.avi"))
    assertFalse(CameraPathPolicy.shouldIgnoreEntry("DCIM"))
    assertFalse(CameraPathPolicy.shouldIgnoreEntry("PHOTO"))
    assertFalse(CameraPathPolicy.shouldIgnoreEntry("VIDEO"))
  }

  @Test
  fun prioritizesDcimDirectoryFirst() {
    val dirs = listOf("MISC", "VIDEO", "PHOTO", "DCIM", "SPIDCIM")
    val ordered = dirs.sortedBy { CameraPathPolicy.directoryScanPriority(it) }
    assertEquals("DCIM", ordered.first())
    assertTrue(ordered.indexOf("DCIM") < ordered.indexOf("MISC"))
  }

  @Test
  fun groupsChronologicallyNewestFirstAndFiltersCorrectly() {
    val utc = TimeZone.UTC
    val dec22Morning = LocalDateTime(2026, 12, 22, 9, 0).toInstant(utc).toEpochMilliseconds()
    val dec22Noon = LocalDateTime(2026, 12, 22, 12, 36).toInstant(utc).toEpochMilliseconds()
    val dec21Evening = LocalDateTime(2026, 12, 21, 19, 12).toInstant(utc).toEpochMilliseconds()

    val items = listOf(
      CameraMediaItem("1", "PICT0000.jpg", "DCIM/PICT0000.jpg", "u1", MediaType.Photo, 100, dec21Evening, isSynced = true),
      CameraMediaItem("2", "PICT0003.jpg", "DCIM/PICT0003.jpg", "u2", MediaType.Photo, 200, dec22Morning, isSynced = false),
      CameraMediaItem("3", "MOVI0004.avi", "DCIM/MOVI0004.avi", "u3", MediaType.Video, 300, dec22Noon, isSynced = false),
    )

    val groups = CameraPathPolicy.groupChronologically(items, utc)
    assertEquals(2, groups.size)
    assertEquals(LocalDate(2026, 12, 22), groups[0].date)
    assertEquals(listOf("MOVI0004.avi", "PICT0003.jpg"), groups[0].items.map { it.displayName })
    assertEquals(LocalDate(2026, 12, 21), groups[1].date)

    assertEquals(2, CameraPathPolicy.filterItems(items, MediaFilter.Photos).size)
    assertEquals(1, CameraPathPolicy.filterItems(items, MediaFilter.Videos).size)
    assertEquals(2, CameraPathPolicy.filterItems(items, MediaFilter.Unsynced).size)
    assertEquals(3, CameraPathPolicy.filterItems(items, MediaFilter.All).size)
  }
}
