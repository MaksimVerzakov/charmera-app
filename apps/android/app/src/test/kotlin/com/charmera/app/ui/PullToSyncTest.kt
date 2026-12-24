package com.charmera.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
  private var onSync = {}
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
          onSyncNow = {
            syncs++
            onSync()
          },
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

  private fun swipeUp() {
    compose.onRoot().performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.4f) }
    settle()
  }

  private val isProgress = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

  private fun progress() = compose.onNode(isProgress)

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
    compose.onNodeWithText("Charmera not connected").assertIsDisplayed()
    progress().assertDoesNotExist()

    swipeUp()
    compose.onNodeWithText("Charmera not connected").assertDoesNotExist()
  }

  @Test
  fun anUnreadableCardReplacesTheLastResult() {
    sync = SyncUiState(summary = "No new photos or videos", showResult = true)
    show(connected.copy(isCameraMounted = false, cameraProblem = "Charmera's card can't be read."))
    compose.onNodeWithText("Sync incomplete").assertIsDisplayed()
    compose.onNodeWithText("Charmera's card can't be read.").assertIsDisplayed()
    compose.onNodeWithText("No new photos or videos").assertDoesNotExist()

    compose.onNodeWithText("Sync now").performClick()
    settle()
    assertEquals(1, connects)
  }

  @Test
  fun theLastResultStaysAwayAfterAnUnreadableCard() {
    sync = SyncUiState(summary = "8 photos added", showResult = true)
    show(connected.copy(isCameraMounted = false, cameraProblem = "Charmera's card can't be read."))
    assertFalse(sync.showResult)
  }

  @Test
  fun aProblemWithSavingIsStillShownAfterAnUnreadableCard() {
    sync = SyncUiState(problem = "2 photos weren't saved.", showResult = true)
    show(connected.copy(isCameraMounted = false, cameraProblem = "Charmera's card can't be read."))
    assertTrue(sync.showResult)
  }

  @Test
  fun settingsSaysThatTheCardCannotBeRead() {
    show(connected.copy(isCameraMounted = false, cameraProblem = "Charmera's card can't be read."), settings = true)
    compose.onNode(hasText("Charmera's card can't be read.") and hasText("Connect Charmera")).assertExists()
  }

  @Test
  fun connectButtonReportsAMissingCameraInTheSamePlace() {
    show(connected.copy(isCameraMounted = false))
    compose.onNodeWithContentDescription("Videos").performClick()
    settle()
    compose.onNodeWithText("Connect").performClick()
    settle()
    compose.onNodeWithText("Charmera not connected").assertIsDisplayed()
  }

  @Test
  fun photosStayInPlaceWhenTheResultReplacesTheIndicator() {
    sync = SyncUiState(isRunning = true)
    show(connected)
    val top = firstPhotoTop()

    sync = SyncUiState(summary = "8 photos added", showResult = true)
    repeat(120) {
      compose.mainClock.advanceTimeByFrame()
      assertEquals("frame $it", top, firstPhotoTop(), 0.5f)
    }
    compose.onNodeWithText("Sync complete").assertIsDisplayed()
  }

  @Test
  fun photosDoNotJumpBackWhenASyncStarts() {
    onSync = { sync = SyncUiState(isRunning = true) }
    assertAreaSettlesInOneMove(connected)
    progress().assertIsDisplayed()
  }

  @Test
  fun photosDoNotJumpBackWhenTheCameraIsMissing() {
    assertAreaSettlesInOneMove(connected.copy(isCameraMounted = false))
    compose.onNodeWithText("Charmera not connected").assertIsDisplayed()
  }

  @Test
  fun aShortPullClosesInOneMove() {
    show(connected)
    val closed = firstPhotoTop()
    dragDown(steps = 3)
    val tops = topsAfterRelease()
    assertTrue(tops.first() > closed)
    assertEquals(tops.sortedDescending(), tops)
    assertEquals(closed, tops.last(), 0.5f)
    assertEquals(0, syncs)
  }

  @Test
  fun aTallProblemGivesWayToTheIndicatorSmoothly() {
    sync = SyncUiState(problem = "2 photos and 1 video weren't saved. ".repeat(3).trim(), showResult = true)
    show(connected)
    val tall = firstPhotoTop()

    sync = SyncUiState(isRunning = true)
    val tops = listOf(tall) + List(90) {
      compose.mainClock.advanceTimeByFrame()
      firstPhotoTop()
    }
    val biggestStep = tops.zipWithNext { a, b -> a - b }.max()
    assertTrue("area shrank", tops.last() < tall)
    assertTrue("moved $biggestStep in one frame", biggestStep < (tall - tops.last()) / 2)
  }

  private fun assertAreaSettlesInOneMove(gallery: PhoneGalleryUiState) {
    show(gallery)
    val closed = firstPhotoTop()
    dragDown(steps = 12)
    val tops = topsAfterRelease()
    assertTrue("area opened", tops.first() > closed)
    assertEquals("photos never move back up", tops.sorted(), tops)
  }

  private fun dragDown(steps: Int) {
    compose.onRoot().performTouchInput { down(Offset(centerX, height * 0.3f)) }
    repeat(steps) {
      compose.onRoot().performTouchInput { moveBy(Offset(0f, 40f)) }
      compose.mainClock.advanceTimeByFrame()
    }
  }

  private fun topsAfterRelease(): List<Float> {
    val before = firstPhotoTop()
    compose.onRoot().performTouchInput { up() }
    return listOf(before) + List(90) {
      compose.mainClock.advanceTimeByFrame()
      firstPhotoTop()
    }
  }

  private fun firstPhotoTop() =
    compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasContentDescription("Photo", substring = true))
      .fetchSemanticsNodes()
      // Photos that the grid keeps around off screen have no position
      .map { it.boundsInRoot.top }
      .filter { it > 0f }
      .min()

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

    swipeUp()
    compose.onNodeWithText("Sync complete").assertDoesNotExist()
  }

  @Test
  fun aNewResultReplacesTheOldOne() {
    sync = SyncUiState(summary = "8 photos added", showResult = true)
    show(connected)
    compose.onNodeWithText("Sync complete").assertIsDisplayed()

    sync = SyncUiState(problem = "2 photos weren't saved.", showResult = true)
    // Nothing is moving, so the change has to be picked up before the clock runs
    compose.waitForIdle()
    settle()
    compose.onNodeWithText("Sync incomplete").assertIsDisplayed()
    compose.onNodeWithText("Sync complete").assertDoesNotExist()
  }

  @Test
  fun swipingUpHidesTheResultEvenWhenAllPhotosFitOnTheScreen() {
    sync = SyncUiState(problem = "2 photos weren't saved.", showResult = true)
    show(connected.copy(allMedia = photos.take(1)))
    compose.onNodeWithText("Sync incomplete").assertIsDisplayed()

    swipeUp()
    compose.onNodeWithText("Sync incomplete").assertDoesNotExist()
  }

  @Test
  fun progressAndResultNeverShowTogether() {
    sync = SyncUiState(isRunning = true)
    show(connected)
    progress().assertIsDisplayed()

    fun assertOneAtATime(change: SyncUiState) {
      sync = change
      repeat(120) {
        compose.mainClock.advanceTimeByFrame()
        val shown = listOf("Sync complete", "Sync incomplete").sumOf { compose.onAllNodesWithText(it).fetchSemanticsNodes().size }
        val running = compose.onAllNodes(isProgress).fetchSemanticsNodes().size
        assertTrue("frame $it shows $running progress and $shown result", running + shown <= 1)
      }
    }
    assertOneAtATime(SyncUiState(problem = "2 photos weren't saved.", showResult = true))
    compose.onNodeWithText("Sync incomplete").assertIsDisplayed()
    assertOneAtATime(SyncUiState(isRunning = true))
    progress().assertIsDisplayed()
    assertOneAtATime(SyncUiState(summary = "2 photos added", showResult = true))
    compose.onNodeWithText("Sync complete").assertIsDisplayed()
  }

  @Test
  fun swipingUpHidesProgressAndPullingDownShowsItAgain() {
    sync = SyncUiState(isRunning = true)
    show(connected.copy(allMedia = photos.take(1)))
    swipeUp()
    progress().assertDoesNotExist()

    pull()
    progress().assertIsDisplayed()
    assertEquals(0, syncs)
  }

  @Test
  fun aFailedSyncCanBeTriedAgain() {
    sync = SyncUiState(problem = "2 photos weren't saved.", showResult = true)
    show(connected)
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
