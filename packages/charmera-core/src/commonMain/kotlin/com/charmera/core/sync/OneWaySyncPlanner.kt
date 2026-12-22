package com.charmera.core.sync

import com.charmera.core.model.CameraMediaItem

data class FingerprintedCameraItem(
  val item: CameraMediaItem,
  val fingerprint: String,
)

data class SyncedLedgerRecord(
  val fingerprint: String,
  val savedUri: String,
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
  fun plan(
    cameraItems: List<FingerprintedCameraItem>,
    syncedLedger: Map<String, SyncedLedgerRecord>,
    skipDeletedFromPhone: Boolean = true,
    phoneUriExists: (String) -> Boolean = { true },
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
      } else {
        toImport += candidate
      }
    }

    if (skipDeletedFromPhone) {
      // Count how many already-synced entries no longer exist on phone for UI transparency (optional).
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
}
