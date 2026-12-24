package com.charmera.app.data.sync

import com.charmera.core.model.CameraMediaItem
import com.charmera.core.sync.SyncedLedgerRecord

/**
 * What "Clean up Charmera" may delete. [syncedItems] were synced AND their phone copy was found;
 * everything else on the camera is in [unsyncedItems] and only goes with "Delete all".
 */
data class CameraCleanupPlan(
  val syncedItems: List<CameraMediaItem>,
  val unsyncedItems: List<CameraMediaItem> = emptyList(),
  val phoneCopies: Map<String, SyncedLedgerRecord> = emptyMap(),
) {
  val reclaimableBytes: Long get() = syncedItems.sumOf { it.sizeBytes }
  val unsyncedCount: Int get() = unsyncedItems.size
  val allItems: List<CameraMediaItem> get() = syncedItems + unsyncedItems
  val allBytes: Long get() = allItems.sumOf { it.sizeBytes }
}

/**
 * The sync history only proves that a shot was copied once. This checks that the copy still exists,
 * so cleanup never deletes the last one.
 */
class CameraCleanupPlanner(
  private val ledger: Map<String, SyncedLedgerRecord>,
  private val phoneMedia: PhoneMediaLookup,
) {
  /** [fingerprintOf] returns null for a file that cannot be read in full. Such a file is kept. */
  fun plan(
    cameraItems: List<CameraMediaItem>,
    fingerprintOf: (CameraMediaItem) -> String?,
  ): CameraCleanupPlan {
    val phoneCopies = HashMap<String, SyncedLedgerRecord>()
    val (synced, unsynced) = cameraItems.partition { item ->
      val record = fingerprintOf(item)?.let(ledger::get)
      val hasCopy = record != null && phoneMedia.hasCopyOf(record)
      if (hasCopy) phoneCopies[item.id] = record
      hasCopy
    }
    return CameraCleanupPlan(syncedItems = synced, unsyncedItems = unsynced, phoneCopies = phoneCopies)
  }
}

/**
 * True when the phone still has the saved copy. The name is checked as well as the URI, because
 * another item could have the same `MediaStore` id after the history moved to a new phone.
 */
fun PhoneMediaLookup.hasCopyOf(record: SyncedLedgerRecord): Boolean {
  val found = find(record.savedUri) ?: return false
  return found.sizeBytes > 0L && isSameSavedName(saved = record.displayName, found = found.displayName)
}

/** Android appends " (1)", " (2)"… when the folder already has a file with that name. */
private fun isSameSavedName(saved: String, found: String): Boolean {
  fun extension(name: String) = name.substringAfterLast('.', "").lowercase()
  if (extension(saved) != extension(found)) return false
  val savedStem = saved.substringBeforeLast('.')
  val foundStem = found.substringBeforeLast('.').replace(Regex(" \\(\\d+\\)$"), "")
  return savedStem.equals(foundStem, ignoreCase = true)
}
