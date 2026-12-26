package com.charmera.app.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.charmera.core.model.MediaType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SyncLedgerDatabaseTest {

  private val context: Context = RuntimeEnvironment.getApplication()

  @Test
  fun upgradingFromTheFirstVersionKeepsTheHistory() = runTest {
    val file = context.getDatabasePath(SyncLedgerDatabase.DB_NAME).apply { parentFile?.mkdirs() }
    SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
      db.execSQL(
        "CREATE TABLE sync_ledger (fingerprint TEXT PRIMARY KEY, display_name TEXT NOT NULL, " +
          "relative_path TEXT NOT NULL, media_type TEXT NOT NULL, size_bytes INTEGER NOT NULL, " +
          "shot_epoch_ms INTEGER NOT NULL, synced_epoch_ms INTEGER NOT NULL, saved_uri TEXT NOT NULL)",
      )
      db.insertOrThrow(
        "sync_ledger",
        null,
        ContentValues().apply {
          put("fingerprint", "old")
          put("display_name", "PICT0000.jpg")
          put("relative_path", "DCIM/PICT0000.jpg")
          put("media_type", "Photo")
          put("size_bytes", 1200)
          put("shot_epoch_ms", 1L)
          put("synced_epoch_ms", 2L)
          put("saved_uri", "content://media/1")
        },
      )
      db.version = 1
    }

    SyncLedgerDatabase(context).use { ledger ->
      assertEquals("content://media/1", ledger.getSyncedLedgerMap().getValue("old").savedUri)
      assertEquals(listOf("PICT0000.jpg"), ledger.history.value.map { it.displayName })
      // Tables added in versions 2 and 3 are usable after the upgrade.
      assertTrue(ledger.getDeletedTombstones().isEmpty())
      assertTrue(ledger.getPendingCameraDeletes().isEmpty())
    }
  }

  @Test
  fun historySurvivesReopening() = runTest {
    SyncLedgerDatabase(context).use { it.recordSynced(entry("a")) }

    SyncLedgerDatabase(context).use { assertEquals(setOf("a"), it.getSyncedLedgerMap().keys) }
  }

  @Test
  fun deletingAnUntrackedPhoneFileLeavesATombstoneButATrackedOneDoesNot() = runTest {
    SyncLedgerDatabase(context).use { ledger ->
      ledger.recordSynced(entry("a"))
      ledger.recordInAppDeletion("content://media/a", "PICT0000.jpg", MediaType.Photo, 1L)
      ledger.recordInAppDeletion("content://media/x", "PICT0009.jpg", MediaType.Photo, 1L)

      assertEquals(setOf("a"), ledger.getSyncedLedgerMap().keys)
      assertEquals(listOf("pict0009"), ledger.getDeletedTombstones().map { it.nameStem })
    }
  }

  @Test
  fun queuedCameraDeletesKeepTheFingerprintUntilRemoved() = runTest {
    SyncLedgerDatabase(context).use { ledger ->
      ledger.recordSynced(entry("a"))
      ledger.enqueueCameraDelete("content://media/a", "PICT0000.jpg", MediaType.Photo, 1L)
      ledger.enqueueCameraDelete("content://media/x", "PICT0009.jpg", MediaType.Photo, 1L)

      val (tracked, untracked) = ledger.getPendingCameraDeletes()
      assertEquals("a", tracked.fingerprint)
      assertNull(untracked.fingerprint)

      ledger.removePendingCameraDeletes(listOf(tracked.id))
      assertEquals(listOf(untracked.id), ledger.getPendingCameraDeletes().map { it.id })
    }
  }

  @Test
  fun batchedBulkDeletionsWriteTombstonesAndPendingCameraDeletesAtomically() = runTest {
    SyncLedgerDatabase(context).use { ledger ->
      ledger.recordSynced(entry("tracked"))
      ledger.recordInAppDeletions(
        items = listOf(
          SyncLedgerDatabase.DeletionInput("content://media/tracked", "PICT0000.jpg", MediaType.Photo, 10L),
          SyncLedgerDatabase.DeletionInput("content://media/untracked", "PICT0009.jpg", MediaType.Photo, 20L),
        ),
        alsoDeleteFromCharmera = true,
      )

      assertEquals(listOf("pict0009"), ledger.getDeletedTombstones().map { it.nameStem })
      val pending = ledger.getPendingCameraDeletes()
      assertEquals(2, pending.size)
      assertEquals("tracked", pending[0].fingerprint)
      assertNull(pending[1].fingerprint)
    }
  }

  private fun entry(id: String) = SyncHistoryEntry(
    fingerprint = id,
    displayName = "PICT0000.jpg",
    relativePath = "DCIM/PICT0000.jpg",
    type = MediaType.Photo,
    sizeBytes = 1200,
    shotEpochMs = 1L,
    syncedEpochMs = 2L,
    savedUri = "content://media/$id",
  )
}
