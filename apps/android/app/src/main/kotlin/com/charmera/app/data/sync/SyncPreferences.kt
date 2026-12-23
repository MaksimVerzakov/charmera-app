package com.charmera.app.data.sync

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SyncSettings(
  val autoSyncOnConnect: Boolean = true,
  val skipDeletedFromPhone: Boolean = true,
  /** Why the last sync did not save everything, until the next sync or until the user dismisses it. */
  val syncProblem: String? = null,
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

  fun setSyncProblem(problem: String?) {
    prefs.edit().putString(KEY_SYNC_PROBLEM, problem).apply()
    _settings.value = readCurrent()
  }

  private fun readCurrent(): SyncSettings = SyncSettings(
    autoSyncOnConnect = prefs.getBoolean(KEY_AUTO_SYNC, true),
    skipDeletedFromPhone = true,
    syncProblem = prefs.getString(KEY_SYNC_PROBLEM, null),
  )

  companion object {
    private const val PREFS_NAME = "charmera_sync_prefs"
    private const val KEY_AUTO_SYNC = "auto_sync_on_connect"
    private const val KEY_SKIP_DELETED = "skip_deleted_from_phone"
    private const val KEY_SYNC_PROBLEM = "sync_problem"

    @Volatile
    private var instance: SyncPreferences? = null

    fun getInstance(context: Context): SyncPreferences =
      instance ?: synchronized(this) {
        instance ?: SyncPreferences(context).also { instance = it }
      }
  }
}
