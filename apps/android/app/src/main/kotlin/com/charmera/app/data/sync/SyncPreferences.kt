package com.charmera.app.data.sync

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SyncSettings(
  val autoSyncOnConnect: Boolean = false,
  val skipDeletedFromPhone: Boolean = true,
  val lastSyncEpochMs: Long? = null,
  val lastSyncSummary: String? = null,
)

class SyncPreferences private constructor(
  context: Context,
) {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val _settings = MutableStateFlow(readCurrent())
  val settings: StateFlow<SyncSettings> = _settings.asStateFlow()

  fun setAutoSyncOnConnect(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_SYNC, enabled).apply()
    _settings.value = readCurrent()
  }

  fun setSkipDeletedFromPhone(skip: Boolean) {
    prefs.edit().putBoolean(KEY_SKIP_DELETED, skip).apply()
    _settings.value = readCurrent()
  }

  fun recordLastSync(epochMs: Long, summary: String) {
    prefs.edit()
      .putLong(KEY_LAST_SYNC_MS, epochMs)
      .putString(KEY_LAST_SYNC_SUMMARY, summary)
      .apply()
    _settings.value = readCurrent()
  }

  private fun readCurrent(): SyncSettings = SyncSettings(
    autoSyncOnConnect = prefs.getBoolean(KEY_AUTO_SYNC, false),
    skipDeletedFromPhone = prefs.getBoolean(KEY_SKIP_DELETED, true),
    lastSyncEpochMs = prefs.getLong(KEY_LAST_SYNC_MS, -1L).takeIf { it > 0L },
    lastSyncSummary = prefs.getString(KEY_LAST_SYNC_SUMMARY, null),
  )

  companion object {
    private const val PREFS_NAME = "charmera_sync_prefs"
    private const val KEY_AUTO_SYNC = "auto_sync_on_connect"
    private const val KEY_SKIP_DELETED = "skip_deleted_from_phone"
    private const val KEY_LAST_SYNC_MS = "last_sync_epoch_ms"
    private const val KEY_LAST_SYNC_SUMMARY = "last_sync_summary"

    @Volatile
    private var instance: SyncPreferences? = null

    fun getInstance(context: Context): SyncPreferences =
      instance ?: synchronized(this) {
        instance ?: SyncPreferences(context).also { instance = it }
      }
  }
}
