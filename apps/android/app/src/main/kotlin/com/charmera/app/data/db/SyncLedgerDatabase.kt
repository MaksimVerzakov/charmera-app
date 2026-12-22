package com.charmera.app.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.charmera.core.model.MediaType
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
 * Local ACID SQLite ledger storing content fingerprints of synced Charmera shots so reconnects
 * import 0 duplicates and interrupted transfers resume cleanly.
 */
class SyncLedgerDatabase private constructor(
  context: Context,
) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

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
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    // Future schema migrations go here without dropping user ledger records.
  }

  suspend fun recordSynced(entry: SyncHistoryEntry) = withContext(Dispatchers.IO) {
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

  suspend fun getSyncedLedgerMap(): Map<String, SyncedLedgerRecord> = withContext(Dispatchers.IO) {
    synchronized(this@SyncLedgerDatabase) {
      val out = HashMap<String, SyncedLedgerRecord>()
      readableDatabase.rawQuery(
        "SELECT fingerprint, saved_uri FROM $TABLE_SYNC_LEDGER",
        null,
      ).use { cursor ->
        while (cursor.moveToNext()) {
          val fp = cursor.getString(0)
          val uri = cursor.getString(1)
          out[fp] = SyncedLedgerRecord(fingerprint = fp, savedUri = uri)
        }
      }
      out
    }
  }

  suspend fun getSyncedRelativePathsAndSizes(): Set<String> = withContext(Dispatchers.IO) {
    synchronized(this@SyncLedgerDatabase) {
      val out = HashSet<String>()
      readableDatabase.rawQuery(
        "SELECT relative_path, size_bytes FROM $TABLE_SYNC_LEDGER",
        null,
      ).use { cursor ->
        while (cursor.moveToNext()) {
          out += "${cursor.getString(0)}|${cursor.getLong(1)}"
        }
      }
      out
    }
  }

  suspend fun clearLedgerHistoryOnly() = withContext(Dispatchers.IO) {
    synchronized(this@SyncLedgerDatabase) {
      // Only clears local ledger index; NEVER deletes photos/videos from phone or camera.
      writableDatabase.delete(TABLE_SYNC_LEDGER, null, null)
      refreshHistorySync()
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
    private const val DB_NAME = "charmera_sync_ledger.db"
    private const val DB_VERSION = 1
    private const val TABLE_SYNC_LEDGER = "sync_ledger"

    @Volatile
    private var instance: SyncLedgerDatabase? = null

    fun getInstance(context: Context): SyncLedgerDatabase =
      instance ?: synchronized(this) {
        instance ?: SyncLedgerDatabase(context.applicationContext).also { instance = it }
      }
  }
}
