package com.charmera.app.ui.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.spokenDescription
import com.charmera.app.simulated.SyntheticShots
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.model.MediaType
import java.io.File
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** In landscape the controls lie on top of the picture, and in portrait video controls sit below it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w923dp-h923dp")
class LandscapeViewerTest {

  @get:Rule
  val compose = createComposeRule()

  @get:Rule
  val folder = TemporaryFolder()

  private val stage get() = transition.stage!!.area
  private val transition = ViewerTransition(startsOpen = true)

  private fun item(type: MediaType): PhoneMediaItem {
    val takenAt = LocalDateTime.of(2026, 12, 21, 12, 20)
    val isPhoto = type == MediaType.Photo
    val file = File(folder.root, if (isPhoto) "PICT0001.jpg" else "MOVI0001.avi")
    file.writeBytes(if (isPhoto) SyntheticShots.photo(1, takenAt) else SyntheticShots.video(1))
    return PhoneMediaItem(
      "$type", 1L, "file://${file.path}", file.name, type, file.length(), 1797970000000L,
      durationMs = if (isPhoto) null else 3_000L,
      mimeType = if (isPhoto) "image/jpeg" else "video/x-msvideo",
    )
  }

  private fun show(item: PhoneMediaItem, phone: DpSize) {
    val loader = ThumbnailLoader(RuntimeEnvironment.getApplication())
    compose.setContent {
      CharmeraTheme {
        Box(Modifier.size(phone).testTag(PHONE)) {
          MediaViewerOverlay(listOf(item), 0, loader, {}, {}, {}, {}, transition = transition)
        }
      }
    }
    compose.waitForIdle()
  }

  private fun isShown(description: String) =
    runCatching { compose.onNodeWithContentDescription(description).assertIsDisplayed() }.isSuccess

  /** Away from the middle, where a paused video has a play button. */
  private fun tapPicture() {
    compose.onNodeWithTag(PHONE).performTouchInput {
      down(center + Offset(-150f, 0f))
      up()
    }
    // Longer than a double tap
    compose.mainClock.advanceTimeBy(1_000)
    compose.waitForIdle()
  }

  private fun assertPictureFillsTheScreen() =
    assertEquals(LANDSCAPE.height.value, stage.height / compose.density.density, 1f)

  @Test
  fun aPhotoFillsTheLandscapeScreenUnderTheControls() {
    val photo = item(MediaType.Photo)
    show(photo, LANDSCAPE)
    compose.waitUntil(5_000) { isShown(photo.spokenDescription()) }

    assertPictureFillsTheScreen()
    assertEquals(
      LANDSCAPE.height.value,
      compose.onNodeWithContentDescription(photo.spokenDescription()).getUnclippedBoundsInRoot().height.value,
      1f,
    )
    compose.onNodeWithText("Share").assertIsDisplayed()

    tapPicture()
    assertTrue("a tap hides the controls", !isShown("Back to gallery"))
    assertPictureFillsTheScreen()
  }

  @Test
  fun aTapHidesAndShowsVideoControlsInLandscape() {
    show(item(MediaType.Video), LANDSCAPE)
    assertPictureFillsTheScreen()
    assertTrue(isShown("Mute"))

    tapPicture()
    assertTrue(!isShown("Mute") && !isShown("Back to gallery"))
    assertPictureFillsTheScreen()

    tapPicture()
    assertTrue(isShown("Mute") && isShown("Back to gallery"))
  }

  @Test
  fun portraitVideoControlsStayBelowThePicture() {
    show(item(MediaType.Video), PORTRAIT)
    val controls = compose.onNodeWithContentDescription("Mute").getUnclippedBoundsInRoot()
    assertTrue(stage.bottom / compose.density.density <= controls.top.value)

    tapPicture()
    assertTrue("a tap doesn't hide them", isShown("Mute") && isShown("Back to gallery"))
  }

  private companion object {
    const val PHONE = "phone"
    val PORTRAIT = DpSize(411.dp, 923.dp)
    val LANDSCAPE = DpSize(923.dp, 411.dp)
  }
}
