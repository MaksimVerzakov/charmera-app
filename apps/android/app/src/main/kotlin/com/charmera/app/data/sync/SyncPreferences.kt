package com.charmera.app.data.sync

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SyncSettings(
  /** Why the last sync did not save everything, until the next sync. */
  val syncProblem: String? = null,
  /** What the last complete sync saved. Forgotten when the app restarts, because that syncs again. */
  val syncSummary: String? = null,
  /** False once the user has dismissed the result on the main screen. */
  val showResult: Boolean = false,
)

class SyncPreferences private constructor(
  context: Context,
) {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val _settings = MutableStateFlow(
    SyncSettings(
      syncProblem = prefs.getString(KEY_SYNC_PROBLEM, null),
      showResult = prefs.getBoolean(KEY_SHOW_RESULT, true),
    ),
  )
  val settings: StateFlow<SyncSettings> = _settings.asStateFlow()

  private val _photoAccessAnswered = MutableStateFlow(prefs.getBoolean(KEY_PHOTO_ACCESS_ANSWERED, false))

  /**
   * True once the user has answered the request for photo access, either way. Kept here because Android
   * leaves this file out of backups: a restored answer would come without the access itself.
   */
  val photoAccessAnswered: StateFlow<Boolean> = _photoAccessAnswered.asStateFlow()

  fun setPhotoAccessAnswered() {
    prefs.edit().putBoolean(KEY_PHOTO_ACCESS_ANSWERED, true).apply()
    _photoAccessAnswered.value = true
  }

  /** Forgets the last result, so that a sync the system stops is never shown as complete. */
  fun startSync() = save(SyncSettings())

  fun setSyncProblem(problem: String) = save(SyncSettings(syncProblem = problem, showResult = true))

  fun setSyncComplete(summary: String) = save(SyncSettings(syncSummary = summary, showResult = true))

  fun dismissResult() = save(_settings.value.copy(showResult = false))

  private fun save(settings: SyncSettings) {
    prefs.edit()
      .putString(KEY_SYNC_PROBLEM, settings.syncProblem)
      .putBoolean(KEY_SHOW_RESULT, settings.showResult)
      .apply()
    _settings.value = settings
  }

  companion object {
    private const val PREFS_NAME = "charmera_sync_prefs"
    private const val KEY_SYNC_PROBLEM = "sync_problem"
    private const val KEY_SHOW_RESULT = "show_result"
    private const val KEY_PHOTO_ACCESS_ANSWERED = "photo_access_answered"

    @Volatile
    private var instance: SyncPreferences? = null

    fun getInstance(context: Context): SyncPreferences =
      instance ?: synchronized(this) {
        instance ?: SyncPreferences(context).also { instance = it }
      }
  }
}
