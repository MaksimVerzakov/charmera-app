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
      "fp_a" to SyncedLedgerRecord("fp_a", "content://media/1"),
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
      "fp_a" to SyncedLedgerRecord("fp_a", "content://media/1"),
      "fp_b" to SyncedLedgerRecord("fp_b", "content://media/2"),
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
    val ledger = mapOf("fp_a" to SyncedLedgerRecord("fp_a", "content://media/deleted"))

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
}
