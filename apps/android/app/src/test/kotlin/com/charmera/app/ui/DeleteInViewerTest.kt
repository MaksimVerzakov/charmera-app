package com.charmera.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.core.model.MediaType
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w390dp-h844dp")
class DeleteInViewerTest {

  @get:Rule
  val compose = createComposeRule()

  /** Taken at 12:20, 12:19, 12:18 and so on, newest first as in the gallery. */
  private val photos = List(5) {
    val takenAt = LocalDateTime.of(2026, 12, 21, 12, 20 - it).atZone(ZoneId.systemDefault()).toInstant()
    PhoneMediaItem("img:$it", it.toLong(), "", "PICT%04d.jpg".format(it), MediaType.Photo, 1, takenAt.toEpochMilli())
  }
  private var gallery by mutableStateOf(PhoneGalleryUiState(isLoadingGallery = false, allMedia = photos))
  private var viewed by mutableStateOf<PhoneMediaItem?>(photos[2])

  private fun show() = compose.setContent {
    CompositionLocalProvider(LocalInspectionMode provides true) {
      CharmeraAppShell(galleryState = gallery, viewedItem = viewed)
    }
  }

  @Test
  fun theNextPhotoFollowsWhenTheGalleryUpdatesFirst() {
    show()
    compose.onNodeWithText("12:18").assertIsDisplayed()

    gallery = gallery.copy(allMedia = photos - photos[2])
    compose.waitForIdle()
    viewed = photos[3]

    compose.onNodeWithText("12:17").assertIsDisplayed()
  }

  @Test
  fun theNextPhotoFollowsWhenTheViewerUpdatesFirst() {
    show()

    viewed = photos[3]
    compose.waitForIdle()
    gallery = gallery.copy(allMedia = photos - photos[2])

    compose.onNodeWithText("12:17").assertIsDisplayed()
  }
}
