package com.charmera.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.spokenDescription
import com.charmera.app.ui.components.GalleryTab
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.core.model.MediaType
import java.io.File
import kotlinx.coroutines.runBlocking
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

/** The phone turns between portrait and landscape inside a square window that fits both. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w923dp-h923dp")
class GalleryRotationTest {

  @get:Rule
  val compose = createComposeRule()

  @get:Rule
  val folder = TemporaryFolder()

  private var phone by mutableStateOf(PORTRAIT)
  private var viewed by mutableStateOf<PhoneMediaItem?>(null)
  private val restoration = StateRestorationTester(compose)

  private fun items(count: Int, type: MediaType) = List(count) { idx ->
    PhoneMediaItem("$type:$idx", idx.toLong(), "", "$type$idx", type, 420_000, NEWEST - idx * HOUR)
  }

  private fun show(items: List<PhoneMediaItem>) {
    restoration.setContent {
      Box(Modifier.size(phone).testTag(PHONE)) {
        CharmeraAppShell(
          galleryState = PhoneGalleryUiState(isLoadingGallery = false, allMedia = items),
          viewedItem = viewed,
          initialTab = GalleryTab.Photos,
          onItemClick = { viewed = it },
          onCloseViewer = { viewed = null },
        )
      }
    }
  }

  /** What Android does when the phone turns: a new activity with the saved state. */
  private fun turn(size: DpSize) {
    phone = size
    restoration.emulateSavedInstanceStateRestore()
    compose.waitForIdle()
  }

  private fun tile(item: PhoneMediaItem) = compose.onNodeWithContentDescription(item.spokenDescription())

  private fun scrollDown(drags: Int) = compose.onNodeWithTag(PHONE).performTouchInput {
    repeat(drags) {
      down(center + Offset(0f, 150f))
      repeat(10) { moveBy(Offset(0f, -30f)) }
      advanceEventTime(500)
      up()
    }
  }

  private fun isShown(item: PhoneMediaItem) = runCatching { tile(item).assertIsDisplayed() }.isSuccess

  @Test
  fun landscapeFitsSixColumns() {
    phone = LANDSCAPE
    val photos = items(40, MediaType.Photo)
    show(photos)
    val widths = photos.filter(::isShown).map { tile(it).getUnclippedBoundsInRoot().width.value }
    assertEquals(LANDSCAPE.width.value / 6, widths.min(), 3f)
    assertTrue("larger tiles too", widths.max() > widths.min() * 1.9f)
  }

  @Test
  fun turningThePhoneKeepsTheSamePhotosOnScreen() {
    val photos = items(200, MediaType.Photo)
    show(photos)
    scrollDown(8)
    val before = photos.filter(::isShown)
    assertTrue("scrolled away from the start", photos.indexOf(before.first()) > 20)

    turn(LANDSCAPE)
    val inLandscape = photos.filter(::isShown)
    assertTrue("${before.map { it.id }} became ${inLandscape.map { it.id }}", before.any { it in inLandscape })

    turn(PORTRAIT)
    val after = photos.filter(::isShown)
    assertTrue("${before.map { it.id }} became ${after.map { it.id }}", before.first() in after)
  }

  @Test
  fun theHiddenModeKeepsItsPlaceToo() {
    val photos = items(200, MediaType.Photo)
    show(photos + items(20, MediaType.Video))
    scrollDown(8)
    val before = photos.filter(::isShown)

    compose.onNodeWithContentDescription("Videos").performClick()
    compose.waitForIdle()
    turn(LANDSCAPE)
    compose.onNodeWithContentDescription("Photos").performClick()
    compose.waitForIdle()

    assertTrue(before.any(::isShown))
  }

  @Test
  fun closingAfterSwipingInLandscapeBringsTheLastPhotoIntoView() {
    phone = LANDSCAPE
    val photos = items(60, MediaType.Photo)
    show(photos)
    tile(photos[0]).performClick()
    for (swiped in 1..30) {
      compose.onNodeWithTag(PHONE).performTouchInput { swipeLeft() }
      compose.waitForIdle()
    }
    compose.onNodeWithContentDescription("Back to gallery").performClick()
    compose.waitForIdle()

    tile(photos[30]).assertIsDisplayed()
  }

  @Test
  fun aLargerTileGetsASharperPicture() = runBlocking {
    val file = File(folder.root, "PICT0001.jpg")
    val photo = Bitmap.createBitmap(1440, 1080, Bitmap.Config.ARGB_8888)
    file.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    val loader = ThumbnailLoader(RuntimeEnvironment.getApplication())
    val uri = "file://${file.path}"

    val small = loader.loadThumbnail(uri, targetPx = 360)!!
    val sharp = loader.loadThumbnail(uri, targetPx = 720)!!
    assertTrue("${sharp.width} px after ${small.width} px", sharp.width > small.width)
    assertEquals("the sharp one serves small tiles too", sharp, loader.loadThumbnail(uri, targetPx = 360))
  }

  private companion object {
    const val PHONE = "phone"
    val PORTRAIT = DpSize(411.dp, 923.dp)
    val LANDSCAPE = DpSize(923.dp, 411.dp)
    const val NEWEST = 1797970000000L
    const val HOUR = 3_600_000L
  }
}
