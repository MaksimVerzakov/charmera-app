package com.charmera.core.gallery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SmartCropFocalPointTest {

  @Test
  fun uniformBlankImageDefaultsToCenter() {
    val w = 32
    val h = 24
    val gray = IntArray(w * h) { 0xFF808080.toInt() }
    val focal = SmartCropFocalPoint.estimate(gray, w, h)
    assertEquals(0.5f, focal.x, 0.01f)
    assertEquals(0.5f, focal.y, 0.01f)
  }

  @Test
  fun detectsHighContrastSubjectOnRightSide() {
    val w = 32
    val h = 24
    val pixels = IntArray(w * h) { 0xFF202020.toInt() }
    // Place bright high-contrast checkered subject on the right side (x in 22..29, y in 6..18)
    for (y in 6..18) {
      for (x in 22..29) {
        pixels[y * w + x] = if ((x + y) % 2 == 0) 0xFFFFB700.toInt() else 0xFF1A1A1A.toInt()
      }
    }
    val focal = SmartCropFocalPoint.estimate(pixels, w, h)
    assertTrue(focal.x > 0.65f, "Expected focal.x on right side (> 0.65), got ${focal.x}")
  }

  @Test
  fun detectsWarmPortraitSubjectInUpperLeft() {
    val w = 32
    val h = 24
    val pixels = IntArray(w * h) { 0xFF2C3E50.toInt() } // Cool dark background
    // Place warm skin-tone portrait region in upper-left (x in 4..11, y in 3..11)
    for (y in 3..11) {
      for (x in 4..11) {
        pixels[y * w + x] = 0xFFE0AC89.toInt()
      }
    }
    val focal = SmartCropFocalPoint.estimate(pixels, w, h)
    assertTrue(focal.x < 0.42f, "Expected focal.x on left side (< 0.42), got ${focal.x}")
    assertTrue(focal.y < 0.45f, "Expected focal.y in upper half (< 0.45), got ${focal.y}")
  }
}
