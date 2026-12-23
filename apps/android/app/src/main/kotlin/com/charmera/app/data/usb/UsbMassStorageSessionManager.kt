package com.charmera.app.data.usb

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.charmera.core.avi.RandomAccessByteSource
import com.charmera.core.fat32.Fat32DeleteResult
import com.charmera.core.fat32.Fat32FileEntry
import com.charmera.core.fat32.Fat32FileSystem
import com.charmera.core.fat32.Fat32MountResult
import com.charmera.core.fat32.Fat32StorageStats
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaSourceKind
import com.charmera.core.scanner.CameraPathPolicy
import com.charmera.core.sync.ContentFingerprinter
import com.charmera.core.sync.FingerprintedCameraItem
import com.charmera.core.sync.PendingCameraDeleteMatcher
import com.charmera.core.sync.PendingCameraDeleteTarget
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CameraCleanupPlan(
  val syncedItems: List<CameraMediaItem>,
  val unsyncedItems: List<CameraMediaItem> = emptyList(),
  val reclaimableBytes: Long,
  val unsyncedBytes: Long = 0L,
) {
  val unsyncedCount: Int get() = unsyncedItems.size
  val allItems: List<CameraMediaItem> get() = syncedItems + unsyncedItems
  val allBytes: Long get() = reclaimableBytes + unsyncedBytes
}

data class CameraCleanupResult(
  val deletedCount: Int,
  val failedCount: Int,
  val freedBytes: Long,
)

data class TargetedCameraDeleteResult(
  val deletedCount: Int,
  val completedTargetIds: Set<Long>,
  val freedBytes: Long,
)

/**
 * Application-scoped manager for the active strictly read-only USB Mass Storage session.
 * Enables zero-picker direct access to Kodak Charmera `/DCIM` over USB OTG.
 */
