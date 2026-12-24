package com.charmera.core.scanner

import com.charmera.core.model.MediaType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
}
