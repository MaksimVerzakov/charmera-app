package com.charmera.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.RelativeDateFormatter
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.spokenDescription
import com.charmera.app.ui.CharmeraAppShell
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.core.gallery.BentoGridPlanner
import com.charmera.core.model.MediaType
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
class CharmeraFastScrollerTest {

  @get:Rule
  val compose = createComposeRule()

  @get:Rule
  val folder = TemporaryFolder()

  private var clickedItem by mutableStateOf<PhoneMediaItem?>(null)
  private val loader = ThumbnailLoader(RuntimeEnvironment.getApplication())

  private fun photos(count: Int, stepMs: Long = DAY_MS): List<PhoneMediaItem> {
    val template = File(folder.root, "template.jpg")
    if (!template.exists()) {
      val bitmap = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888)
      Canvas(bitmap).drawCircle(60f, 45f, 32f, Paint().apply { color = -0x1000000 or 0xFFB700 })
      template.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    }
    return List(count) { idx ->
      PhoneMediaItem(
        id = "img:$idx",
        mediaStoreId = idx.toLong(),
        contentUriString = "file://${template.path}",
        displayName = "PICT$idx.jpg",
        type = MediaType.Photo,
        sizeBytes = 120_000L,
        capturedEpochMs = NEWEST_EPOCH_MS - idx * stepMs,
      )
    }
  }

  private fun show(items: List<PhoneMediaItem>) {
    compose.setContent {
      CharmeraAppShell(
        galleryState = PhoneGalleryUiState(isLoadingGallery = false, allMedia = items),
        thumbnailLoader = loader,
        viewedItem = null,
        initialTab = GalleryTab.Photos,
        onItemClick = { clickedItem = it },
      )
    }
  }

  @Test
  fun emptyMappingIsSafe() {
    val mapping = FastScrollMapping(emptyList())
    assertEquals(0, mapping.totalRows)
    assertEquals(0f, mapping.scrollableRows(viewportHeightPx = 1800, rowPx = 300), 0.001f)
    assertEquals(
      0f,
      mapping.fractionForPosition(
        firstVisibleBlockIndex = 0,
        firstVisibleBlockScrollOffsetPx = 0,
        viewportHeightPx = 1800,
        rowPx = 300,
        canScrollForward = false,
        canScrollBackward = false,
      ),
      0.001f,
    )
    assertNull(mapping.targetForFraction(0.5f, viewportHeightPx = 1800, rowPx = 300))
  }

  @Test
  fun mappingSweepsMonotonicallyAcrossFiveThousandItemsInNarrowAndWideGrids() {
    for (columns in listOf(3, 6)) {
      val blocks = BentoGridPlanner.partition(itemCount = 5_000, seed = 0, columns = columns)
      val mapping = FastScrollMapping(blocks)
      val rowPx = if (columns == 3) 360 else 220
      val viewportPx = 1800

      var prevBlock = -1
      var prevItem = -1
      for (step in 0..100) {
        val fraction = step / 100f
        val target = mapping.targetForFraction(fraction, viewportPx, rowPx)
        assertNotNull("Expected non-null target at fraction $fraction (cols=$columns)", target)
        target!!
        assertTrue(
          "Block index should be monotonic at fraction $fraction: $prevBlock -> ${target.blockIndex}",
          target.blockIndex >= prevBlock,
        )
        assertTrue(
          "Item index should be monotonic at fraction $fraction: $prevItem -> ${target.itemIndex}",
          target.itemIndex >= prevItem,
        )
        prevBlock = target.blockIndex
        prevItem = target.itemIndex

        // Round-trip interior positions back to fraction within 1 row tolerance
        if (step in 5..95) {
          val roundTrip = mapping.fractionForPosition(
            firstVisibleBlockIndex = target.blockIndex,
            firstVisibleBlockScrollOffsetPx = target.offsetPx,
            viewportHeightPx = viewportPx,
            rowPx = rowPx,
            canScrollForward = true,
            canScrollBackward = true,
          )
          assertTrue(
            "Round-trip fraction drifted at $fraction: got $roundTrip",
            abs(roundTrip - fraction) < 0.01f,
          )
        }
      }

      assertEquals(0, mapping.targetForFraction(0f, viewportPx, rowPx)!!.itemIndex)
      assertEquals(4_999, mapping.targetForFraction(1f, viewportPx, rowPx)!!.itemIndex)
    }
  }

  @Test
  fun fastScrollThumbHiddenOnOpenAndShownOnlyWhileScrolling() {
    show(photos(60, stepMs = HOUR_MS))
    compose.onNodeWithContentDescription("Fast scroll gallery").assertDoesNotExist()

    compose.mainClock.autoAdvance = false
    compose.onRoot().performTouchInput {
      down(center)
      repeat(5) { moveBy(Offset(0f, -30f)) }
    }
    compose.mainClock.advanceTimeBy(300)
    compose.onNodeWithContentDescription("Fast scroll gallery").assertIsDisplayed()

    compose.onRoot().performTouchInput { up() }
    compose.mainClock.advanceTimeBy(5_000)
    compose.onNodeWithContentDescription("Fast scroll gallery").assertDoesNotExist()
  }

  @Test
  fun fastScrollThumbStaysHiddenForShortSingleScreenGallery() {
    show(photos(6, stepMs = HOUR_MS))
    compose.onRoot().performTouchInput {
      down(center)
      repeat(5) { moveBy(Offset(0f, -30f)) }
      up()
    }
    compose.waitForIdle()
    compose.onNodeWithContentDescription("Fast scroll gallery").assertDoesNotExist()
  }

  @Test
  fun draggingFastScrollThumbJumpsFarDownGalleryAndShowsSingleAttachedDateBubble() {
    val items = photos(180, stepMs = DAY_MS)
    show(items)
    val newestDate = RelativeDateFormatter.formatEpochMs(items.first().capturedEpochMs)
    val oldestDate = RelativeDateFormatter.formatEpochMs(items.last().capturedEpochMs)

    compose.mainClock.autoAdvance = false
    // Slow scroll (no fling) to reveal the fast-scroll thumb cleanly
    compose.onRoot().performTouchInput {
      down(center)
      repeat(4) { moveBy(Offset(0f, -25f), delayMillis = 80) }
      advanceEventTime(200)
      up()
    }
    compose.mainClock.advanceTimeBy(200)
    val thumb = compose.onNodeWithContentDescription("Fast scroll gallery")
    thumb.assertIsDisplayed()

    // Grab the thumb and drag smoothly to the bottom of the gallery
    thumb.performTouchInput {
      down(center)
      repeat(15) { moveBy(Offset(0f, 55f)) }
    }
    compose.mainClock.advanceTimeBy(1_000)

    // Attached date bubble shows oldest date and top-center date pill is suppressed (no duplicates)
    compose.onAllNodes(hasText(oldestDate)).assertCountEquals(1)
    compose.onNode(hasText(oldestDate)).assertIsDisplayed()
    compose.onNode(hasText(newestDate)).assertDoesNotExist()

    // Oldest photo tile is now on screen
    compose.onAllNodesWithContentDescription(items.last().spokenDescription()).onFirst().assertIsDisplayed()

    // Release thumb: date bubble disappears and thumb hides after linger timeout
    compose.onRoot().performTouchInput { up() }
    compose.mainClock.autoAdvance = true
    compose.mainClock.advanceTimeBy(4_000)
    compose.waitForIdle()
    compose.onNode(hasText(oldestDate)).assertDoesNotExist()
    compose.onNodeWithContentDescription("Fast scroll gallery").assertDoesNotExist()
  }

  @Test
  fun tilesBelowVisibleThumbRemainClickable() {
    val items = photos(60, stepMs = HOUR_MS)
    show(items)

    compose.mainClock.autoAdvance = false
    // Slow scroll (no fling) so the list is settled while the thumb lingers for 1.5s
    compose.onRoot().performTouchInput {
      down(center)
      repeat(4) { moveBy(Offset(0f, -25f), delayMillis = 80) }
      advanceEventTime(200)
      up()
    }
    compose.mainClock.advanceTimeBy(200)
    compose.onNodeWithContentDescription("Fast scroll gallery").assertIsDisplayed()

    // Click a photo tile in the grid while the thumb is visible on the right edge
    val target = items[5]
    compose.onAllNodesWithContentDescription(target.spokenDescription()).onFirst().performClick()
    compose.mainClock.advanceTimeBy(400)
    assertEquals(target, clickedItem)
  }

  private companion object {
    const val NEWEST_EPOCH_MS = 1_797_970_000_000L
    const val HOUR_MS = 3_600_000L
    const val DAY_MS = 86_400_000L
  }
}
