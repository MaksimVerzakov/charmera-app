package com.charmera.core.sync

import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import kotlin.math.abs

data class FingerprintedCameraItem(
  val item: CameraMediaItem,
  val fingerprint: String,
)

data class SyncedLedgerRecord(
  val fingerprint: String,
  val savedUri: String,
  val displayName: String,
)

/**
 * Fallback tombstone recorded when a user deletes a pre-existing `DCIM/Charmatic` file inside the
 * app that did not yet have a SHA-256 entry in `sync_ledger`. Matching requires the same filename
 * stem, media type, and capture timestamp within 24 hours so re-used filenames after formatting an
 * SD card later still import normally.
 */
data class DeletedMediaTombstone(
  val nameStem: String,
  val type: MediaType,
  val capturedEpochMs: Long,
)

/**
 * Result of non-destructive one-way sync planning.
 *
 * SECURITY.md §1 invariant: By design, [OneWaySyncPlan] has NO delete list — an empty or swapped
 * camera card NEVER deletes or modifies media saved on the phone, and never mutates the camera.
 */
data class OneWaySyncPlan(
  val toImport: List<FingerprintedCameraItem>,
  val alreadySyncedCount: Int,
  val skippedDuplicatesInBatch: Int,
  val skippedPreviouslyDeletedCount: Int,
)

object OneWaySyncPlanner {
  private const val TOMBSTONE_TIME_TOLERANCE_MS = 24L * 60L * 60L * 1000L

  fun plan(
    cameraItems: List<FingerprintedCameraItem>,
    syncedLedger: Map<String, SyncedLedgerRecord>,
    skipDeletedFromPhone: Boolean = true,
    phoneUriExists: (String) -> Boolean = { true },
    deletedTombstones: List<DeletedMediaTombstone> = emptyList(),
  ): OneWaySyncPlan {
    val toImport = mutableListOf<FingerprintedCameraItem>()
    val seenInCurrentBatch = HashSet<String>()
    var alreadySynced = 0
    var duplicatesInBatch = 0
    var skippedDeleted = 0

    // Sort oldest-first so chronological import order is deterministic and resume-friendly.
    val ordered = cameraItems.sortedWith(
      compareBy<FingerprintedCameraItem> { it.item.lastModifiedEpochMs }
        .thenBy { it.item.displayName.lowercase() },
    )

    for (candidate in ordered) {
      if (!seenInCurrentBatch.add(candidate.fingerprint)) {
        duplicatesInBatch++
        continue
      }

      val existing = syncedLedger[candidate.fingerprint]
      if (existing != null) {
        if (skipDeletedFromPhone) {
          alreadySynced++
          continue
        }
        if (phoneUriExists(existing.savedUri)) {
          alreadySynced++
          continue
        }
        // User opted into re-importing items they previously deleted from phone.
        toImport += candidate
      } else if (skipDeletedFromPhone && matchesTombstone(candidate.item, deletedTombstones)) {
        alreadySynced++
        skippedDeleted++
      } else {
        toImport += candidate
      }
    }

    if (skipDeletedFromPhone) {
      // Count how many already-synced entries no longer exist on phone for UI transparency.
      for (candidate in ordered) {
        val existing = syncedLedger[candidate.fingerprint] ?: continue
        if (!phoneUriExists(existing.savedUri)) skippedDeleted++
      }
    }

    return OneWaySyncPlan(
      toImport = toImport,
      alreadySyncedCount = alreadySynced,
      skippedDuplicatesInBatch = duplicatesInBatch,
      skippedPreviouslyDeletedCount = skippedDeleted,
    )
  }

  private fun matchesTombstone(
    item: CameraMediaItem,
    tombstones: List<DeletedMediaTombstone>,
  ): Boolean {
    if (tombstones.isEmpty()) return false
    val itemStem = normalizeStem(item.displayName)
    return tombstones.any { t ->
      t.type == item.type &&
        normalizeStem(t.nameStem) == itemStem &&
        abs(item.lastModifiedEpochMs - t.capturedEpochMs) <= TOMBSTONE_TIME_TOLERANCE_MS
    }
  }

  fun normalizeStem(fileName: String): String =
    fileName
      .substringAfterLast('/')
      .substringAfterLast('\\')
      .substringBeforeLast('.')
      .trim()
      .lowercase()
}
