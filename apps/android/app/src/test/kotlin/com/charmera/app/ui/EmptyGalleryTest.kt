package com.charmera.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSeries
import com.charmera.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w390dp-h844dp")
class EmptyGalleryTest {

  @get:Rule
  val compose = createComposeRule()

  private val photo = PhoneMediaItem("img:1", 1L, "", "PICT0001.jpg", MediaType.Photo, 420_000, 1797970000000L)
  private var pickedEdition: BlindBoxEdition? = null

  private fun show(gallery: PhoneGalleryUiState, sync: SyncUiState = SyncUiState()) {
    compose.setContent {
      // Preview mode shows a still picture in place of the OpenGL camera
      CompositionLocalProvider(LocalInspectionMode provides true) {
        CharmeraAppShell(galleryState = gallery, syncState = sync, onSelectEdition = { pickedEdition = it })
      }
    }
  }

  @Test
  fun emptyGalleryOffersCameraPickerAndConnectWithoutModeSwitch() {
    show(PhoneGalleryUiState(isLoadingGallery = false))

    compose.onNodeWithText("Select your Charmera").assertIsDisplayed()
    compose.onNodeWithText("Connect Charmera").assertIsDisplayed()
    compose.onNodeWithContentDescription("Videos").assertDoesNotExist()

    val other = BlindBoxEdition.entries[1]
    compose.onNodeWithContentDescription(other.displayName).performClick()
    assertEquals(other, pickedEdition)
  }

  @Test
  fun seriesSwitchPicksThatSeriesAndReturnsToTheEarlierCamera() {
    show(PhoneGalleryUiState(isLoadingGallery = false))
    val earlier = CharmeraSeries.FLING_1987.editions[1]
    compose.onNodeWithContentDescription(earlier.displayName).performClick()

    compose.onNodeWithText("Millennium").performClick()
    assertEquals(CharmeraSeries.MILLENNIUM.editions.first(), pickedEdition)
    compose.onNodeWithContentDescription(CharmeraSeries.MILLENNIUM.editions[1].displayName).assertIsDisplayed()
    compose.onNodeWithContentDescription(earlier.displayName).assertDoesNotExist()

    compose.onNodeWithText("1987").performClick()
    assertEquals(earlier, pickedEdition)
  }

  @Test
  fun emptyGalleryShowsSyncProgressOnce() {
    show(
      PhoneGalleryUiState(isLoadingGallery = false, isCameraMounted = true),
      SyncUiState(isRunning = true, progressText = "8 items left", progressFraction = 0.1f),
    )

    compose.onNodeWithText("8 items left").assertIsDisplayed()
    compose.onNodeWithContentDescription("Cancel sync").assertIsDisplayed()
  }

  @Test
  fun settingsOfferPhotoAccessOnlyWhileItIsMissing() {
    var hasAccess by mutableStateOf(false)
    var asked = 0
    compose.setContent {
      CompositionLocalProvider(LocalInspectionMode provides true) {
        CharmeraAppShell(initialShowSettings = true, hasPhotoAccess = hasAccess, onAllowPhotoAccess = { asked++ })
      }
    }

    compose.onNodeWithText("Allow").performScrollTo().performClick()
    assertEquals(1, asked)

    hasAccess = true
    compose.onNodeWithText("Photo access").assertDoesNotExist()
  }

  @Test
  fun photoAccessWaitsUntilTheBlindBoxIsGone() {
    var shown = 0
    compose.setContent {
      CompositionLocalProvider(LocalInspectionMode provides true) {
        CharmeraAppShell(startWithBlindBox = true, onGalleryShown = { shown++ })
      }
    }
    compose.waitForIdle()
    assertEquals(0, shown)

    compose.onNodeWithText("Skip").performClick()
    compose.waitForIdle()
    assertEquals(1, shown)
  }

  @Test
  fun modeSwitchStaysWhenOnlyVideosAreMissing() {
    show(PhoneGalleryUiState(isLoadingGallery = false, allMedia = listOf(photo)))

    compose.onNodeWithContentDescription("Videos").performClick()
    compose.onNodeWithText("No videos yet").assertIsDisplayed()
    compose.onNodeWithText("Select your Charmera").assertDoesNotExist()
  }

  @Test
  fun connectedCameraOffersSyncWithoutRepeatingIt() {
    show(PhoneGalleryUiState(isLoadingGallery = false, isCameraMounted = true))

    compose.onNodeWithText("Charmera connected").assertIsDisplayed()
    compose.onNodeWithText("Sync now").assertIsDisplayed()
    compose.onNodeWithText("Ready to sync").assertDoesNotExist()
  }
}
