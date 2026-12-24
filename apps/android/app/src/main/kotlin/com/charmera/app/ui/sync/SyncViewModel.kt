package com.charmera.app.ui.sync

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.charmera.app.data.sync.SyncPreferences
import com.charmera.app.data.worker.CharmeraAutoSyncWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class SyncUiState(
  val isRunning: Boolean = false,
  val progressText: String? = null,
  val progressFraction: Float? = null,
  /** Why the last sync did not save everything. Null while a sync is running. */
  val problem: String? = null,
  /** What the last complete sync saved. Null while a sync is running. */
  val summary: String? = null,
  /** Whether the main screen still shows the result of the last sync. */
  val showResult: Boolean = false,
)

class SyncViewModel(
  application: Application,
) : AndroidViewModel(application) {

  private val prefs = SyncPreferences.getInstance(application)
  private val workManager = WorkManager.getInstance(application)

  private val _uiState = MutableStateFlow(SyncUiState())
  val uiState: StateFlow<SyncUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      combine(
        prefs.settings,
        workManager.getWorkInfosForUniqueWorkFlow(CharmeraAutoSyncWorker.UNIQUE_WORK_NAME),
      ) { settings, workInfos ->
        val active = workInfos.firstOrNull { !it.state.isFinished }
        val running = active != null

        val progressText = active?.progress?.getString(CharmeraAutoSyncWorker.KEY_PROGRESS_TEXT)
          ?: if (running) "Checking for new items" else null
        val fraction = active?.progress?.keyValueMap?.get(CharmeraAutoSyncWorker.KEY_PROGRESS_FRACTION) as? Float

        SyncUiState(
          isRunning = running,
          progressText = progressText,
          progressFraction = fraction,
          problem = settings.syncProblem.takeIf { !running },
          summary = settings.syncSummary.takeIf { !running },
          showResult = settings.showResult && !running,
        )
      }.collect { state ->
        _uiState.value = state
      }
    }
  }

  fun startSyncNow() {
    CharmeraAutoSyncWorker.enqueue(getApplication())
  }

  fun cancelSync() {
    CharmeraAutoSyncWorker.cancel(getApplication())
    prefs.setSyncProblem("Sync stopped.")
  }

  fun dismissSyncResult() {
    prefs.dismissResult()
  }
}
