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
import com.charmera.app.data.usb.CameraCleanupPlan
import com.charmera.app.data.usb.CharmeraUsbMonitor
import com.charmera.app.data.usb.UsbConnectionState
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.app.data.worker.CharmeraAutoSyncWorker
import com.charmera.app.ui.components.GalleryTab
import com.charmera.core.model.MediaType
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface CameraCleanupUiState {
  data object Idle : CameraCleanupUiState
  data object Scanning : CameraCleanupUiState
  data class ConfirmReady(val plan: CameraCleanupPlan) : CameraCleanupUiState
  data class Cleaning(
    val done: Int,
    val total: Int,
    val currentFileName: String,
  ) : CameraCleanupUiState
  data class Completed(val message: String) : CameraCleanupUiState
  data class Error(val message: String) : CameraCleanupUiState
}

data class PhoneGalleryUiState(
  val usbState: UsbConnectionState = UsbConnectionState.Disconnected,
  val isCameraMounted: Boolean = false,
  val isMountingCamera: Boolean = false,
  val cameraLabel: String? = null,
  val isLoadingGallery: Boolean = true,
  val allMedia: List<PhoneMediaItem> = emptyList(),
  val selectedIds: Set<String> = emptySet(),
  val cleanupState: CameraCleanupUiState = CameraCleanupUiState.Idle,
  val statusBannerMessage: String? = null,
  val errorMessage: String? = null,
) {
  val isSelectionMode: Boolean
    get() = selectedIds.isNotEmpty()

  val selectedItems: List<PhoneMediaItem>
    get() = if (selectedIds.isEmpty()) emptyList() else allMedia.filter { it.id in selectedIds }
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

  fun toggleSelection(itemId: String) {
    _uiState.update { state ->
      val next = if (itemId in state.selectedIds) {
        state.selectedIds - itemId
      } else {
        state.selectedIds + itemId
      }
      state.copy(selectedIds = next)
    }
  }

  fun selectAllForTab(tab: GalleryTab) {
    _uiState.update { state ->
      val ids = when (tab) {
        GalleryTab.Photos -> state.photos.map { it.id }.toSet()
        GalleryTab.Videos -> state.videos.map { it.id }.toSet()
      }
      state.copy(selectedIds = ids)
    }
  }

  fun clearSelection() {
    _uiState.update { it.copy(selectedIds = emptySet()) }
  }

  fun prepareCleanup() {
    if (_uiState.value.cleanupState is CameraCleanupUiState.Scanning ||
      _uiState.value.cleanupState is CameraCleanupUiState.Cleaning
    ) {
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(cleanupState = CameraCleanupUiState.Scanning) }
      val syncedFingerprints = syncLedger.getSyncedLedgerMap().keys
      val planResult = usbSession.planSyncedCleanup(syncedFingerprints)
      planResult.fold(
        onSuccess = { plan ->
          if (plan.syncedItems.isEmpty()) {
            val unsyncedNote = if (plan.unsyncedCount > 0) {
              " ${plan.unsyncedCount} unsynced file(s) kept safe."
            } else {
              ""
            }
            _uiState.update {
              it.copy(
                cleanupState = CameraCleanupUiState.Completed(
                  "No already-synced files to remove on Charmera.$unsyncedNote",
                ),
              )
            }
          } else {
            _uiState.update { it.copy(cleanupState = CameraCleanupUiState.ConfirmReady(plan)) }
          }
        },
        onFailure = { err ->
          _uiState.update {
            it.copy(
              cleanupState = CameraCleanupUiState.Error(
                err.message ?: "Unable to inspect Charmera files for cleanup.",
              ),
            )
          }
        },
      )
    }
  }

  fun confirmCleanup() {
    val confirmState = _uiState.value.cleanupState as? CameraCleanupUiState.ConfirmReady ?: return
    val itemsToDelete = confirmState.plan.syncedItems
    if (itemsToDelete.isEmpty()) {
      dismissCleanup()
      return
    }
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          cleanupState = CameraCleanupUiState.Cleaning(
            done = 0,
            total = itemsToDelete.size,
            currentFileName = itemsToDelete.first().displayName,
          ),
        )
      }
      val execResult = usbSession.executeSyncedCleanup(itemsToDelete) { done, total, name ->
        _uiState.update {
          it.copy(
            cleanupState = CameraCleanupUiState.Cleaning(
              done = done,
              total = total,
              currentFileName = name,
            ),
          )
        }
      }
      execResult.fold(
        onSuccess = { report ->
          val freedLabel = formatCleanupBytes(report.freedBytes)
          val failSuffix = if (report.failedCount > 0) " (${report.failedCount} failed)" else ""
          _uiState.update {
            it.copy(
              cleanupState = CameraCleanupUiState.Completed(
                "Removed ${report.deletedCount} synced file(s) ($freedLabel freed)$failSuffix. Phone gallery untouched.",
              ),
            )
          }
        },
        onFailure = { err ->
          _uiState.update {
            it.copy(
              cleanupState = CameraCleanupUiState.Error(
                err.message ?: "Cleanup interrupted. Keep Charmera connected and try again.",
              ),
            )
          }
        },
      )
    }
  }

  fun dismissCleanup() {
    _uiState.update { it.copy(cleanupState = CameraCleanupUiState.Idle) }
  }

  fun onMediaDeletedInApp(
    items: List<PhoneMediaItem>,
    alsoDeleteFromCharmera: Boolean,
  ) {
    if (items.isEmpty()) return
    viewModelScope.launch {
      for (item in items) {
        syncLedger.recordInAppDeletion(
          savedUri = item.contentUriString,
          displayName = item.displayName,
          type = item.type,
          capturedEpochMs = item.capturedEpochMs,
        )
        if (alsoDeleteFromCharmera) {
          syncLedger.enqueueCameraDelete(
            savedUri = item.contentUriString,
            displayName = item.displayName,
            type = item.type,
            capturedEpochMs = item.capturedEpochMs,
          )
        }
      }
      val deletedIds = items.mapTo(HashSet()) { it.id }
      _uiState.update { state ->
        state.copy(
          allMedia = state.allMedia.filterNot { it.id in deletedIds },
          selectedIds = state.selectedIds - deletedIds,
        )
      }
      refreshPhoneGallery()

      if (alsoDeleteFromCharmera) {
        if (usbSession.hasActiveSession) {
          val deletedOnCamera = drainPendingCameraDeletesInternal()
          val msg = if (deletedOnCamera > 0) {
            "Deleted from phone & Charmera ($deletedOnCamera removed from card)."
          } else {
            "Deleted from phone."
          }
          _uiState.update { it.copy(statusBannerMessage = msg) }
        } else {
          _uiState.update {
            it.copy(statusBannerMessage = "Deleted from phone · Queued to delete from Charmera on next connect.")
          }
        }
      }
    }
  }

  fun deleteMediaLegacy(
    items: List<PhoneMediaItem>,
    alsoDeleteFromCharmera: Boolean,
    onDeleted: () -> Unit,
  ) {
    if (items.isEmpty()) return
    viewModelScope.launch {
      val succeeded = items.filter { repository.deleteMediaLegacy(it.contentUriString) }
      if (succeeded.isNotEmpty()) {
        onMediaDeletedInApp(succeeded, alsoDeleteFromCharmera)
        onDeleted()
      } else {
        _uiState.update {
          it.copy(errorMessage = "Unable to delete selected media.")
        }
      }
    }
  }

  private suspend fun drainPendingCameraDeletesInternal(): Int {
    val pending = syncLedger.getPendingCameraDeletes()
    if (pending.isEmpty()) return 0
    val result = usbSession.executeTargetedDeletes(pending).getOrNull() ?: return 0
    if (result.completedTargetIds.isNotEmpty()) {
      syncLedger.removePendingCameraDeletes(result.completedTargetIds)
    }
    return result.deletedCount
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
                  cleanupState = CameraCleanupUiState.Idle,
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
          val queuedDeleted = drainPendingCameraDeletesInternal()
          _uiState.update {
            it.copy(
              isMountingCamera = false,
              isCameraMounted = true,
              cameraLabel = label,
              statusBannerMessage = if (queuedDeleted > 0) {
                "Removed $queuedDeleted queued item(s) from Charmera."
              } else {
                it.statusBannerMessage
              },
            )
          }
          // Automatically sync new photos and videos into Pictures/Charmera & Movies/Charmera on connect.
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

fun formatCleanupBytes(bytes: Long): String {
  val b = bytes.coerceAtLeast(0L)
  return when {
    b >= 1_000_000_000L -> String.format(Locale.US, "%.2f GB", b / 1_000_000_000.0)
    b >= 1_000_000L -> String.format(Locale.US, "%.1f MB", b / 1_000_000.0)
    b >= 1_000L -> String.format(Locale.US, "%.0f KB", b / 1_000.0)
    else -> "$b B"
  }
}