class UsbMassStorageSessionManager private constructor(
  context: Context,
) {
  private val appContext = context.applicationContext
  private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager

  private data class ActiveSession(
    val deviceId: Int,
    val volumeLabel: String,
    val blockDevice: UsbMassStorageBlockDevice,
    val fileSystem: Fat32FileSystem,
    val entriesByPath: Map<String, Fat32FileEntry>,
    val items: List<CameraMediaItem>,
  )

  private val sessionLock = Any()
  private var activeSession: ActiveSession? = null

  val hasActiveSession: Boolean
    get() = synchronized(sessionLock) { activeSession != null }

  val activeVolumeLabel: String?
    get() = synchronized(sessionLock) { activeSession?.volumeLabel }

  fun isMountedFor(deviceId: Int): Boolean =
    synchronized(sessionLock) { activeSession?.deviceId == deviceId }

  fun getCachedItems(): List<CameraMediaItem> =
    synchronized(sessionLock) { activeSession?.items.orEmpty() }

  suspend fun readStorageStats(): Fat32StorageStats? = withContext(Dispatchers.IO) {
    val session = synchronized(sessionLock) { activeSession } ?: return@withContext null
    val fallbackUsed = session.items.sumOf { it.sizeBytes }
    runCatching {
      synchronized(session.fileSystem) {
        session.fileSystem.readStorageStats(fallbackMediaUsedBytes = fallbackUsed)
      }
    }.getOrNull()
  }

  suspend fun mountAndScanReadOnly(
    device: UsbDevice,
  ): Result<Pair<String, List<CameraMediaItem>>> = withContext(Dispatchers.IO) {
    val manager = usbManager
      ?: return@withContext Result.failure(IllegalStateException("Android USB Host service unavailable."))

    if (!manager.hasPermission(device)) {
      return@withContext Result.failure(SecurityException("Waiting for USB permission."))
    }

    // Close any prior session cleanly before claiming the USB interface
    disconnect()

    val blockDevice = UsbMassStorageBlockDevice.openReadOnly(manager, device).getOrElse { err ->
      return@withContext Result.failure(err)
    }

    val fs = when (val mounted = Fat32FileSystem.mount(blockDevice)) {
      is Fat32MountResult.Success -> mounted.fileSystem
      is Fat32MountResult.Failure -> {
        blockDevice.close()
        return@withContext Result.failure(IllegalStateException(mounted.reason))
      }
    }

    val entries = runCatching { fs.scanCameraMedia() }.getOrElse { err ->
      blockDevice.close()
      return@withContext Result.failure(err)
    }

    val entriesByPath = LinkedHashMap<String, Fat32FileEntry>(entries.size)
    val mediaItems = entries.mapNotNull { entry ->
      val type = CameraPathPolicy.classifyMediaType(entry.displayName) ?: return@mapNotNull null
      entriesByPath[entry.relativePath] = entry
      CameraMediaItem(
        id = "usb:${device.deviceId}:${entry.relativePath}:${entry.sizeBytes}",
        displayName = entry.displayName,
        relativePath = entry.relativePath,
        uriString = buildUsbUri(entry.relativePath),
        type = type,
        sizeBytes = entry.sizeBytes,
        lastModifiedEpochMs = entry.lastModifiedEpochMs,
        sourceKind = MediaSourceKind.UsbMassStorage,
      )
    }

    val label = if (fs.volumeLabel.equals("NO NAME", ignoreCase = true) || fs.volumeLabel.isBlank()) {
      "Charmera (/DCIM)"
    } else {
      "${fs.volumeLabel} (/DCIM)"
    }

    synchronized(sessionLock) {
      activeSession = ActiveSession(
        deviceId = device.deviceId,
        volumeLabel = label,
        blockDevice = blockDevice,
        fileSystem = fs,
        entriesByPath = entriesByPath,
        items = mediaItems,
      )
    }

    Result.success(label to mediaItems)
  }

  fun openReadOnlyByteSource(relativePath: String): RandomAccessByteSource? {
    val cleanPath = relativePath.trimStart('/')
    val session = synchronized(sessionLock) { activeSession } ?: return null
    val entry = session.entriesByPath[cleanPath] ?: return null
    return synchronized(session.fileSystem) {
      val raw = session.fileSystem.openFile(entry)
      SynchronizedByteSource(session.fileSystem, raw)
    }
  }

  fun openReadOnlyInputStream(relativePath: String): InputStream? {
    val source = openReadOnlyByteSource(relativePath) ?: return null
    return RandomAccessInputStream(source)
  }

  /**
   * Partition files currently on the mounted Charmera SD card into verified synced items (present
   * in [syncedFingerprints]) and unsynced items so default cleanup deletes only synced media while
   * allowing an explicit user opt-in to delete all files.
   */
  suspend fun planSyncedCleanup(
    syncedFingerprints: Set<String>,
  ): Result<CameraCleanupPlan> = withContext(Dispatchers.IO) {
    val session = synchronized(sessionLock) { activeSession }
      ?: return@withContext Result.failure(IllegalStateException("Charmera is not connected."))

    runCatching {
      val syncedItems = mutableListOf<CameraMediaItem>()
      val unsyncedItems = mutableListOf<CameraMediaItem>()
      var reclaimableBytes = 0L
      var unsyncedBytes = 0L

      for (item in session.items) {
        val entry = session.entriesByPath[item.relativePath] ?: continue
        // A file that cannot be read in full is never proven synced, so default cleanup keeps it.
        val fp = fingerprintOrNull(session, entry)
        if (fp != null && fp in syncedFingerprints) {
          syncedItems += item
          reclaimableBytes += item.sizeBytes
        } else {
          unsyncedItems += item
          unsyncedBytes += item.sizeBytes
        }
      }

      CameraCleanupPlan(
        syncedItems = syncedItems,
        unsyncedItems = unsyncedItems,
        reclaimableBytes = reclaimableBytes,
        unsyncedBytes = unsyncedBytes,
      )
    }
  }

  /**
   * Deletes ONLY the explicitly confirmed [itemsToDelete] from the mounted FAT32 Charmera volume,
   * flushing sectors and refreshing the in-memory session directory cache afterward.
   */
  suspend fun executeSyncedCleanup(
    itemsToDelete: List<CameraMediaItem>,
    onProgress: (done: Int, total: Int, fileName: String) -> Unit = { _, _, _ -> },
  ): Result<CameraCleanupResult> = withContext(Dispatchers.IO) {
    val session = synchronized(sessionLock) { activeSession }
      ?: return@withContext Result.failure(IllegalStateException("Charmera disconnected before cleanup started."))

    runCatching {
      var deletedCount = 0
      var failedCount = 0
      var freedBytes = 0L
      val deletedPaths = HashSet<String>()

      itemsToDelete.forEachIndexed { idx, item ->
        onProgress(idx, itemsToDelete.size, item.displayName)
        val entry = session.entriesByPath[item.relativePath]
        if (entry == null) {
          failedCount++
          return@forEachIndexed
        }
        val outcome = synchronized(session.fileSystem) {
          session.fileSystem.deleteFile(entry)
        }
        when (outcome) {
          is Fat32DeleteResult.Deleted -> {
            deletedCount++
            freedBytes += item.sizeBytes
            deletedPaths += item.relativePath
          }
          is Fat32DeleteResult.Failed -> failedCount++
        }
      }

      synchronized(session.fileSystem) {
        session.fileSystem.flushWrites()
      }

      // Refresh cached session list so remaining items stay accurate
      if (deletedPaths.isNotEmpty()) {
        synchronized(sessionLock) {
          val current = activeSession
          if (current != null && current.deviceId == session.deviceId) {
            val remainingMap = current.entriesByPath.filterKeys { it !in deletedPaths }
            val remainingItems = current.items.filterNot { it.relativePath in deletedPaths }
            activeSession = current.copy(
              entriesByPath = remainingMap,
              items = remainingItems,
            )
          }
        }
      }

      CameraCleanupResult(
        deletedCount = deletedCount,
        failedCount = failedCount,
        freedBytes = freedBytes,
      )
    }
  }

  /**
   * Executes user-confirmed deletes (immediate or queued from offline deletions) against the
   * currently mounted Charmera FAT32 volume.
   */
  suspend fun executeTargetedDeletes(
    targets: List<PendingCameraDeleteTarget>,
  ): Result<TargetedCameraDeleteResult> = withContext(Dispatchers.IO) {
    if (targets.isEmpty()) {
      return@withContext Result.success(TargetedCameraDeleteResult(0, emptySet(), 0L))
    }
    val session = synchronized(sessionLock) { activeSession }
      ?: return@withContext Result.failure(IllegalStateException("Charmera is not connected."))

    runCatching {
      val fingerprinted = ArrayList<FingerprintedCameraItem>(session.items.size)
      for (item in session.items) {
        val entry = session.entriesByPath[item.relativePath] ?: continue
        val fp = fingerprintOrNull(session, entry) ?: continue
        fingerprinted += FingerprintedCameraItem(item = item, fingerprint = fp)
      }

      val matches = PendingCameraDeleteMatcher.match(fingerprinted, targets)
      if (matches.isEmpty()) {
        return@runCatching TargetedCameraDeleteResult(0, emptySet(), 0L)
      }

      var deletedCount = 0
      var freedBytes = 0L
      val completedTargetIds = HashSet<Long>()
      val deletedPaths = HashSet<String>()

      for (matched in matches) {
        val item = matched.cameraItem.item
        val entry = session.entriesByPath[item.relativePath] ?: continue
        val outcome = synchronized(session.fileSystem) {
          session.fileSystem.deleteFile(entry)
        }
        if (outcome is Fat32DeleteResult.Deleted) {
          deletedCount++
          freedBytes += item.sizeBytes
          completedTargetIds += matched.target.id
          deletedPaths += item.relativePath
        }
      }

      if (deletedPaths.isNotEmpty()) {
        synchronized(session.fileSystem) {
          session.fileSystem.flushWrites()
        }
        synchronized(sessionLock) {
          val current = activeSession
          if (current != null && current.deviceId == session.deviceId) {
            activeSession = current.copy(
              entriesByPath = current.entriesByPath.filterKeys { it !in deletedPaths },
              items = current.items.filterNot { it.relativePath in deletedPaths },
            )
          }
        }
      }

      TargetedCameraDeleteResult(
        deletedCount = deletedCount,
        completedTargetIds = completedTargetIds,
        freedBytes = freedBytes,
      )
    }
  }

  private fun fingerprintOrNull(session: ActiveSession, entry: Fat32FileEntry): String? = runCatching {
    synchronized(session.fileSystem) {
      ContentFingerprinter.fingerprint(session.fileSystem.openFile(entry))
    }
  }.getOrNull()

  fun disconnect() {
    val old = synchronized(sessionLock) {
      val prev = activeSession
      activeSession = null
      prev
    }
    old?.blockDevice?.close()
  }

  private class SynchronizedByteSource(
    private val lock: Any,
    private val delegate: RandomAccessByteSource,
  ) : RandomAccessByteSource {
    override val sizeBytes: Long = delegate.sizeBytes

    override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int =
      synchronized(lock) {
        delegate.readAt(offset, buffer, destOffset, length)
      }
  }

  private class RandomAccessInputStream(
    private val source: RandomAccessByteSource,
  ) : InputStream() {
    private var position: Long = 0L

    override fun read(): Int {
      val one = ByteArray(1)
      val n = read(one, 0, 1)
      return if (n <= 0) -1 else (one[0].toInt() and 0xFF)
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
      if (position >= source.sizeBytes) return -1
      val n = source.readAt(position, b, off, len)
      if (n <= 0) return -1
      position += n.toLong()
      return n
    }
  }

  companion object {
    const val URI_SCHEME = "charmera-usb"

    fun buildUsbUri(relativePath: String): String =
      "$URI_SCHEME:///${relativePath.trimStart('/')}"

    fun extractRelativePath(uriString: String): String? {
      val prefix = "$URI_SCHEME:///"
      return if (uriString.startsWith(prefix)) uriString.removePrefix(prefix) else null
    }

    @Volatile
    private var instance: UsbMassStorageSessionManager? = null

    fun getInstance(context: Context): UsbMassStorageSessionManager =
      instance ?: synchronized(this) {
        instance ?: UsbMassStorageSessionManager(context).also { instance = it }
      }
  }
}
