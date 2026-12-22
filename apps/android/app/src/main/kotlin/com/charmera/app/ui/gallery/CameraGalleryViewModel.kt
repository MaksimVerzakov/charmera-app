package com.charmera.app.ui.gallery

import android.app.Application
import android.hardware.usb.UsbDevice
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.charmera.app.data.db.SyncHistoryEntry
import com.charmera.app.data.db.SyncLedgerDatabase
import com.charmera.app.data.media.MediaStorePhotoImporter
import com.charmera.app.data.media.MediaStoreVideoImporter
import com.charmera.app.data.media.PhotoImportResult
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.VideoImportResult
import com.charmera.app.data.sync.OneWaySyncEngine
import com.charmera.app.data.sync.SyncPreferences
import com.charmera.app.data.usb.CharmeraUsbMonitor
import com.charmera.app.data.usb.UsbConnectionState
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.app.data.worker.CharmeraAutoSyncWorker
import com.charmera.core.date.BatchDateOffsetCalculator
import com.charmera.core.exif.JpegExifInspection
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaDateGroup
import com.charmera.core.model.MediaFilter
import com.charmera.core.model.MediaSourceKind
import com.charmera.core.model.MediaType
import com.charmera.core.scanner.CameraPathPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ImportProgress(
  val completed: Int,
  val total: Int,
  val currentFileName: String,
  val isVideoTranscode: Boolean = false,
  val itemPercent: Int? = null,
)

data class CameraGalleryUiState(
  val usbState: UsbConnectionState = UsbConnectionState.Disconnected,
  val activeSource: MediaSourceKind? = null,
  val connectedFolderLabel: String? = null,
  val isScanning: Boolean = false,
  val importProgress: ImportProgress? = null,
  val errorMessage: String? = null,
  val allItems: List<CameraMediaItem> = emptyList(),
  val selectedFilter: MediaFilter = MediaFilter.All,
  val selectedIds: Set<String> = emptySet(),
  val inspectedItem: CameraMediaItem? = null,
  val inspectedExif: JpegExifInspection? = null,
  val statusBannerMessage: String? = null,
) {
  val filteredItems: List<CameraMediaItem>
    get() = CameraPathPolicy.filterItems(allItems, selectedFilter)

  val dateGroups: List<MediaDateGroup>
    get() = CameraPathPolicy.groupChronologically(filteredItems)

  val photoCount: Int
    get() = allItems.count { it.type == MediaType.Photo }

  val videoCount: Int
    get() = allItems.count { it.type == MediaType.Video }

  val isSelectionMode: Boolean
    get() = selectedIds.isNotEmpty()

  val isImporting: Boolean
    get() = importProgress != null
}

