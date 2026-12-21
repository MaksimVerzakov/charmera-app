package com.charmera.app.ui.gallery

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.charmera.app.data.demo.DemoRollRepository
import com.charmera.app.data.media.MediaStorePhotoImporter
import com.charmera.app.data.media.PhotoImportResult
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.usb.CharmeraUsbMonitor
import com.charmera.app.data.usb.SafCameraRepository
import com.charmera.app.data.usb.UsbConnectionState
import com.charmera.app.ui.components.TickerTone
import com.charmera.core.exif.JpegExifInspection
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaDateGroup
import com.charmera.core.model.MediaFilter
import com.charmera.core.model.MediaSourceKind
import com.charmera.core.model.MediaType
import com.charmera.core.scanner.CameraPathPolicy
import com.charmera.core.usb.UsbDeviceMatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ImportProgress(
  val completed: Int,
  val total: Int,
  val currentFileName: String,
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

  val tickerMessage: String
    get() = when {
      importProgress != null ->
        "SAVING ${importProgress.completed + 1}/${importProgress.total} · REPAIRING EXIF (${importProgress.currentFileName})"
      isScanning -> "SCANNING CHARMERA VOLUME · READ-ONLY..."
      activeSource == MediaSourceKind.SafCameraVolume ->
        "CHARMERA CONNECTED · $photoCount PHOTOS · $videoCount VIDEOS · READ-ONLY"
      activeSource == MediaSourceKind.DemoRoll ->
        "DEMO ROLL ACTIVE · $photoCount PHOTOS · $videoCount VIDEOS · SIMULATED CARD"
      usbState is UsbConnectionState.Attached -> {
        val label = if (usbState.match == UsbDeviceMatch.KodakCharmera) {
          "CHARMERA DETECTED (${usbState.vidPidLabel})"
        } else {
          "USB STORAGE DETECTED (${usbState.vidPidLabel})"
        }
        "$label · SELECT CAMERA FOLDER"
      }
      else -> "CHARMERA STANDBY · PLUG IN USB-C · READ-ONLY MODE"
    }

  val tickerTone: TickerTone
    get() = when {
      importProgress != null || isScanning -> TickerTone.Syncing
      activeSource != null -> TickerTone.Connected
      usbState is UsbConnectionState.Attached -> TickerTone.Warning
      else -> TickerTone.Disconnected
    }
}

class CameraGalleryViewModel(
  application: Application,
) : AndroidViewModel(application) {

  private val usbMonitor = CharmeraUsbMonitor(application)
  private val safRepository = SafCameraRepository(application)
  private val demoRepository = DemoRollRepository(application)
  private val photoImporter = MediaStorePhotoImporter(application)
  val thumbnailLoader = ThumbnailLoader(application)

  private val _uiState = MutableStateFlow(CameraGalleryUiState())
  val uiState: StateFlow<CameraGalleryUiState> = _uiState.asStateFlow()

  init {
    usbMonitor.start()
    viewModelScope.launch {
      usbMonitor.state.collect { usb ->
        _uiState.update { it.copy(usbState = usb) }
        if (usb is UsbConnectionState.Attached && _uiState.value.activeSource == null) {
          tryRestorePersistedFolder()
        }
      }
    }
    tryRestorePersistedFolder()
  }

  fun onFolderSelected(treeUri: Uri) {
    safRepository.persistReadOnlyTreeUri(treeUri)
    scanSafFolder(treeUri)
  }

  fun refreshCurrentSource() {
    when (_uiState.value.activeSource) {
      MediaSourceKind.SafCameraVolume -> {
        val persisted = safRepository.getPersistedTreeUri()
        if (persisted != null) scanSafFolder(persisted)
      }
      MediaSourceKind.DemoRoll -> openDemoRoll()
      null -> {
        usbMonitor.refresh()
        tryRestorePersistedFolder()
      }
    }
  }

  fun openDemoRoll() {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isScanning = true,
          errorMessage = null,
          selectedIds = emptySet(),
          statusBannerMessage = null,
        )
      }
      val items = demoRepository.loadOrCreateDemoRoll()
      _uiState.update {
        it.copy(
          isScanning = false,
          activeSource = MediaSourceKind.DemoRoll,
          connectedFolderLabel = "Demo Charmera Card (/DCIM)",
          allItems = items,
        )
      }
    }
  }

  fun disconnectSource() {
    safRepository.clearPersistedTreeUri()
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

  private fun saveItems(items: List<CameraMediaItem>) {
    if (items.isEmpty() || _uiState.value.isImporting) return

    val photos = items.filter { it.type == MediaType.Photo }
    val videos = items.filter { it.type == MediaType.Video }

    if (photos.isEmpty()) {
      _uiState.update {
        it.copy(
          selectedIds = emptySet(),
          statusBannerMessage = "${videos.size} AVI video(s) selected — hardware AVI→MP4 transcoding arrives in Milestone 6.",
        )
      }
      return
    }

    viewModelScope.launch {
      val savedIds = mutableSetOf<String>()
      var repairedDateCount = 0
      val failures = mutableListOf<String>()

      photos.forEachIndexed { idx, photo ->
        _uiState.update {
          it.copy(
            importProgress = ImportProgress(
              completed = idx,
              total = photos.size,
              currentFileName = photo.displayName,
            ),
            errorMessage = null,
            statusBannerMessage = null,
          )
        }
        when (val result = photoImporter.importPhoto(photo)) {
          is PhotoImportResult.Saved -> {
            savedIds += photo.id
            if (result.inspection.needsRepair) repairedDateCount++
          }
          is PhotoImportResult.Failed -> {
            failures += "${photo.displayName}: ${result.reason}"
          }
        }
      }

      val summary = buildString {
        if (savedIds.isNotEmpty()) {
          append("Saved ${savedIds.size} photo(s) to Pictures/Charmera")
          if (repairedDateCount > 0) {
            append(" · $repairedDateCount EXIF repaired")
          }
        }
        if (videos.isNotEmpty()) {
          if (isNotEmpty()) append(" · ")
          append("${videos.size} AVI clip(s) queued for M6 MP4 transcoder")
        }
      }.ifBlank { null }

      _uiState.update { state ->
        state.copy(
          importProgress = null,
          selectedIds = emptySet(),
          allItems = state.allItems.map { item ->
            if (item.id in savedIds) item.copy(isSynced = true) else item
          },
          statusBannerMessage = summary,
          errorMessage = failures.firstOrNull(),
        )
      }
    }
  }

  fun dismissBanner() {
    _uiState.update { it.copy(statusBannerMessage = null, errorMessage = null) }
  }

  private fun tryRestorePersistedFolder() {
    val persisted = safRepository.getPersistedTreeUri() ?: return
    scanSafFolder(persisted)
  }

  private fun scanSafFolder(treeUri: Uri) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isScanning = true,
          errorMessage = null,
          selectedIds = emptySet(),
          statusBannerMessage = null,
        )
      }
      val result = safRepository.scanTreeReadOnly(treeUri)
      result.fold(
        onSuccess = { items ->
          _uiState.update {
            it.copy(
              isScanning = false,
              activeSource = MediaSourceKind.SafCameraVolume,
              connectedFolderLabel = treeUri.lastPathSegment ?: "USB Camera Volume",
              allItems = items,
            )
          }
        },
        onFailure = { err ->
          _uiState.update {
            it.copy(
              isScanning = false,
              errorMessage = err.message ?: "Failed to scan camera storage.",
            )
          }
        },
      )
    }
  }

  override fun onCleared() {
    usbMonitor.stop()
    super.onCleared()
  }
}
