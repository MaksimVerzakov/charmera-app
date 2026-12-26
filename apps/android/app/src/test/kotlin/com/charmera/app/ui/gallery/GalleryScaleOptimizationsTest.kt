package com.charmera.app.ui.gallery

import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.core.gallery.BentoGridPlanner
import com.charmera.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class GalleryScaleOptimizationsTest {

  private fun sampleMedia(count: Int): List<PhoneMediaItem> = List(count) { idx ->
    val isVideo = idx % 5 == 0
    PhoneMediaItem(
      id = if (isVideo) "vid:$idx" else "img:$idx",
      mediaStoreId = idx.toLong(),
      contentUriString = "content://media/$idx",
      displayName = if (isVideo) "MOVI%04d.mp4".format(idx) else "PICT%04d.jpg".format(idx),
      type = if (isVideo) MediaType.Video else MediaType.Photo,
      sizeBytes = 320_000L,
      capturedEpochMs = 1_798_000_000_000L - idx * 60_000L,
    )
  }

  @Test
  fun uiStatePreservesPhotoAndVideoListReferencesAcrossSelectionAndConnectionCopies() {
    val media = sampleMedia(200)
    val initial = PhoneGalleryUiState(isLoadingGallery = false, allMedia = media)
    val photosBefore = initial.photos
    val videosBefore = initial.videos
    assertEquals(160, photosBefore.size)
    assertEquals(40, videosBefore.size)

    val afterSelect = initial.copy(selectedIds = setOf("img:1", "img:2"))
    assertSame("Selection update must not re-filter photos", photosBefore, afterSelect.photos)
    assertSame("Selection update must not re-filter videos", videosBefore, afterSelect.videos)

    val afterUsb = afterSelect.copy(isCameraMounted = true)
    assertSame(photosBefore, afterUsb.photos)
    assertSame(videosBefore, afterUsb.videos)

    // Replacing allMedia via copy still computes accurate partitions
    val smaller = media.take(10)
    val replaced = afterUsb.copy(allMedia = smaller)
    assertEquals(8, replaced.photos.size)
    assertEquals(2, replaced.videos.size)
  }

  @Test
  fun blockIndexForItemMatchesLinearScanForNarrowAndWideGrids() {
    for (columns in listOf(BentoGridPlanner.NARROW_COLUMNS, BentoGridPlanner.WIDE_COLUMNS)) {
      val blocks = BentoGridPlanner.partition(itemCount = 500, seed = 0, columns = columns)
      assertEquals(-1, blockIndexForItem(blocks, -1))
      assertEquals(-1, blockIndexForItem(blocks, 500))
      for (itemIdx in 0 until 500) {
        val expected = blocks.indexOfFirst { block -> block.cells.any { it.itemIndex == itemIdx } }
        assertEquals("columns=$columns item=$itemIdx", expected, blockIndexForItem(blocks, itemIdx))
      }
    }
    assertEquals(-1, blockIndexForItem(emptyList(), 0))
  }
}
