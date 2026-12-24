package com.charmera.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.RelativeDateFormatter
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.spokenDescription
import com.charmera.app.data.media.upright
import com.charmera.app.ui.components.GalleryTab
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.core.model.MediaType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp")
class GalleryMotionTest {

  @get:Rule
  val compose = createComposeRule()

  @get:Rule
  val folder = TemporaryFolder()

  private var viewed by mutableStateOf<PhoneMediaItem?>(null)
  private val rotated = mutableListOf<PhoneMediaItem>()
  private val loader = ThumbnailLoader(RuntimeEnvironment.getApplication())

  private fun photos(count: Int) = List(count) { idx ->
    val file = File(folder.root, "PICT$idx.jpg")
    val bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
    Canvas(bitmap).drawCircle(200f, 150f, 120f, Paint().apply { color = -0x1000000 or (idx * 0x3F1B27) })
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    PhoneMediaItem("img:$idx", idx.toLong(), "file://${file.path}", file.name, MediaType.Photo, 420_000, NEWEST - idx * HOUR)
  }

  private fun show(items: List<PhoneMediaItem>, initialTab: GalleryTab = GalleryTab.Photos) {
    runBlocking { items.forEach { loader.loadThumbnail(it.contentUriString) } }
    compose.setContent {
      CharmeraAppShell(
        galleryState = PhoneGalleryUiState(isLoadingGallery = false, allMedia = items),
        thumbnailLoader = loader,
        viewedItem = viewed,
        initialTab = initialTab,
        onItemClick = { viewed = it },
        onCloseViewer = { viewed = null },
        onRotateItem = { rotated += it },
      )
    }
  }

  private fun tile(item: PhoneMediaItem) =
    compose.onAllNodesWithContentDescription(item.spokenDescription()).onFirst()

  @Test
  fun dateShowsOnlyWhileScrolling() {
    val items = photos(60)
    show(items)
    val newestDate = RelativeDateFormatter.formatEpochMs(items.first().capturedEpochMs)
    compose.onNodeWithText(newestDate).assertDoesNotExist()

    compose.mainClock.autoAdvance = false
    compose.onRoot().performTouchInput {
      down(center)
      repeat(5) { moveBy(Offset(0f, -30f)) }
    }
    compose.mainClock.advanceTimeBy(300)
    compose.onNode(hasText(newestDate)).assertIsDisplayed()

    compose.onRoot().performTouchInput { up() }
    compose.mainClock.advanceTimeBy(5_000)
    compose.onNodeWithText(newestDate).assertDoesNotExist()
  }

  @Test
  fun openPhotoClosesWithTheBackButton() {
    val items = photos(6)
    show(items)
    tile(items[1]).performClick()
    assertEquals(items[1], viewed)
    compose.onNodeWithText("Share").assertIsDisplayed()

    compose.onNodeWithContentDescription("Back to gallery").performClick()
    assertNull(viewed)
    compose.onNodeWithText("Share").assertDoesNotExist()
  }

  @Test
  fun aPhotoCanBeTurnedAndThenClosedOrPulledDown() {
    val items = photos(6)
    show(items)
    for (closeByPulling in listOf(false, true)) {
      tile(items[1]).performClick()
      compose.onNodeWithText("Rotate").performClick()
      assertEquals(items[1], rotated.last())
      val file = File(folder.root, items[1].displayName)
      val turned = BitmapFactory.decodeFile(file.path).upright(6)
      file.outputStream().use { turned.compress(Bitmap.CompressFormat.JPEG, 90, it) }
      runBlocking { loader.reloadPhoto(items[1].contentUriString) }
      compose.waitForIdle()

      if (closeByPulling) {
        compose.onRoot().performTouchInput {
          down(center)
          repeat(8) { moveBy(Offset(0f, 40f)) }
          up()
        }
      } else {
        compose.onNodeWithContentDescription("Back to gallery").performClick()
      }
      compose.waitForIdle()
      assertNull(viewed)
      tile(items[1]).assertIsDisplayed()
    }
  }

  @Test
  fun videosOpenAndCloseToo() {
    val (mp4, avi) = photos(2).mapIndexed { idx, item ->
      item.copy(id = "vid:$idx", type = MediaType.Video, durationMs = 9_000L, mimeType = if (idx == 0) "video/mp4" else "video/x-msvideo")
    }
    show(listOf(mp4, avi), GalleryTab.Videos)
    for (video in listOf(mp4, avi)) {
      tile(video).performClick()
      compose.onNodeWithText("Share").assertIsDisplayed()
      compose.onNodeWithText("Rotate").assertDoesNotExist()
      compose.onNodeWithContentDescription("Back to gallery").performClick()
      compose.onNodeWithText("Share").assertDoesNotExist()
      tile(video).assertIsDisplayed()
    }
  }

  @Test
  fun pullingAPhotoDownClosesIt() {
    show(photos(6).also { viewed = it[0] })

    compose.onRoot().performTouchInput {
      down(center)
      repeat(8) { moveBy(Offset(0f, 40f)) }
      up()
    }
    compose.waitForIdle()
    assertNull(viewed)
    compose.onNodeWithText("Share").assertDoesNotExist()
  }

  @Test
  fun aShortPullLeavesThePhotoOpen() {
    show(photos(6).also { viewed = it[0] })

    compose.onRoot().performTouchInput {
      down(center)
      repeat(4) { moveBy(Offset(0f, 12f), delayMillis = 100) }
      advanceEventTime(300)
      up()
    }
    compose.waitForIdle()
    assertNotNull(viewed)
    compose.onNodeWithText("Share").assertIsDisplayed()
  }

  @Test
  fun closingAfterSwipingBringsTheLastPhotoIntoView() {
    val items = photos(60)
    show(items)
    tile(items[0]).performClick()
    repeat(30) {
      compose.onRoot().performTouchInput { swipeLeft() }
      compose.waitForIdle()
    }
    compose.onNodeWithContentDescription("Back to gallery").performClick()
    compose.waitForIdle()

    tile(items[30]).assertIsDisplayed()
  }

  @Test
  fun photosStayWhereTheyWereAfterVisitingVideos() {
    val items = photos(60)
    show(items)
    compose.onRoot().performTouchInput { swipeUp() }
    compose.waitForIdle()
    // The top bar slides back in, so only the first rows are sure to stay on screen
    val shown = items.first { item ->
      runCatching { tile(item).assertIsDisplayed() }.isSuccess
    }

    compose.onNodeWithContentDescription("Videos").performClick()
    compose.onNodeWithText("No videos yet").assertIsDisplayed()
    compose.onNodeWithContentDescription("Photos").performClick()

    tile(shown).assertIsDisplayed()
  }

  private companion object {
    const val NEWEST = 1797970000000L
    const val HOUR = 3_600_000L
  }
}
