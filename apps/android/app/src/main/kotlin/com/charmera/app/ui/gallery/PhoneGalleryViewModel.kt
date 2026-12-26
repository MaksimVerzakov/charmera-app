package com.charmera.app.ui.gallery

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.charmera.app.data.db.SyncLedgerDatabase
import com.charmera.app.data.media.PhoneGalleryRepository
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.PhotoRotator
import com.charmera.app.data.media.RotationResult
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.reloading
import com.charmera.app.data.sync.CameraCleanupPlan
import com.charmera.app.data.sync.CameraCleanupPlanner
import com.charmera.app.data.sync.MediaStorePhoneMediaLookup
import com.charmera.app.data.sync.SyncPreferences
import com.charmera.app.data.sync.hasCopyOf
import com.charmera.app.data.usb.CharmeraUsbMonitor
import com.charmera.app.data.usb.PluggedInCamera
import com.charmera.app.data.usb.UsbConnectionState
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.app.data.worker.CharmeraAutoSyncWorker
import com.charmera.app.ui.components.GalleryTab
import com.charmera.core.fat32.Fat32StorageStats
import com.charmera.core.model.MediaType
import java.util.Locale
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

/** True while clean up reads or changes the camera, when a sync has to wait. */
val CameraCleanupUiState.isBusy: Boolean
  get() = this is CameraCleanupUiState.Scanning || this is CameraCleanupUiState.Cleaning

/**
 * Pre-partitioned photo and video lists kept alongside [PhoneGalleryUiState.allMedia] so copying
 * unrelated state (selection, USB status, cleanup) preserves exact `List` references in O(1)
 * instead of re-filtering all media on every recomposition.
 */
class MediaPartition internal constructor(
  val all: List<PhoneMediaItem>,
  val photos: List<PhoneMediaItem>,
  val videos: List<PhoneMediaItem>,
) {
  companion object {
    val Empty = MediaPartition(emptyList(), emptyList(), emptyList())

    fun of(media: List<PhoneMediaItem>): MediaPartition {
      if (media.isEmpty()) return Empty
      val photos = ArrayList<PhoneMediaItem>(media.size)
      val videos = ArrayList<PhoneMediaItem>()
      for (item in media) {
        if (item.type == MediaType.Video) videos += item else photos += item
      }
      return MediaPartition(media, photos, videos)
    }
  }
}

data class PhoneGalleryUiState(
  val usbState: UsbConnectionState = UsbConnectionState.Disconnected,
  val isCameraMounted: Boolean = false,
  val isMountingCamera: Boolean = false,
  val cameraLabel: String? = null,
  val cameraStorageStats: Fat32StorageStats? = null,
  /** Why the plugged-in camera can't be read, until it is unplugged or read again. */
  val cameraProblem: String? = null,
  val isLoadingGallery: Boolean = true,
  val allMedia: List<PhoneMediaItem> = emptyList(),
  val selectedIds: Set<String> = emptySet(),
  val cleanupState: CameraCleanupUiState = CameraCleanupUiState.Idle,
  val errorMessage: String? = null,
  private val mediaCache: MediaPartition = MediaPartition.of(allMedia),
) {
  private val partition: MediaPartition
    get() = if (mediaCache.all === allMedia) mediaCache else MediaPartition.of(allMedia)

  val isSelectionMode: Boolean
    get() = selectedIds.isNotEmpty()

  val selectedItems: List<PhoneMediaItem>
    get() = if (selectedIds.isEmpty()) emptyList() else allMedia.filter { it.id in selectedIds }

  /** Nothing to show on either tab, so the main screen offers the camera picker and connection instead. */
  val isGalleryEmpty: Boolean
    get() = allMedia.isEmpty() && !isLoadingGallery

  val isDeviceConnected: Boolean
    get() = isCameraMounted || usbState is UsbConnectionState.Attached

  /** Plugged in, but the app can't read it yet. */
  val isUsbAttachedOnly: Boolean
    get() = !isCameraMounted && usbState is UsbConnectionState.Attached

  val photos: List<PhoneMediaItem>
    get() = partition.photos

  val videos: List<PhoneMediaItem>
    get() = partition.videos

  internal fun withMediaPartition(
    partition: MediaPartition,
    isLoadingGallery: Boolean = this.isLoadingGallery,
    selectedIds: Set<String> = this.selectedIds,
  ): PhoneGalleryUiState = copy(
    isLoadingGallery = isLoadingGallery,
    allMedia = partition.all,
    selectedIds = selectedIds,
    mediaCache = partition,
  )
}

