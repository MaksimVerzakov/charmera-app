package com.charmera.core.sync

import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OneWaySyncPlannerTest {

  private fun item(name: String, mtime: Long, fp: String): FingerprintedCameraItem =
    FingerprintedCameraItem(
      item = CameraMediaItem(
        id = name,
        displayName = name,
        relativePath = "DCIM/$name",
        uriString = "content://demo/$name",
        type = if (name.endsWith(".avi")) MediaType.Video else MediaType.Photo,
        sizeBytes = 1024L,
        lastModifiedEpochMs = mtime,
      ),
      fingerprint = fp,
    )

  @Test
  fun skipsAlreadySyncedItemsAndDeduplicatesWithinBatch() {
    val a = item("PICT0000.jpg", 1000L, "fp_a")
    val aDup = item("PICT0000_copy.jpg", 1500L, "fp_a")
    val b = item("PICT0001.jpg", 2000L, "fp_b")
    val c = item("MOVI0002.avi", 3000L, "fp_c")

    val ledger = mapOf(
      "fp_a" to SyncedLedgerRecord("fp_a", "content://media/1", "PICT0000.jpg"),
    )

    val plan = OneWaySyncPlanner.plan(
      cameraItems = listOf(c, aDup, a, b),
      syncedLedger = ledger,
      skipDeletedFromPhone = true,
    )

    assertEquals(listOf("PICT0001.jpg", "MOVI0002.avi"), plan.toImport.map { it.item.displayName })
    assertEquals(1, plan.alreadySyncedCount)
    assertEquals(1, plan.skippedDuplicatesInBatch)
  }

  @Test
  fun emptyCameraCardProducesZeroImportsAndZeroDeletions() {
    val ledger = mapOf(
      "fp_a" to SyncedLedgerRecord("fp_a", "content://media/1", "PICT0000.jpg"),
      "fp_b" to SyncedLedgerRecord("fp_b", "content://media/2", "PICT0000.jpg"),
    )

    val plan = OneWaySyncPlanner.plan(
      cameraItems = emptyList(),
      syncedLedger = ledger,
    )

    assertTrue(plan.toImport.isEmpty())
    assertEquals(0, plan.alreadySyncedCount)
  }

  @Test
  fun respectsSkipDeletedFromPhonePreference() {
    val a = item("PICT0000.jpg", 1000L, "fp_a")
    val ledger = mapOf("fp_a" to SyncedLedgerRecord("fp_a", "content://media/deleted", "PICT0000.jpg"))

    val skipPlan = OneWaySyncPlanner.plan(
      cameraItems = listOf(a),
      syncedLedger = ledger,
      skipDeletedFromPhone = true,
      phoneUriExists = { false },
    )
    assertTrue(skipPlan.toImport.isEmpty())
    assertEquals(1, skipPlan.alreadySyncedCount)
    assertEquals(1, skipPlan.skippedPreviouslyDeletedCount)

    val reimportPlan = OneWaySyncPlanner.plan(
      cameraItems = listOf(a),
      syncedLedger = ledger,
      skipDeletedFromPhone = false,
      phoneUriExists = { false },
    )
    assertEquals(1, reimportPlan.toImport.size)
  }

  @Test
  fun neverRestoresPhotosOrVideosDeletedExternallyViaGooglePhotosOrFilesApp() {
    val deletedPhoto = item("PICT0010.jpg", 1_700_000_000_000L, "fp_photo_deleted_in_gphotos")
    val deletedVideo = item("MOVI0011.avi", 1_700_000_060_000L, "fp_video_deleted_in_files")
    val newPhoto = item("PICT0012.jpg", 1_700_000_120_000L, "fp_brand_new")

    // Both deleted items remain permanently in the sync ledger even though MediaStore URIs no longer exist.
    val ledger = mapOf(
      "fp_photo_deleted_in_gphotos" to SyncedLedgerRecord("fp_photo_deleted_in_gphotos", "content://media/external/images/media/10", "PICT0000.jpg"),
      "fp_video_deleted_in_files" to SyncedLedgerRecord("fp_video_deleted_in_files", "content://media/external/video/media/11", "PICT0000.jpg"),
    )

    val plan = OneWaySyncPlanner.plan(
      cameraItems = listOf(deletedPhoto, deletedVideo, newPhoto),
      syncedLedger = ledger,
      skipDeletedFromPhone = true,
      phoneUriExists = { false },
    )

    assertEquals(listOf("PICT0012.jpg"), plan.toImport.map { it.item.displayName })
    assertEquals(2, plan.alreadySyncedCount)
    assertEquals(2, plan.skippedPreviouslyDeletedCount)
  }

  @Test
  fun tombstoneBlocksUntrackedDeletedItemButAllowsFutureShotAfterCardFormat() {
    val dayMs = 86_400_000L
    val originalShotTime = 1_797_970_000_000L
    val deletedPreExistingPhoto = item("PICT0001.jpg", originalShotTime, "fp_untracked_1")
    val deletedPreExistingVideo = item("MOVI0004.avi", originalShotTime + 5_000L, "fp_untracked_2")
    val reusedNameDaysLater = item("PICT0001.jpg", originalShotTime + (5 * dayMs), "fp_new_after_format")

    val tombstones = listOf(
      DeletedMediaTombstone("PICT0001.jpg", MediaType.Photo, originalShotTime),
      DeletedMediaTombstone("MOVI0004.mp4", MediaType.Video, originalShotTime + 5_000L),
    )

    val plan = OneWaySyncPlanner.plan(
      cameraItems = listOf(deletedPreExistingPhoto, deletedPreExistingVideo, reusedNameDaysLater),
      syncedLedger = emptyMap(),
      skipDeletedFromPhone = true,
      deletedTombstones = tombstones,
    )

    assertEquals(listOf("fp_new_after_format"), plan.toImport.map { it.fingerprint })
    assertEquals(2, plan.alreadySyncedCount)
    assertEquals(2, plan.skippedPreviouslyDeletedCount)
  }

  @Test
  fun aNewShotThatReusesADeletedNameOnTheSameDayIsImported() {
    val deletedAt = 1_797_970_000_000L
    val plan = OneWaySyncPlanner.plan(
      cameraItems = listOf(item("PICT0000.jpg", deletedAt + 5 * 3_600_000L, "fp_new")),
      syncedLedger = emptyMap(),
      skipDeletedFromPhone = true,
      deletedTombstones = listOf(DeletedMediaTombstone("PICT0000", MediaType.Photo, deletedAt)),
    )

    assertEquals(listOf("fp_new"), plan.toImport.map { it.fingerprint })
  }
}
