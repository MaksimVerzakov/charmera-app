package com.charmera.app.ui

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaItemSaversTest {
  private var gallery = List(4) { photo("img:$it") }

  @Test
  fun viewerReopensOnTheSameItem() {
    assertEquals(gallery[2], saveAndRestore(mediaItemSaver { gallery }, gallery[2]))
  }

  @Test
  fun viewerStaysClosedWhenTheItemIsGone() {
    val opened = gallery[2]
    assertNull(saveAndRestore(mediaItemSaver { gallery - opened }, opened))
  }

  @Test
  fun deleteDialogKeepsItsItems() {
    val chosen = listOf(gallery[0], gallery[3])
    assertEquals(chosen, saveAndRestore(mediaItemListSaver { gallery }, chosen))
  }

  @Test
  fun systemDeleteKeepsItemsAndCameraChoice() {
    val pending = PendingSystemDelete(listOf(gallery[1]), alsoDeleteFromCharmera = true)
    assertEquals(pending, saveAndRestore(pendingSystemDeleteSaver { gallery }, pending))
  }

  private fun <T> saveAndRestore(saver: Saver<T, Any>, value: T): T? {
    val scope = SaverScope { true }
    val saved = with(saver) { scope.save(value) } ?: return null
    return saver.restore(saved)
  }

  private fun photo(id: String) =
    PhoneMediaItem(id, 1L, "content://$id", "PICT0001.jpg", MediaType.Photo, 1L, 1_797_970_000_000L)
}
