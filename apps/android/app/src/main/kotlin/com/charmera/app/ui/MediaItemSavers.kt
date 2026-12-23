package com.charmera.app.ui

import androidx.compose.runtime.saveable.Saver
import com.charmera.app.data.media.PhoneMediaItem

/** Phone items waiting for Android's own delete confirmation. */
data class PendingSystemDelete(
  val items: List<PhoneMediaItem>,
  val alsoDeleteFromCharmera: Boolean,
)

/*
 * Rotating the phone recreates the screen. These savers keep only item ids and look the items up
 * again in the gallery, so nothing stale is shown if an item is gone by then.
 */

fun mediaItemSaver(currentItems: () -> List<PhoneMediaItem>): Saver<PhoneMediaItem?, Any> = Saver(
  save = { it?.id },
  restore = { id -> currentItems().firstOrNull { it.id == id } },
)

fun mediaItemListSaver(currentItems: () -> List<PhoneMediaItem>): Saver<List<PhoneMediaItem>, Any> = Saver(
  save = { items -> ArrayList(items.map { it.id }) },
  restore = { ids -> findItems(currentItems(), ids) },
)

fun pendingSystemDeleteSaver(
  currentItems: () -> List<PhoneMediaItem>,
): Saver<PendingSystemDelete?, Any> = Saver(
  save = { pending -> pending?.let { arrayListOf(ArrayList(it.items.map { item -> item.id }), it.alsoDeleteFromCharmera) } },
  restore = { saved ->
    val (ids, alsoDeleteFromCharmera) = saved as List<*>
    PendingSystemDelete(findItems(currentItems(), ids), alsoDeleteFromCharmera as Boolean)
  },
)

private fun findItems(currentItems: List<PhoneMediaItem>, ids: Any?): List<PhoneMediaItem> {
  val wanted = (ids as List<*>).toSet()
  return currentItems.filter { it.id in wanted }
}
