package com.charmera.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.ui.gallery.CameraCleanupUiState
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w390dp-h844dp")
class PullToSyncTest {

  @get:Rule
  val compose = createComposeRule()

  private val photos = List(40) {
    PhoneMediaItem("img:$it", it.toLong(), "", "PICT%04d.jpg".format(it), MediaType.Photo, 420_000, 1797970000000L)
  }
  private val connected = PhoneGalleryUiState(isLoadingGallery = false, isCameraMounted = true, allMedia = photos)
  private var sync by mutableStateOf(SyncUiState())
  private var syncs = 0
  private var connects = 0

  private fun show(gallery: PhoneGalleryUiState, settings: Boolean = false) {
    // The running indicator never goes idle, so the clock is moved by hand
    compose.mainClock.autoAdvance = false
    compose.setContent {
      CompositionLocalProvider(LocalInspectionMode provides true) {
        CharmeraAppShell(
          galleryState = gallery,
          syncState = sync,
          initialShowSettings = settings,
          onSyncNow = { syncs++ },
          onConnectCamera = { connects++ },
          onDismissSyncResult = { sync = sync.copy(showResult = false) },
        )
      }
    }
    settle()
  }

  private fun settle() = compose.mainClock.advanceTimeBy(2_000)

  private fun pull() {
    compose.onRoot().performTouchInput { swipeDown(startY = height * 0.3f, endY = height * 0.8f) }
    settle()
  }

  @Test
  fun pullingDownSyncsOnce() {
    show(connected)
    pull()
    assertEquals(1, syncs)
    assertEquals(0, connects)
  }

  @Test
  fun pullingDownWithoutACameraAsksToConnect() {
    show(connected.copy(isCameraMounted = false))
    pull()
    assertEquals(0, syncs)
    assertEquals(1, connects)
  }

  @Test
  fun pullingDownWaitsWhileFilesAreBeingDeleted() {
    show(connected.copy(cleanupState = CameraCleanupUiState.Cleaning(1, 3, "PICT0001.jpg")))
    pull()
    assertEquals(0, syncs)
  }

  @Test
  fun mainScreenShowsNoStatusTextUntilTheSyncIsOver() {
    sync = SyncUiState(isRunning = true, progressText = "3 items left", progressFraction = 0.5f)
    show(connected)
    compose.onNodeWithText("3 items left").assertDoesNotExist()

    sync = SyncUiState(summary = "8 photos added", showResult = true)
    settle()
    compose.onNodeWithText("Sync complete").assertIsDisplayed()
    compose.onNodeWithText("8 photos added").assertIsDisplayed()

    compose.onRoot().performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.4f) }
    settle()
    compose.onNodeWithText("Sync complete").assertDoesNotExist()
  }

  @Test
  fun aFailedSyncStaysUntilItIsTriedAgain() {
    sync = SyncUiState(problem = "2 photos weren't saved.", showResult = true)
    show(connected)

    compose.onRoot().performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.4f) }
    settle()
    compose.onNodeWithText("2 photos weren't saved.").assertIsDisplayed()
    compose.onNodeWithText("Sync now").performClick()
    assertEquals(1, syncs)
  }

  @Test
  fun settingsShowsItemsLeftThenComplete() {
    sync = SyncUiState(isRunning = true, progressText = "3 items left", progressFraction = 0.5f)
    show(connected, settings = true)
    compose.onNodeWithText("Sync Charmera").assertIsDisplayed()
    compose.onNodeWithText("3 items left").assertIsDisplayed()
    compose.onNodeWithContentDescription("Cancel sync").assertIsDisplayed()
    compose.onNodeWithText("Clean up Charmera").assertIsNotEnabled()

    sync = SyncUiState(summary = "3 photos added")
    settle()
    compose.onNodeWithText("Sync complete").assertIsDisplayed()
    compose.onNodeWithText("Sync now").assertDoesNotExist()
  }

  @Test
  fun settingsOffersSyncNowAfterAProblem() {
    sync = SyncUiState(problem = "Sync stopped.")
    show(connected, settings = true)
    compose.onNodeWithText("Sync stopped.").assertIsDisplayed()
    compose.onNodeWithText("Sync now").performClick()
    assertEquals(1, syncs)
  }
}
