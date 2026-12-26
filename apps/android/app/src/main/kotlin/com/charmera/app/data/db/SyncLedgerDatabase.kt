package com.charmera.app.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.charmera.app.data.sync.SyncLedger
import com.charmera.core.model.MediaType
import com.charmera.core.sync.DeletedMediaTombstone
import com.charmera.core.sync.OneWaySyncPlanner
import com.charmera.core.sync.PendingCameraDeleteTarget
import com.charmera.core.sync.SyncedLedgerRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class SyncHistoryEntry(
  val fingerprint: String,
  val displayName: String,
  val relativePath: String,
  val type: MediaType,
  val sizeBytes: Long,
  val shotEpochMs: Long,
  val syncedEpochMs: Long,
  val savedUri: String,
)

/**
 * Local ACID SQLite ledger storing content fingerprints of synced Charmera shots (plus fallback
 * deletion tombstones for pre-existing files deleted in-app) so reconnects import 0 duplicates and
 * NEVER restore photos or videos deleted on the phone (in-app, via Files app, or Google Photos).
 */
class SyncLedgerDatabase internal constructor(
  context: Context,
) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), SyncLedger {

  private val _history = MutableStateFlow<List<SyncHistoryEntry>>(emptyList())
  val history: StateFlow<List<SyncHistoryEntry>> = _history.asStateFlow()

  init {
    refreshHistorySync()
  }

  override fun onCreate(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE $TABLE_SYNC_LEDGER (
        fingerprint TEXT PRIMARY KEY,
        display_name TEXT NOT NULL,
        relative_path TEXT NOT NULL,
        media_type TEXT NOT NULL,
        size_bytes INTEGER NOT NULL,
        shot_epoch_ms INTEGER NOT NULL,
        synced_epoch_ms INTEGER NOT NULL,
        saved_uri TEXT NOT NULL
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX idx_sync_ledger_synced_at ON $TABLE_SYNC_LEDGER(synced_epoch_ms DESC)")
    createDeletedTombstonesTable(db)
    createPendingCameraDeletesTable(db)
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    if (oldVersion < 2) {
      createDeletedTombstonesTable(db)
    }
    if (oldVersion < 3) {
      createPendingCameraDeletesTable(db)
    }
  }

  private fun createPendingCameraDeletesTable(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS $TABLE_PENDING_CAMERA_DELETES (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        fingerprint TEXT,
        name_stem TEXT NOT NULL,
        media_type TEXT NOT NULL,
        captured_epoch_ms INTEGER NOT NULL,
        queued_epoch_ms INTEGER NOT NULL
      )
      """.trimIndent(),
    )
  }

  private fun createDeletedTombstonesTable(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS $TABLE_DELETED_TOMBSTONES (
        name_stem TEXT NOT NULL,
        media_type TEXT NOT NULL,
        captured_epoch_ms INTEGER NOT NULL,
        deleted_epoch_ms INTEGER NOT NULL,
        PRIMARY KEY (name_stem, media_type, captured_epoch_ms)
      )
      """.trimIndent(),
    )
  }

  override suspend fun recordSynced(entry: SyncHistoryEntry) = withContext(Dispatchers.IO) {
    synchronized(this@SyncLedgerDatabase) {
      val values = ContentValues().apply {
        put("fingerprint", entry.fingerprint)
        put("display_name", entry.displayName)
        put("relative_path", entry.relativePath)
        put("media_type", entry.type.name)
        put("size_bytes", entry.sizeBytes)
        put("shot_epoch_ms", entry.shotEpochMs)
        put("synced_epoch_ms", entry.syncedEpochMs)
        put("saved_uri", entry.savedUri)
      }
      writableDatabase.insertWithOnConflict(
        TABLE_SYNC_LEDGER,
        null,
        values,
        SQLiteDatabase.CONFLICT_REPLACE,
      )
      refreshHistorySync()
    }
  }

  data class DeletionInput(
    val savedUri: String,
    val displayName: String,
    val type: MediaType,
    val capturedEpochMs: Long,
  )

  /**
   * Batches tombstone & optional pending-camera-delete writes for bulk deletions into a single
   * SQLite transaction so deleting hundreds or thousands of items takes milliseconds instead of
   * issuing one fsync per item.
   */
  suspend fun recordInAppDeletions(
    items: List<DeletionInput>,
    alsoDeleteFromCharmera: Boolean,
  ) = withContext(Dispatchers.IO) {
    if (items.isEmpty()) return@withContext
    synchronized(this@SyncLedgerDatabase) {
      val db = writableDatabase
      val now = System.currentTimeMillis()
      db.beginTransaction()
      try {
        for (item in items) {
          val fingerprint = db.rawQuery(
            "SELECT fingerprint FROM $TABLE_SYNC_LEDGER WHERE saved_uri = ? LIMIT 1",
            arrayOf(item.savedUri),
          ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

          val stem = OneWaySyncPlanner.normalizeStem(item.displayName)
          if (fingerprint == null) {
            val tombstone = ContentValues().apply {
              put("name_stem", stem)
              put("media_type", item.type.name)
              put("captured_epoch_ms", item.capturedEpochMs)
              put("deleted_epoch_ms", now)
            }
            db.insertWithOnConflict(
              TABLE_DELETED_TOMBSTONES,
              null,
              tombstone,
              SQLiteDatabase.CONFLICT_REPLACE,
            )
          }

          if (alsoDeleteFromCharmera) {
            val pending = ContentValues().apply {
              if (fingerprint != null) put("fingerprint", fingerprint) else putNull("fingerprint")
              put("name_stem", stem)
              put("media_type", item.type.name)
              put("captured_epoch_ms", item.capturedEpochMs)
              put("queued_epoch_ms", now)
            }
            db.insert(TABLE_PENDING_CAMERA_DELETES, null, pending)
          }
        }
        db.setTransactionSuccessful()
      } finally {
        db.endTransaction()
      }
    }
  }

  /**
   * Keeps any existing fingerprint row in `sync_ledger` untouched AND records a fallback tombstone
   * if the deleted phone item was not yet tracked in `sync_ledger` (e.g., pre-existing files in
   * `DCIM/Charmatic`).
   */
  suspend fun recordInAppDeletion(
    savedUri: String,
    displayName: String,
    type: MediaType,
    capturedEpochMs: Long,
  ) = recordInAppDeletions(
    items = listOf(DeletionInput(savedUri, displayName, type, capturedEpochMs)),
    alsoDeleteFromCharmera = false,
  )

  override suspend fun getDeletedTombstones(): List<DeletedMediaTombstone> = withContext(Dispatchers.IO) {
    synchronized(this@SyncLedgerDatabase) {
      val out = mutableListOf<DeletedMediaTombstone>()
      readableDatabase.rawQuery(
        "SELECT name_stem, media_type, captured_epoch_ms FROM $TABLE_DELETED_TOMBSTONES",
        null,
      ).use { cursor ->
        while (cursor.moveToNext()) {
          val stem = cursor.getString(0)
          val type = runCatching { MediaType.valueOf(cursor.getString(1)) }.getOrDefault(MediaType.Photo)
          val capturedMs = cursor.getLong(2)
          out += DeletedMediaTombstone(
            nameStem = stem,
            type = type,
            capturedEpochMs = capturedMs,
          )
        }
      }
      out
    }
  }

  suspend fun enqueueCameraDelete(
    savedUri: String,
    displayName: String,
    type: MediaType,
    capturedEpochMs: Long,
  ) = withContext(Dispatchers.IO) {
    synchronized(this@SyncLedgerDatabase) {
      val fingerprint = readableDatabase.rawQuery(
        "SELECT fingerprint FROM $TABLE_SYNC_LEDGER WHERE saved_uri = ? LIMIT 1",
        arrayOf(savedUri),
      ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

      val values = ContentValues().apply {
        if (fingerprint != null) put("fingerprint", fingerprint) else putNull("fingerprint")
        put("name_stem", OneWaySyncPlanner.normalizeStem(displayName))
        put("media_type", type.name)
        put("captured_epoch_ms", capturedEpochMs)
        put("queued_epoch_ms", System.currentTimeMillis())
      }
      writableDatabase.insert(TABLE_PENDING_CAMERA_DELETES, null, values)
    }
  }

  suspend fun getPendingCameraDeletes(): List<PendingCameraDeleteTarget> = withContext(Dispatchers.IO) {
    synchronized(this@SyncLedgerDatabase) {
      val out = mutableListOf<PendingCameraDeleteTarget>()
      readableDatabase.rawQuery(
        "SELECT id, fingerprint, name_stem, media_type, captured_epoch_ms FROM $TABLE_PENDING_CAMERA_DELETES ORDER BY id ASC",
        null,
      ).use { c ->
        while (c.moveToNext()) {
          val id = c.getLong(0)
          val fp = if (c.isNull(1)) null else c.getString(1)
          val stem = c.getString(2)
          val type = runCatching { MediaType.valueOf(c.getString(3)) }.getOrDefault(MediaType.Photo)
          val capturedMs = c.getLong(4)
          out += PendingCameraDeleteTarget(
            id = id,
            fingerprint = fp,
            nameStem = stem,
            type = type,
            capturedEpochMs = capturedMs,
          )
        }
      }
      out
    }
  }

  suspend fun removePendingCameraDeletes(ids: Collection<Long>) = withContext(Dispatchers.IO) {
    if (ids.isEmpty()) return@withContext
    synchronized(this@SyncLedgerDatabase) {
      val placeholders = ids.joinToString(",") { "?" }
      val args = ids.map { it.toString() }.toTypedArray()
      writableDatabase.delete(TABLE_PENDING_CAMERA_DELETES, "id IN ($placeholders)", args)
    }
  }

  override suspend fun getSyncedLedgerMap(): Map<String, SyncedLedgerRecord> = withContext(Dispatchers.IO) {
    synchronized(this@SyncLedgerDatabase) {
      val out = HashMap<String, SyncedLedgerRecord>()
      readableDatabase.rawQuery(
        "SELECT fingerprint, saved_uri, display_name FROM $TABLE_SYNC_LEDGER",
        null,
      ).use { cursor ->
        while (cursor.moveToNext()) {
          val fp = cursor.getString(0)
          out[fp] = SyncedLedgerRecord(
            fingerprint = fp,
            savedUri = cursor.getString(1),
            displayName = cursor.getString(2),
          )
        }
      }
      out
    }
  }

  private fun refreshHistorySync() {
    val rows = mutableListOf<SyncHistoryEntry>()
    readableDatabase.rawQuery(
      """
      SELECT fingerprint, display_name, relative_path, media_type, size_bytes, shot_epoch_ms, synced_epoch_ms, saved_uri
      FROM $TABLE_SYNC_LEDGER
      ORDER BY synced_epoch_ms DESC
      LIMIT 200
      """.trimIndent(),
      null,
    ).use { c ->
      while (c.moveToNext()) {
        val type = runCatching { MediaType.valueOf(c.getString(3)) }.getOrDefault(MediaType.Photo)
        rows += SyncHistoryEntry(
          fingerprint = c.getString(0),
          displayName = c.getString(1),
          relativePath = c.getString(2),
          type = type,
          sizeBytes = c.getLong(4),
          shotEpochMs = c.getLong(5),
          syncedEpochMs = c.getLong(6),
          savedUri = c.getString(7),
        )
      }
    }
    _history.value = rows
  }

  companion object {
    internal const val DB_NAME = "charmera_sync_ledger.db"
    private const val DB_VERSION = 3
    private const val TABLE_SYNC_LEDGER = "sync_ledger"
    private const val TABLE_DELETED_TOMBSTONES = "deleted_tombstones"
    private const val TABLE_PENDING_CAMERA_DELETES = "pending_camera_deletes"

    @Volatile
    private var instance: SyncLedgerDatabase? = null

    fun getInstance(context: Context): SyncLedgerDatabase =
      instance ?: synchronized(this) {
        instance ?: SyncLedgerDatabase(context.applicationContext).also { instance = it }
      }
  }
}
