package com.charmera.app.data.usb

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.charmera.core.avi.RandomAccessByteSource
import com.charmera.core.fat32.Fat32FileEntry
import com.charmera.core.fat32.Fat32FileSystem
import com.charmera.core.fat32.Fat32MountResult
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaSourceKind
import com.charmera.core.scanner.CameraPathPolicy
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
