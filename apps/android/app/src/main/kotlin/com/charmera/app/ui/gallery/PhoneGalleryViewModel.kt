package com.charmera.app.ui.gallery

import android.app.Application
import android.hardware.usb.UsbDevice
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.charmera.app.data.db.SyncLedgerDatabase
import com.charmera.app.data.media.PhoneGalleryRepository
import com.charmera.app.data.media.PhoneMediaDateGroup
import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.usb.CharmeraUsbMonitor
import com.charmera.app.data.usb.UsbConnectionState
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.app.data.worker.CharmeraAutoSyncWorker
import com.charmera.core.model.MediaType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PhoneGalleryUiState(
  val usbState: UsbConnectionState = UsbConnectionState.Disconnected,
  val isCameraMounted: Boolean = false,
  val isMountingCamera: Boolean = false,
  val cameraLabel: String? = null,
  val isLoadingGallery: Boolean = true,
  val allMedia: List<PhoneMediaItem> = emptyList(),
  val statusBannerMessage: String? = null,
  val errorMessage: String? = null,
) {
  val isDeviceConnected: Boolean
    get() = isCameraMounted || usbState is UsbConnectionState.Attached

  val photos: List<PhoneMediaItem>
    get() = allMedia.filter { it.type == MediaType.Photo }

  val videos: List<PhoneMediaItem>
    get() = allMedia.filter { it.type == MediaType.Video }

  val photoDateGroups: List<PhoneMediaDateGroup>
    get() = PhoneMediaGrouper.groupChronologically(photos)

  val videoDateGroups: List<PhoneMediaDateGroup>
    get() = PhoneMediaGrouper.groupChronologically(videos)
}

class PhoneGalleryViewModel(
  application: Application,
) : AndroidViewModel(application) {

  private val repository = PhoneGalleryRepository(application)
  private val usbMonitor = CharmeraUsbMonitor(application)
  private val usbSession = UsbMassStorageSessionManager.getInstance(application)
  private val syncLedger = SyncLedgerDatabase.getInstance(application)
  val thumbnailLoader = ThumbnailLoader(application)

  private val _uiState = MutableStateFlow(PhoneGalleryUiState())
  val uiState: StateFlow<PhoneGalleryUiState> = _uiState.asStateFlow()

  private val autoPromptedDeviceIds = mutableSetOf<Int>()

  init {
    refreshPhoneGallery()
    observePhoneFolderChanges()
    observeSyncLedgerUpdates()
    observeUsbConnection()
  }

  fun refreshPhoneGallery() {
    viewModelScope.launch {
      val media = repository.loadFolderMedia()
      _uiState.update {
        it.copy(
          isLoadingGallery = false,
          allMedia = media,
        )
      }
    }
  }

  fun connectCamera() {
    usbMonitor.refresh()
    val usb = usbMonitor.state.value
    if (usb is UsbConnectionState.Attached) {
      if (usb.hasPermission) {
        mountAndAutoSync(usb.device)
      } else {
        usbMonitor.requestPermission(usb.device)
      }
    } else {
      _uiState.update {
        it.copy(
          statusBannerMessage = "Plug your Charmera into USB-C to start syncing automatically.",
          errorMessage = null,
        )
      }
    }
  }

  fun dismissBanner() {
    _uiState.update { it.copy(statusBannerMessage = null, errorMessage = null) }
  }

  fun onMediaDeletedInApp(item: PhoneMediaItem) {
    viewModelScope.launch {
      syncLedger.recordInAppDeletion(
        savedUri = item.contentUriString,
        displayName = item.displayName,
        type = item.type,
        capturedEpochMs = item.capturedEpochMs,
      )
      _uiState.update { state ->
        state.copy(allMedia = state.allMedia.filterNot { it.id == item.id })
      }
      refreshPhoneGallery()
    }
  }

  fun deleteMediaLegacy(
    item: PhoneMediaItem,
    onDeleted: () -> Unit,
  ) {
    viewModelScope.launch {
      val deleted = repository.deleteMediaLegacy(item.contentUriString)
      if (deleted) {
        onMediaDeletedInApp(item)
        onDeleted()
      } else {
        _uiState.update {
          it.copy(errorMessage = "Unable to delete ${item.displayName}.")
        }
      }
    }
  }

  private fun observePhoneFolderChanges() {
    viewModelScope.launch {
      repository.observeMediaChanges().collect {
        val media = repository.loadFolderMedia()
        _uiState.update {
          it.copy(
            isLoadingGallery = false,
            allMedia = media,
          )
        }
      }
    }
  }

  private fun observeSyncLedgerUpdates() {
    viewModelScope.launch {
      syncLedger.history.collect {
        val media = repository.loadFolderMedia()
        _uiState.update {
          it.copy(
            isLoadingGallery = false,
            allMedia = media,
          )
        }
      }
    }
  }

  private fun observeUsbConnection() {
    usbMonitor.start()
    viewModelScope.launch {
      usbMonitor.state.collect { usb ->
        _uiState.update { it.copy(usbState = usb) }
        when (usb) {
          is UsbConnectionState.Attached -> {
            if (usb.hasPermission) {
              if (!usbSession.isMountedFor(usb.device.deviceId) && !_uiState.value.isMountingCamera) {
                mountAndAutoSync(usb.device)
              }
            } else if (autoPromptedDeviceIds.add(usb.device.deviceId)) {
              usbMonitor.requestPermission(usb.device)
            }
          }
          UsbConnectionState.Disconnected -> {
            autoPromptedDeviceIds.clear()
            if (_uiState.value.isCameraMounted || usbSession.hasActiveSession) {
              usbSession.disconnect()
              _uiState.update {
                it.copy(
                  isCameraMounted = false,
                  isMountingCamera = false,
                  cameraLabel = null,
                )
              }
            }
          }
        }
      }
    }
  }

  private fun mountAndAutoSync(device: UsbDevice) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isMountingCamera = true,
          errorMessage = null,
          statusBannerMessage = null,
        )
      }
      val result = usbSession.mountAndScanReadOnly(device)
      result.fold(
        onSuccess = { (label, _) ->
          _uiState.update {
            it.copy(
              isMountingCamera = false,
              isCameraMounted = true,
              cameraLabel = label,
            )
          }
          // Automatically sync new photos and videos into DCIM/Charmera immediately on connect.
          CharmeraAutoSyncWorker.enqueue(getApplication())
        },
        onFailure = { err ->
          _uiState.update {
            it.copy(
              isMountingCamera = false,
              isCameraMounted = false,
              errorMessage = err.message ?: "Unable to read Charmera over USB.",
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
