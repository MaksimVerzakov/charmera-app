package com.charmera.core.sync

import com.charmera.core.model.MediaType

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
 * type + capture time only when no fingerprint was stored (pre-existing untracked files). The time has
 * to agree closely, so a new shot that reuses the name is never deleted.
 */
object PendingCameraDeleteMatcher {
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
        val fallback = cameraItems.firstOrNull { candidate ->
          candidate.item.id !in matchedCameraIds &&
            OneWaySyncPlanner.isSameUntrackedShot(
              item = candidate.item,
              phoneName = target.nameStem,
              type = target.type,
              capturedEpochMs = target.capturedEpochMs,
            )
        }
        if (fallback != null && matchedCameraIds.add(fallback.item.id)) {
          results += MatchedCameraDelete(target = target, cameraItem = fallback)
        }
      }
    }

    return results
  }
}
