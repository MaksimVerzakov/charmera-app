package com.charmera.app.ui.gallery

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.charmera.app.data.demo.DemoRollRepository
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.usb.CharmeraUsbMonitor
import com.charmera.app.data.usb.SafCameraRepository
import com.charmera.app.data.usb.UsbConnectionState
import com.charmera.app.domain.model.CameraMediaItem
import com.charmera.app.domain.model.MediaDateGroup
import com.charmera.app.domain.model.MediaFilter
import com.charmera.app.domain.model.MediaSourceKind
import com.charmera.app.domain.model.MediaType
import com.charmera.app.domain.scanner.CameraPathPolicy
import com.charmera.app.domain.usb.UsbDeviceMatch
import com.charmera.app.ui.components.TickerTone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CameraGalleryUiState(
  val usbState: UsbConnectionState = UsbConnectionState.Disconnected,
  val activeSource: MediaSourceKind? = null,
  val connectedFolderLabel: String? = null,
  val isScanning: Boolean = false,
  val errorMessage: String? = null,
  val allItems: List<CameraMediaItem> = emptyList(),
  val selectedFilter: MediaFilter = MediaFilter.All,
  val selectedIds: Set<String> = emptySet(),
  val inspectedItem: CameraMediaItem? = null,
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

  val tickerMessage: String
    get() = when {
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
      isScanning -> TickerTone.Syncing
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
    _uiState.update { it.copy(inspectedItem = item) }
  }

  fun notifyImportQueuedPreview(count: Int) {
    _uiState.update {
      it.copy(
        statusBannerMessage = "$count item(s) ready — Lossless EXIF photo import & AVI→MP4 saving arrive in Milestones 4 & 6.",
      )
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
