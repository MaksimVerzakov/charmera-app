package com.charmera.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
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
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
  private val recordedHaptics = mutableListOf<HapticFeedbackType>()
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
    recordedHaptics.clear()
    val recordingHapticFeedback = object : HapticFeedback {
      override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        recordedHaptics += hapticFeedbackType
      }
    }
    compose.setContent {
      CompositionLocalProvider(LocalHapticFeedback provides recordingHapticFeedback) {
        CharmeraAppShell(
          galleryState = PhoneGalleryUiState(isLoadingGallery = false, allMedia = items),
          thumbnailLoader = loader,
          viewedItem = null,
          initialTab = GalleryTab.Photos,
          onItemClick = { clickedItem = it },
        )
      }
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
  fun timelineBuildsYearAndMonthChaptersAndNonOverlappingRailMarkers() {
    // 30 months (Dec 2026 down to Jul 2024), 40 photos per month = 1,200 items
    val months = List(30) { offset -> YearMonth.of(2026, 12).minusMonths(offset.toLong()) }
    val epochs = months.flatMap { ym ->
      List(40) { dayIdx ->
        ym.atDay((28 - (dayIdx % 28)).coerceAtLeast(1))
          .atStartOfDay(ZoneOffset.UTC)
          .toInstant()
          .toEpochMilli()
      }
    }

    val timeline = FastScrollTimeline.build(
      itemCount = epochs.size,
      epochMsForItemIndex = { epochs[it] },
      zoneId = ZoneOffset.UTC,
    )
    assertEquals(30, timeline.chapters.size)
    assertEquals(3, timeline.distinctYearCount)
    assertTrue(timeline.hasMultipleMonths)

    val yearStarts = timeline.chapters.filter { it.isYearStart }.map { it.yearMonth }
    assertEquals(
      listOf(YearMonth.of(2026, 12), YearMonth.of(2025, 12), YearMonth.of(2024, 12)),
      yearStarts,
    )
    assertEquals(YearMonth.of(2026, 12), timeline.yearMonthForItemIndex(0))
    assertEquals(YearMonth.of(2026, 11), timeline.yearMonthForItemIndex(40))
    assertEquals(YearMonth.of(2025, 12), timeline.yearMonthForItemIndex(12 * 40))
    assertEquals(YearMonth.of(2024, 7), timeline.yearMonthForItemIndex(epochs.lastIndex))

    val blocks = BentoGridPlanner.partition(itemCount = epochs.size, seed = 0, columns = 3)
    val mapping = FastScrollMapping(blocks)
    val trackSpanPx = 1500
    val minChipGapPx = 96f
    val chips = timeline.anchorChips(
      mapping = mapping,
      viewportHeightPx = 1800,
      rowPx = 360,
      trackSpanPx = trackSpanPx,
      minChipGapPx = minChipGapPx,
      locale = Locale.US,
    )

    assertEquals(listOf("2026", "2025", "2024"), chips.map { it.label })
    assertTrue("Multi-year library should emit year chips only", chips.all { it.isYear })

    val chipYs = chips.map { it.fraction * trackSpanPx }
    for (i in 1 until chipYs.size) {
      assertTrue("Adjacent anchor chips overlapped", chipYs[i] - chipYs[i - 1] >= minChipGapPx - 0.5f)
    }
  }

  @Test
  fun singleYearTimelineEmitsSpacedMonthChipsAlongsideYearHeader() {
    val months = List(6) { offset -> YearMonth.of(2026, 12).minusMonths(offset.toLong()) }
    val epochs = months.flatMap { ym ->
      List(30) { dayIdx ->
        ym.atDay((28 - (dayIdx % 28)).coerceAtLeast(1))
          .atStartOfDay(ZoneOffset.UTC)
          .toInstant()
          .toEpochMilli()
      }
    }
    val timeline = FastScrollTimeline.build(
      itemCount = epochs.size,
      epochMsForItemIndex = { epochs[it] },
      zoneId = ZoneOffset.UTC,
    )
    assertEquals(1, timeline.distinctYearCount)
    assertTrue(timeline.hasMultipleMonths)

    val blocks = BentoGridPlanner.partition(itemCount = epochs.size, seed = 0, columns = 3)
    val mapping = FastScrollMapping(blocks)
    val chips = timeline.anchorChips(
      mapping = mapping,
      viewportHeightPx = 1800,
      rowPx = 360,
      trackSpanPx = 1500,
      minChipGapPx = 96f,
      locale = Locale.US,
    )
    assertEquals("2026", chips.first().label)
    assertTrue(chips.first().isYear)
    assertTrue(
      "Expected short month chips for single-year gallery",
      chips.any { !it.isYear && it.label == "Sep" },
    )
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
  fun draggingFastScrollThumbShowsMonthYearBubbleAndFiresSegmentTickOnMonthCrossings() {
    val items = photos(180, stepMs = DAY_MS)
    show(items)
    val newestDayLabel = RelativeDateFormatter.formatEpochMs(items.first().capturedEpochMs)
    val oldestMonthYear = RelativeDateFormatter.formatMonthYear(items.last().capturedEpochMs)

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

    // Grab the thumb and drag smoothly across ~6 months to the bottom of the gallery
    thumb.performTouchInput {
      down(center)
      repeat(15) { moveBy(Offset(0f, 55f)) }
    }
    compose.mainClock.advanceTimeBy(1_000)

    // Attached date bubble shows Month + Year (e.g. "Jun 2026") and top-center pill is suppressed
    compose.onAllNodes(hasText(oldestMonthYear)).assertCountEquals(1)
    compose.onNode(hasText(oldestMonthYear)).assertIsDisplayed()
    compose.onNode(hasText(newestDayLabel)).assertDoesNotExist()

    // Oldest photo tile is now on screen
    compose.onAllNodesWithContentDescription(items.last().spokenDescription()).onFirst().assertIsDisplayed()

    // Haptics: grab confirmation + crisp SegmentTick on month crossings (never noisy TextHandleMove)
    assertTrue(
      "Expected GestureThresholdActivate on grab, got $recordedHaptics",
      HapticFeedbackType.GestureThresholdActivate in recordedHaptics,
    )
    val segmentTicks = recordedHaptics.count { it == HapticFeedbackType.SegmentTick }
    assertTrue("Expected SegmentTick on month crossings (got $segmentTicks)", segmentTicks in 3..7)
    assertFalse(
      "Should not fire noisy TextHandleMove per-day ticks on multi-month gallery",
      HapticFeedbackType.TextHandleMove in recordedHaptics,
    )

    // Release thumb: GestureEnd haptic fires, date bubble & rail disappear, thumb hides after linger
    compose.onRoot().performTouchInput { up() }
    compose.mainClock.autoAdvance = true
    compose.mainClock.advanceTimeBy(4_000)
    compose.waitForIdle()
    assertTrue(
      "Expected GestureEnd haptic on release, got $recordedHaptics",
      HapticFeedbackType.GestureEnd in recordedHaptics,
    )
    compose.onNode(hasText(oldestMonthYear)).assertDoesNotExist()
    compose.onNodeWithContentDescription("Fast scroll gallery").assertDoesNotExist()
  }

  @Test
  fun grabbingTheThumbStopsAGlidingGallery() {
    val items = photos(400, stepMs = HOUR_MS)
    show(items)
    compose.mainClock.autoAdvance = false
    compose.onRoot().performTouchInput {
      down(center)
      repeat(5) { moveBy(Offset(0f, -60f)) }
      up()
    }
    compose.mainClock.advanceTimeBy(150)

    compose.onNodeWithContentDescription("Fast scroll gallery").performTouchInput { down(center) }
    compose.mainClock.advanceTimeBy(100)
    val whenGrabbed = tilePositions(items)
    compose.mainClock.advanceTimeBy(1_000)

    assertTrue("some photos are on screen", whenGrabbed.isNotEmpty())
    assertEquals(whenGrabbed, tilePositions(items))

    compose.onRoot().performTouchInput { up() }
    compose.waitForIdle()
    compose.mainClock.advanceTimeBy(2_000)
    compose.onNodeWithContentDescription("Fast scroll gallery").assertDoesNotExist()
  }

  private fun tilePositions(items: List<PhoneMediaItem>): Map<String, Float> {
    val names = items.map { it.spokenDescription() }.toSet()
    return compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().mapNotNull { node ->
      node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull { it in names }
        ?.let { it to node.positionInRoot.y }
    }.toMap()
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
