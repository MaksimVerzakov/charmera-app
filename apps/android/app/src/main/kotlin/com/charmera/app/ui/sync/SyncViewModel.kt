package com.charmera.app.ui.sync

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.charmera.app.data.db.SyncHistoryEntry
import com.charmera.app.data.db.SyncLedgerDatabase
import com.charmera.app.data.sync.SyncPreferences
import com.charmera.app.data.sync.SyncSettings
import com.charmera.app.data.usb.SafCameraRepository
import com.charmera.app.data.worker.CharmeraAutoSyncWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class SyncUiState(
  val settings: SyncSettings = SyncSettings(),
  val history: List<SyncHistoryEntry> = emptyList(),
  val isRunning: Boolean = false,
  val progressText: String? = null,
  val progressFraction: Float? = null,
  val lastWorkerError: String? = null,
  val hasPersistedCameraFolder: Boolean = false,
)

class SyncViewModel(
  application: Application,
) : AndroidViewModel(application) {

  private val ledger = SyncLedgerDatabase.getInstance(application)
  private val prefs = SyncPreferences.getInstance(application)
  private val safRepo = SafCameraRepository(application)
  private val workManager = WorkManager.getInstance(application)

  private val _uiState = MutableStateFlow(SyncUiState())
  val uiState: StateFlow<SyncUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      combine(
        prefs.settings,
        ledger.history,
        workManager.getWorkInfosForUniqueWorkFlow(CharmeraAutoSyncWorker.UNIQUE_WORK_NAME),
      ) { settings, history, workInfos ->
        val active = workInfos.firstOrNull { !it.state.isFinished }
        val latest = active ?: workInfos.firstOrNull()
        val running = active != null

        val progressText = active?.progress?.getString(CharmeraAutoSyncWorker.KEY_PROGRESS_TEXT)
          ?: if (running) "Preparing one-way sync..." else null
        val done = active?.progress?.getInt(CharmeraAutoSyncWorker.KEY_PROGRESS_DONE, 0) ?: 0
        val total = active?.progress?.getInt(CharmeraAutoSyncWorker.KEY_PROGRESS_TOTAL, 0) ?: 0
        val fraction = if (running && total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null

        val workerError = if (!running && latest?.state == WorkInfo.State.FAILED) {
          latest.outputData.getString(CharmeraAutoSyncWorker.KEY_SUMMARY) ?: "Sync did not complete."
        } else {
          null
        }

        SyncUiState(
          settings = settings,
          history = history,
          isRunning = running,
          progressText = progressText,
          progressFraction = fraction,
          lastWorkerError = workerError,
          hasPersistedCameraFolder = safRepo.getPersistedTreeUri() != null,
        )
      }.collect { state ->
        _uiState.value = state
      }
    }
  }

  fun setAutoSyncOnConnect(enabled: Boolean) {
    prefs.setAutoSyncOnConnect(enabled)
  }

  fun setSkipDeletedFromPhone(skip: Boolean) {
    prefs.setSkipDeletedFromPhone(skip)
  }

  fun startSyncNow(useDemoRoll: Boolean) {
    val treeUri = if (useDemoRoll) null else safRepo.getPersistedTreeUri()
    CharmeraAutoSyncWorker.enqueue(
      context = getApplication(),
      treeUri = treeUri,
      useDemoRoll = useDemoRoll,
    )
  }

  fun cancelSync() {
    CharmeraAutoSyncWorker.cancel(getApplication())
  }

  fun clearLedgerHistory() {
    viewModelScope.launch {
      ledger.clearLedgerHistoryOnly()
    }
  }
}
