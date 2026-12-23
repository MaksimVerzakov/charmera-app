package com.charmera.app.data.sync

import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import com.charmera.core.sync.SyncedLedgerRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraCleanupPlannerTest {

  private val phone = mutableMapOf("uri-0" to PhoneMedia("PICT0000.jpg", 900))
  private val lookup = PhoneMediaLookup { phone[it] }
  private val record = SyncedLedgerRecord("fp-0", "uri-0", "PICT0000.jpg")

  @Test
  fun aSyncedShotWithItsPhoneCopyCanBeDeleted() {
    val plan = plan(shot(0))

    assertEquals(listOf("0"), plan.syncedItems.map { it.id })
    assertEquals(1200L, plan.reclaimableBytes)
  }

  @Test
  fun aSyncedShotWhosePhoneCopyIsGoneIsKept() {
    phone.clear()

    val plan = plan(shot(0))

    assertTrue(plan.syncedItems.isEmpty())
    assertEquals(listOf("0"), plan.unsyncedItems.map { it.id })
  }

  @Test
  fun aShotThatWasNeverSyncedOrCannotBeReadIsKept() {
    val plan = CameraCleanupPlanner(mapOf("fp-0" to record), lookup)
      .plan(listOf(shot(0), shot(1), shot(2))) { if (it.id == "2") null else "fp-${it.id}" }

    assertEquals(listOf("0"), plan.syncedItems.map { it.id })
    assertEquals(listOf("1", "2"), plan.unsyncedItems.map { it.id })
  }

  @Test
  fun anotherItemOrAnEmptyFileAtTheSameUriIsNotACopy() {
    phone["uri-0"] = PhoneMedia("IMG_2041.jpg", 900)
    assertFalse(lookup.hasCopyOf(record))

    phone["uri-0"] = PhoneMedia("PICT0000.jpg", 0)
    assertFalse(lookup.hasCopyOf(record))
  }

  @Test
  fun aCopyThatAndroidNumberedStillCounts() {
    phone["uri-0"] = PhoneMedia("PICT0000 (2).jpg", 900)

    assertTrue(lookup.hasCopyOf(record))
  }

  private fun plan(vararg shots: CameraMediaItem) =
    CameraCleanupPlanner(mapOf("fp-0" to record), lookup).plan(shots.toList()) { "fp-${it.id}" }

  private fun shot(id: Int) = CameraMediaItem(
    id = "$id",
    displayName = "PICT000$id.jpg",
    relativePath = "DCIM/PICT000$id.jpg",
    uriString = "charmera-usb:///DCIM/PICT000$id.jpg",
    type = MediaType.Photo,
    sizeBytes = 1200,
    lastModifiedEpochMs = 0,
  )
}