class CameraGalleryViewModel(
  application: Application,
) : AndroidViewModel(application) {

  private val usbMonitor = CharmeraUsbMonitor(application)
  private val usbSession = UsbMassStorageSessionManager.getInstance(application)
  private val photoImporter = MediaStorePhotoImporter(application)
  private val videoImporter = MediaStoreVideoImporter(application)
  private val syncLedger = SyncLedgerDatabase.getInstance(application)
  private val syncPrefs = SyncPreferences.getInstance(application)
  private val syncEngine = OneWaySyncEngine(application)
  val thumbnailLoader = ThumbnailLoader(application)

  private val _uiState = MutableStateFlow(CameraGalleryUiState())
  val uiState: StateFlow<CameraGalleryUiState> = _uiState.asStateFlow()

  private val autoPromptedDeviceIds = mutableSetOf<Int>()

  init {
    usbMonitor.start()
    viewModelScope.launch {
      usbMonitor.state.collect { usb ->
        _uiState.update { it.copy(usbState = usb) }
        when (usb) {
          is UsbConnectionState.Attached -> {
            if (usb.hasPermission) {
              if (!usbSession.isMountedFor(usb.device.deviceId) && !_uiState.value.isScanning) {
                mountUsbCamera(usb.device, triggerAutoSyncIfEnabled = true)
              }
            } else if (autoPromptedDeviceIds.add(usb.device.deviceId)) {
              // Automatically request Android USB Host permission once on attach (no folder picker)
              usbMonitor.requestPermission(usb.device)
            }
          }
          UsbConnectionState.Disconnected -> {
            autoPromptedDeviceIds.clear()
            if (_uiState.value.activeSource == MediaSourceKind.UsbMassStorage) {
              usbSession.disconnect()
              _uiState.update {
                it.copy(
                  activeSource = null,
                  connectedFolderLabel = null,
                  allItems = emptyList(),
                  selectedIds = emptySet(),
                  inspectedItem = null,
                  inspectedExif = null,
                )
              }
            }
          }
        }
      }
    }
    viewModelScope.launch {
      syncLedger.history.collect {
        hydrateSyncedBadgesFromLedger()
      }
    }
  }

  fun connectCamera() {
    usbMonitor.refresh()
    val usb = usbMonitor.state.value
    if (usb is UsbConnectionState.Attached) {
      if (usb.hasPermission) {
        mountUsbCamera(usb.device, triggerAutoSyncIfEnabled = true)
      } else {
        usbMonitor.requestPermission(usb.device)
      }
    } else {
      _uiState.update {
        it.copy(statusBannerMessage = "No USB camera detected. Plug your Charmera into USB-C.")
      }
    }
  }

  fun refreshCurrentSource() {
    usbMonitor.refresh()
    val usb = usbMonitor.state.value
    if (usb is UsbConnectionState.Attached) {
      if (usb.hasPermission) {
        mountUsbCamera(usb.device, triggerAutoSyncIfEnabled = false)
      } else {
        usbMonitor.requestPermission(usb.device)
      }
    }
  }

  fun disconnectSource() {
    usbSession.disconnect()
    _uiState.update {
      it.copy(
        activeSource = null,
        connectedFolderLabel = null,
        allItems = emptyList(),
        selectedIds = emptySet(),
        inspectedItem = null,
        inspectedExif = null,
        errorMessage = null,
        statusBannerMessage = null,
      )
    }
  }

  fun selectFilter(filter: MediaFilter) {
    _uiState.update { it.copy(selectedFilter = filter) }
  }

  fun toggleItemSelection(itemId: String) {
    _uiState.update { state ->
      val next = if (itemId in state.selectedIds) {
        state.selectedIds - itemId
      } else {
        state.selectedIds + itemId
      }
      state.copy(selectedIds = next, statusBannerMessage = null)
    }
  }

  fun selectAllVisible() {
    _uiState.update { state ->
      val visibleIds = state.filteredItems.map { it.id }.toSet()
      state.copy(selectedIds = visibleIds, statusBannerMessage = null)
    }
  }

  fun clearSelection() {
    _uiState.update { it.copy(selectedIds = emptySet(), statusBannerMessage = null) }
  }

  fun inspectItem(item: CameraMediaItem?) {
    _uiState.update { it.copy(inspectedItem = item, inspectedExif = null) }
    if (item != null && item.type == MediaType.Photo) {
      viewModelScope.launch {
        val inspection = photoImporter.inspectPhoto(item)
        _uiState.update { state ->
          if (state.inspectedItem?.id == item.id) {
            state.copy(inspectedExif = inspection)
          } else {
            state
          }
        }
      }
    }
  }

  fun saveSingleItem(item: CameraMediaItem) {
    saveItems(listOf(item))
  }

  fun saveSelectedItems() {
    val state = _uiState.value
    val chosen = state.allItems.filter { it.id in state.selectedIds }
    saveItems(chosen)
  }

  fun saveSelectedItemsWithOffset(offsetMillis: Long) {
    val state = _uiState.value
    val chosen = state.allItems.filter { it.id in state.selectedIds }
    saveItems(chosen, offsetMillis = offsetMillis)
  }

  private fun saveItems(
    items: List<CameraMediaItem>,
    offsetMillis: Long = 0L,
  ) {
    if (items.isEmpty() || _uiState.value.isImporting) return

    viewModelScope.launch {
      val savedIds = mutableSetOf<String>()
      var savedPhotoCount = 0
      var savedVideoCount = 0
      var repairedDateCount = 0
      val failures = mutableListOf<String>()

      items.forEachIndexed { idx, item ->
        val isVideo = item.type == MediaType.Video
        val overrideMs = if (offsetMillis != 0L) {
          BatchDateOffsetCalculator.applyOffset(item.lastModifiedEpochMs, offsetMillis)
        } else {
          null
        }
        _uiState.update {
          it.copy(
            importProgress = ImportProgress(
              completed = idx,
              total = items.size,
              currentFileName = item.displayName,
              isVideoTranscode = isVideo,
              itemPercent = if (isVideo) 0 else null,
            ),
            errorMessage = null,
            statusBannerMessage = null,
          )
        }

        if (isVideo) {
          when (
            val result = videoImporter.importVideo(
              item = item,
              overrideShotEpochMs = overrideMs,
            ) { frac ->
              val pct = (frac * 100f).toInt().coerceIn(0, 100)
              _uiState.update { st ->
                st.copy(
                  importProgress = st.importProgress?.copy(itemPercent = pct),
                )
              }
            }
          ) {
            is VideoImportResult.Saved -> {
              savedIds += item.id
              savedVideoCount++
              syncEngine.computeFingerprint(item)?.let { fp ->
                syncLedger.recordSynced(
                  SyncHistoryEntry(
                    fingerprint = fp,
                    displayName = result.outputFileName,
                    relativePath = item.relativePath,
                    type = MediaType.Video,
                    sizeBytes = item.sizeBytes,
                    shotEpochMs = result.resolvedDate.epochMillis,
                    syncedEpochMs = System.currentTimeMillis(),
                    savedUri = result.savedUri,
                  ),
                )
              }
            }
            is VideoImportResult.Failed -> {
              failures += "${item.displayName}: ${result.reason}"
            }
          }
        } else {
          when (
            val result = photoImporter.importPhoto(
              item = item,
              overrideShotEpochMs = overrideMs,
            )
          ) {
            is PhotoImportResult.Saved -> {
              savedIds += item.id
              savedPhotoCount++
              if (result.inspection.needsRepair) repairedDateCount++
              syncEngine.computeFingerprint(item)?.let { fp ->
                syncLedger.recordSynced(
                  SyncHistoryEntry(
                    fingerprint = fp,
                    displayName = item.displayName,
                    relativePath = item.relativePath,
                    type = MediaType.Photo,
                    sizeBytes = item.sizeBytes,
                    shotEpochMs = result.inspection.resolvedDate.epochMillis,
                    syncedEpochMs = System.currentTimeMillis(),
                    savedUri = result.savedUri,
                  ),
                )
              }
            }
            is PhotoImportResult.Failed -> {
              failures += "${item.displayName}: ${result.reason}"
            }
          }
        }
      }

      val summaryParts = buildList {
        if (savedPhotoCount > 0) {
          val repairedSuffix = if (repairedDateCount > 0) " ($repairedDateCount EXIF repaired)" else ""
          add("Saved $savedPhotoCount photo(s) to DCIM/Charmera$repairedSuffix")
        }
        if (savedVideoCount > 0) {
          add("Saved $savedVideoCount MP4 video(s) to DCIM/Charmera")
        }
        if (offsetMillis != 0L && (savedPhotoCount > 0 || savedVideoCount > 0)) {
          add("Date offset ${BatchDateOffsetCalculator.formatOffsetSummary(offsetMillis)}")
        }
      }

      _uiState.update { state ->
        state.copy(
          importProgress = null,
          selectedIds = emptySet(),
          allItems = state.allItems.map { item ->
            if (item.id in savedIds) item.copy(isSynced = true) else item
          },
          statusBannerMessage = summaryParts.joinToString(" · ").ifBlank { null },
          errorMessage = failures.firstOrNull(),
        )
      }
    }
  }

  fun dismissBanner() {
    _uiState.update { it.copy(statusBannerMessage = null, errorMessage = null) }
  }

  private fun mountUsbCamera(
    device: UsbDevice,
    triggerAutoSyncIfEnabled: Boolean,
  ) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isScanning = true,
          errorMessage = null,
          selectedIds = emptySet(),
          statusBannerMessage = null,
        )
      }

      val result = usbSession.mountAndScanReadOnly(device)
      result.fold(
        onSuccess = { (label, items) ->
          val annotated = annotateSynced(items)
          _uiState.update {
            it.copy(
              isScanning = false,
              activeSource = MediaSourceKind.UsbMassStorage,
              connectedFolderLabel = label,
              allItems = annotated,
            )
          }
          if (triggerAutoSyncIfEnabled && syncPrefs.settings.value.autoSyncOnConnect && annotated.any { !it.isSynced }) {
            CharmeraAutoSyncWorker.enqueue(getApplication())
            _uiState.update {
              it.copy(statusBannerMessage = "Auto-Sync started in background.")
            }
          }
        },
        onFailure = { err ->
          _uiState.update {
            it.copy(
              isScanning = false,
              errorMessage = err.message ?: "Unable to read Charmera storage over USB.",
            )
          }
        },
      )
    }
  }

  private suspend fun annotateSynced(items: List<CameraMediaItem>): List<CameraMediaItem> {
    val keys = syncLedger.getSyncedRelativePathsAndSizes()
    return items.map { item ->
      val key = "${item.relativePath}|${item.sizeBytes}"
      if (key in keys) item.copy(isSynced = true) else item
    }
  }

  private suspend fun hydrateSyncedBadgesFromLedger() {
    val current = _uiState.value.allItems
    if (current.isEmpty()) return
    val updated = annotateSynced(current)
    _uiState.update { it.copy(allItems = updated) }
  }

  override fun onCleared() {
    usbMonitor.stop()
    super.onCleared()
  }
}