class PhoneGalleryViewModel(
  application: Application,
) : AndroidViewModel(application) {

  private val repository = PhoneGalleryRepository(application)
  private val usbMonitor = CharmeraUsbMonitor(application)
  private val usbSession = UsbMassStorageSessionManager.getInstance()
  private val syncLedger = SyncLedgerDatabase.getInstance(application)
  private val syncPrefs = SyncPreferences.getInstance(application)
  private val phoneMedia = MediaStorePhoneMediaLookup(application)
  private val photoRotator = PhotoRotator(application)
  private val rotationLock = Mutex()
  val thumbnailLoader = ThumbnailLoader(application)

  private val _uiState = MutableStateFlow(PhoneGalleryUiState())
  val uiState: StateFlow<PhoneGalleryUiState> = _uiState.asStateFlow()

  /** Starts with one refresh, for the first load. */
  private val galleryRefreshes = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    .apply { tryEmit(Unit) }

  private val autoPromptedDeviceIds = mutableSetOf<Int>()

  init {
    observeGallery()
    observeUsbConnection()
    observeCameraSession()
  }

  fun refreshPhoneGallery() {
    galleryRefreshes.tryEmit(Unit)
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
    }
  }

  fun dismissBanner() {
    _uiState.update { it.copy(errorMessage = null) }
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
      val tabItems = when (tab) {
        GalleryTab.Photos -> state.photos
        GalleryTab.Videos -> state.videos
      }
      val ids = tabItems.mapTo(HashSet(tabItems.size)) { it.id }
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
      val planResult = usbSession.planCleanup(
        CameraCleanupPlanner(ledger = syncLedger.getSyncedLedgerMap(), phoneMedia = phoneMedia),
      )
      planResult.fold(
        onSuccess = { plan ->
          if (plan.allItems.isEmpty()) {
            _uiState.update {
              it.copy(
                cleanupState = CameraCleanupUiState.Completed("Charmera is already empty."),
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

  fun confirmCleanup(deleteAll: Boolean = false) {
    val confirmState = _uiState.value.cleanupState as? CameraCleanupUiState.ConfirmReady ?: return
    val itemsToDelete = if (deleteAll) confirmState.plan.allItems else confirmState.plan.syncedItems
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
      val phoneCopies = confirmState.plan.phoneCopies
      val execResult = usbSession.executeSyncedCleanup(
        itemsToDelete = itemsToDelete,
        mayDelete = { item -> deleteAll || phoneCopies[item.id]?.let(phoneMedia::hasCopyOf) == true },
      ) { done, total, name ->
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
      val updatedStats = usbSession.readStorageStats()
      execResult.fold(
        onSuccess = { report ->
          val freedLabel = formatCleanupBytes(report.freedBytes)
          val failSuffix = if (report.failedCount > 0) " (${report.failedCount} kept)" else ""
          _uiState.update {
            it.copy(
              cameraStorageStats = updatedStats ?: it.cameraStorageStats,
              cleanupState = CameraCleanupUiState.Completed(
                "Freed $freedLabel (${report.deletedCount} removed)$failSuffix.",
              ),
            )
          }
        },
        onFailure = { err ->
          _uiState.update {
            it.copy(
              cameraStorageStats = updatedStats ?: it.cameraStorageStats,
              cleanupState = CameraCleanupUiState.Error(
                err.message ?: "Cleanup interrupted. Try again.",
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
      recordAndApplyDeletion(items, alsoDeleteFromCharmera)
    }
  }

  /**
   * Tries direct silent deletion for app-owned MediaStore items first, avoiding a second Android
   * confirmation prompt whenever possible, and only delegates non-owned items to
   * [onNeedsSystemConsent] for `MediaStore.createDeleteRequest`.
   */
  fun deleteMedia(
    items: List<PhoneMediaItem>,
    alsoDeleteFromCharmera: Boolean,
    onDeleted: (List<PhoneMediaItem>) -> Unit,
    onNeedsSystemConsent: (List<PhoneMediaItem>) -> Unit,
  ) {
    if (items.isEmpty()) return
    viewModelScope.launch {
      val result = repository.tryDeleteOwnedMedia(items)
      if (result.deleted.isNotEmpty()) {
        // Deleting on the camera can take seconds, and the viewer shouldn't wait for that
        onDeleted(result.deleted)
        recordAndApplyDeletion(result.deleted, alsoDeleteFromCharmera)
      }
      if (result.needsSystemConsent.isNotEmpty()) {
        onNeedsSystemConsent(result.needsSystemConsent)
      }
    }
  }

  /** Turns a photo a quarter clockwise. Quick taps wait for each other, so none is lost. */
  fun rotatePhoto(item: PhoneMediaItem, onNeedsConsent: () -> Unit, onFailed: () -> Unit) {
    viewModelScope.launch {
      rotationLock.withLock {
        val uri = item.contentUriString
        when (photoRotator.rotateClockwise(uri, onTurned = { thumbnailLoader.reloadPhoto(uri) })) {
          RotationResult.Rotated -> Unit
          RotationResult.NeedsConsent -> onNeedsConsent()
          RotationResult.Failed -> onFailed()
        }
      }
    }
  }

  fun reportDeleteError() {
    _uiState.update { it.copy(errorMessage = "Unable to delete selected media.") }
  }

  private suspend fun recordAndApplyDeletion(
    items: List<PhoneMediaItem>,
    alsoDeleteFromCharmera: Boolean,
  ) {
    syncLedger.recordInAppDeletions(
      items = items.map { item ->
        SyncLedgerDatabase.DeletionInput(
          savedUri = item.contentUriString,
          displayName = item.displayName,
          type = item.type,
          capturedEpochMs = item.capturedEpochMs,
        )
      },
      alsoDeleteFromCharmera = alsoDeleteFromCharmera,
    )
    val deletedIds = items.mapTo(HashSet(items.size)) { it.id }
    _uiState.update { state ->
      val remaining = state.allMedia.filterNot { it.id in deletedIds }
      state.withMediaPartition(
        partition = MediaPartition.of(remaining),
        selectedIds = state.selectedIds - deletedIds,
      )
    }
    refreshPhoneGallery()

    if (alsoDeleteFromCharmera && usbSession.hasActiveSession) {
      val deletedOnCam = drainPendingCameraDeletesInternal()
      if (deletedOnCam > 0) {
        val updatedStats = usbSession.readStorageStats()
        if (updatedStats != null) {
          _uiState.update { it.copy(cameraStorageStats = updatedStats) }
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

  private fun observeGallery() {
    viewModelScope.launch {
      merge(galleryRefreshes, repository.observeMediaChanges(), syncLedger.history.map {})
        // A photo that is being turned looks new for a moment, so wait until its time is back.
        // Coalesce bursts during live sync so rapid MediaStore inserts don't re-query back-to-back.
        .reloading(minIntervalMs = GALLERY_RELOAD_COOLDOWN_MS) {
          rotationLock.withLock { MediaPartition.of(repository.loadFolderMedia()) }
        }
        .collect { partition ->
          _uiState.update { it.withMediaPartition(partition = partition, isLoadingGallery = false) }
        }
    }
  }

  private fun observeCameraSession() {
    viewModelScope.launch {
      usbSession.isMounted.collect { mounted ->
        _uiState.update { it.copy(isCameraMounted = mounted) }
        // The session outlives this view model, so a reopened screen has to load the details again.
        if (mounted && _uiState.value.cameraStorageStats == null) {
          val stats = usbSession.readStorageStats()
          _uiState.update { it.copy(cameraLabel = usbSession.activeVolumeLabel, cameraStorageStats = stats) }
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
            _uiState.update { it.copy(cameraProblem = null) }
            if (_uiState.value.isCameraMounted || usbSession.hasActiveSession) {
              usbSession.disconnect()
              _uiState.update {
                it.copy(
                  isMountingCamera = false,
                  cameraLabel = null,
                  cameraStorageStats = null,
                  cleanupState = CameraCleanupUiState.Idle,
                )
              }
            }
          }
        }
      }
    }
  }

  private fun mountAndAutoSync(device: PluggedInCamera) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isMountingCamera = true,
          cameraProblem = null,
          errorMessage = null,
        )
      }
      val result = usbSession.mountAndScanReadOnly(device)
      result.fold(
        onSuccess = { (label, _) ->
          drainPendingCameraDeletesInternal()
          val storageStats = usbSession.readStorageStats()
          val canSyncNow = syncPrefs.photoAccessAnswered.value
          if (canSyncNow) CharmeraAutoSyncWorker.enqueue(getApplication())
          _uiState.update {
            it.copy(
              isMountingCamera = false,
              cameraLabel = label,
              cameraStorageStats = storageStats,
            )
          }
          if (!canSyncNow) {
            // Syncing before the answer would save shots from an earlier installation a second time
            syncPrefs.photoAccessAnswered.first { it }
            if (usbSession.isMountedFor(device.deviceId)) CharmeraAutoSyncWorker.enqueue(getApplication())
          }
        },
        onFailure = { err ->
          android.util.Log.w("Charmera", "Can't read the camera", err)
          _uiState.update {
            it.copy(
              isMountingCamera = false,
              // Unplugging during the first read also ends up here, and needs no message
              cameraProblem = CAMERA_PROBLEM.takeIf { _ -> it.usbState is UsbConnectionState.Attached },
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

  private companion object {
    const val CAMERA_PROBLEM = "Charmera's card can't be read. Check the card, then reconnect."
    const val GALLERY_RELOAD_COOLDOWN_MS = 500L
  }
}

fun formatCleanupBytes(bytes: Long): String {
  val b = bytes.coerceAtLeast(0L)
  return when {
    b >= 1_000_000_000L -> String.format(Locale.US, "%.1f GB", b / 1_000_000_000.0)
    b >= 1_000_000L -> String.format(Locale.US, "%.1f MB", b / 1_000_000.0)
    b >= 1_000L -> String.format(Locale.US, "%.0f KB", b / 1_000.0)
    else -> "$b B"
  }
}

fun formatStorageCapacity(bytes: Long): String {
  val b = bytes.coerceAtLeast(0L)
  return when {
    b >= 1_000_000_000_000L -> {
      val tb = b / 1_000_000_000_000.0
      if (tb >= 10.0 || tb % 1.0 < 0.05) String.format(Locale.US, "%.0f TB", tb) else String.format(Locale.US, "%.1f TB", tb)
    }
    b >= 1_000_000_000L -> {
      val gb = b / 1_000_000_000.0
      if (gb >= 10.0 || gb % 1.0 < 0.05) String.format(Locale.US, "%.0f GB", gb) else String.format(Locale.US, "%.1f GB", gb)
    }
    b >= 1_000_000L -> String.format(Locale.US, "%.0f MB", b / 1_000_000.0)
    b >= 1_000L -> String.format(Locale.US, "%.0f KB", b / 1_000.0)
    else -> "$b B"
  }
}
