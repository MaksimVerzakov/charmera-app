package com.charmera.app.ui.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.charmera.core.gallery.FocalPoint
import com.charmera.core.gallery.SmartCropFocalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerTransitionTest {
  private val photo = Size(1440f, 1080f)

  @Test
  fun photoFitsInsideTheScreenWithItsOwnProportions() {
    val fitted = fitInside(Rect(0f, 100f, 720f, 1300f), photo)

    assertEquals(Rect(0f, 430f, 720f, 970f), fitted)
  }

  @Test
  fun tileCropStartsAroundTheFocalPoint() {
    val tile = Rect(10f, 20f, 118f, 128f)

    assertEquals(Rect(-8f, 20f, 136f, 128f), coverFrame(tile, photo, SmartCropFocalPoint.Center))
    assertEquals(10f, coverFrame(tile, photo, FocalPoint(-1f, 0f)).left, 0.01f)
    assertEquals(118f, coverFrame(tile, photo, FocalPoint(1f, 0f)).right, 0.01f)
  }

  @Test
  fun nothingIsCroppedOnceThePhotoIsFullScreen() {
    val fitted = fitInside(Rect(0f, 100f, 720f, 1300f), photo)

    assertEquals(fitted, coverFrame(fitted, photo, FocalPoint(0.7f, -0.4f)))
  }

  @Test
  fun aTurnStartsAtTheSizeThePhotoHadBefore() {
    val area = Rect(0f, 100f, 720f, 1300f)
    val turned = Size(photo.height, photo.width)

    val scale = turnScale(area, turned, turnsLeft = -1f)

    assertEquals(fitInside(area, photo).width, fitInside(area, turned).height * scale, 0.01f)
    assertEquals(1f, turnScale(area, turned, turnsLeft = 0f), 0f)
    assertEquals(1f, turnScale(area, turned, turnsLeft = -2f), 0.001f)
  }

  @Test
  fun closingStartsFromTheZoomedAndDraggedPicture() {
    val transition = ViewerTransition(startsOpen = true)
    assertNull(transition.openBounds(photo))

    transition.stage = ViewerStage().apply {
      area = Rect(0f, 0f, 720f, 1080f)
      zoom = 2f
      pan = Offset(30f, 0f)
    }
    transition.dragTo(Offset(0f, 100f), fraction = 0f)

    assertEquals(Rect(-330f, 100f, 1110f, 1180f), transition.openBounds(photo))
  }
}
