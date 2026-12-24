package com.charmera.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.sync.CameraCleanupPlan
import com.charmera.app.ui.gallery.CleanUpDialog
import com.charmera.app.ui.gallery.DeleteMediaDialog
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w390dp-h844dp")
class DeleteDialogsTest {

  @get:Rule
  val compose = createComposeRule()

  private fun shot(number: Int, type: MediaType = MediaType.Photo) =
    CameraMediaItem("$number", "SHOT$number", "DCIM/SHOT$number", "", type, sizeBytes = 1024, lastModifiedEpochMs = 0)

  private fun showCleanUp(plan: CameraCleanupPlan, onConfirm: (Boolean) -> Unit = {}) = compose.setContent {
    CharmeraTheme { CleanUpDialog(plan = plan, onConfirm = onConfirm, onDismiss = {}) }
  }

  @Test
  fun cleanUpNamesASinglePhoto() {
    showCleanUp(CameraCleanupPlan(syncedItems = listOf(shot(1))))
    compose.onNodeWithText("Deletes 1 photo (", substring = true).assertIsDisplayed()
    compose.onNodeWithText("that is also on your phone.", substring = true).assertIsDisplayed()
  }

  @Test
  fun cleanUpCountsPhotosAndVideos() {
    showCleanUp(CameraCleanupPlan(syncedItems = listOf(shot(1), shot(2), shot(3, MediaType.Video))))
    compose.onNodeWithText("Deletes 2 photos and 1 video (", substring = true).assertIsDisplayed()
  }

  @Test
  fun screenReadersCanTellWhetherCleanUpDeletesEverything() {
    var deletedAll: Boolean? = null
    showCleanUp(CameraCleanupPlan(syncedItems = listOf(shot(1)), unsyncedItems = listOf(shot(2)))) { deletedAll = it }

    compose.onNodeWithText("Delete all photos and videos").assertIsOff().performClick().assertIsOn()
    compose.onNodeWithText("including 1 that isn't on your phone.", substring = true).assertIsDisplayed()
    compose.onNodeWithText("Delete (2)").performClick()
    assertEquals(true, deletedAll)
  }

  @Test
  fun screenReadersCanTellWhetherTheCameraCopyIsDeletedToo() {
    val photo = PhoneMediaItem("img:1", 1, "", "PICT0001.jpg", MediaType.Photo, 1, 0)
    var alsoFromCamera: Boolean? = null
    compose.setContent {
      CharmeraTheme {
        DeleteMediaDialog(
          items = listOf(photo),
          initialAlsoDeleteFromCharmera = true,
          onConfirm = { alsoFromCamera = it },
          onDismiss = {},
        )
      }
    }

    compose.onNodeWithText("Also delete from Charmera").assertIsOn().performClick().assertIsOff()
    compose.onNodeWithText("Delete").performClick()
    assertEquals(false, alsoFromCamera)
  }
}
