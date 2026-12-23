package com.charmera.core.sync

import com.charmera.core.model.MediaType
import kotlin.math.abs

data class PendingCameraDeleteTarget(
  val id: Long,
  val fingerprint: String?,
  val nameStem: String,
  val type: MediaType,
  val capturedEpochMs: Long,
)

data class MatchedCameraDelete(
  val target: PendingCameraDeleteTarget,
  val cameraItem: FingerprintedCameraItem,
)

/**
 * Pure KMP matcher mapping user-requested "Also delete from Charmera" queue entries to mounted
 * camera items. Prefers exact SHA-256 fingerprint match; falls back to normalized stem + media
 * type + 24h timestamp window only when no fingerprint was stored (pre-existing untracked files).
 */
object PendingCameraDeleteMatcher {
  private const val TIME_TOLERANCE_MS = 24L * 60L * 60L * 1000L

  fun match(
    cameraItems: List<FingerprintedCameraItem>,
    targets: List<PendingCameraDeleteTarget>,
  ): List<MatchedCameraDelete> {
    if (cameraItems.isEmpty() || targets.isEmpty()) return emptyList()

    val byFingerprint = cameraItems.associateBy { it.fingerprint }
    val matchedCameraIds = HashSet<String>()
    val results = mutableListOf<MatchedCameraDelete>()

    for (target in targets) {
      val exact = target.fingerprint?.let { byFingerprint[it] }
      if (exact != null && matchedCameraIds.add(exact.item.id)) {
        results += MatchedCameraDelete(target = target, cameraItem = exact)
        continue
      }

      if (target.fingerprint == null) {
        val targetStem = OneWaySyncPlanner.normalizeStem(target.nameStem)
        val fallback = cameraItems.firstOrNull { candidate ->
          candidate.item.id !in matchedCameraIds &&
            candidate.item.type == target.type &&
            OneWaySyncPlanner.normalizeStem(candidate.item.displayName) == targetStem &&
            abs(candidate.item.lastModifiedEpochMs - target.capturedEpochMs) <= TIME_TOLERANCE_MS
        }
        if (fallback != null && matchedCameraIds.add(fallback.item.id)) {
          results += MatchedCameraDelete(target = target, cameraItem = fallback)
        }
      }
    }

    return results
  }
}
