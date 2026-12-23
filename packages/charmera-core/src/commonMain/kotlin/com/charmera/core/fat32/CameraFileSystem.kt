package com.charmera.core.fat32

import com.charmera.core.avi.RandomAccessByteSource
import com.charmera.core.exfat.ExFatFileSystem
import com.charmera.core.exfat.ExFatMountResult
import com.charmera.core.scanner.CameraPathPolicy
import kotlinx.datetime.TimeZone

/** A photo or video found on the camera's card. */
interface CameraFileEntry {
  val displayName: String
  val relativePath: String
  val sizeBytes: Long
  val lastModifiedEpochMs: Long
}

/** The camera's card, whichever format it has. An entry is only valid for the card that listed it. */
interface CameraFileSystem {
  val volumeLabel: String

  /** False when the app can only read this card format. [deleteFile] then always fails. */
  val canDeleteFiles: Boolean

  fun scanCameraMedia(
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    maxDepth: Int = 3,
  ): List<CameraFileEntry>

  fun openFile(entry: CameraFileEntry): RandomAccessByteSource

  fun deleteFile(entry: CameraFileEntry): Fat32DeleteResult

  fun readStorageStats(fallbackMediaUsedBytes: Long = 0L): Fat32StorageStats

  fun flushWrites()
}

sealed interface CameraMountResult {
  data class Success(val fileSystem: CameraFileSystem) : CameraMountResult
  data class Failure(val reason: String) : CameraMountResult
}

/** Opens the card as FAT32 or exFAT. */
fun mountCameraCard(device: ReadOnlyBlockDevice): CameraMountResult {
  val fat32 = Fat32FileSystem.mount(device)
  if (fat32 is Fat32MountResult.Success) return CameraMountResult.Success(fat32.fileSystem)

  return when (val exFat = ExFatFileSystem.mount(device)) {
    is ExFatMountResult.Success -> CameraMountResult.Success(exFat.fileSystem)
    is ExFatMountResult.Damaged -> CameraMountResult.Failure(exFat.reason)
    ExFatMountResult.NotExFat -> CameraMountResult.Failure((fat32 as Fat32MountResult.Failure).reason)
  }
}

/** What [scanCameraFolders] needs to know about one file or folder. */
internal interface CameraDirEntry {
  val name: String
  val isDirectory: Boolean
  val sizeBytes: Long
}

internal data class ScannedFile<E>(val relativePath: String, val entry: E)

/**
 * Lists the photos and videos in the camera's folders (`/DCIM`, `/PHOTO`, `/VIDEO`), or in the root
 * when the card has none of them.
 */
internal fun <E : CameraDirEntry> scanCameraFolders(
  rootEntries: List<E>,
  maxDepth: Int,
  readFolder: (E) -> List<E>,
): List<ScannedFile<E>> {
  val results = mutableListOf<ScannedFile<E>>()

  fun isMedia(entry: E): Boolean =
    !entry.isDirectory && entry.sizeBytes > 0L && CameraPathPolicy.classifyMediaType(entry.name) != null

  fun scan(folder: E, path: String, depth: Int) {
    if (depth > maxDepth || results.size >= MAX_MEDIA_FILES) return
    for (entry in readFolder(folder)) {
      if (results.size >= MAX_MEDIA_FILES) break
      val entryPath = "$path/${entry.name}"
      if (entry.isDirectory) {
        if (!entry.name.startsWith(".")) scan(entry, entryPath, depth + 1)
      } else if (isMedia(entry)) {
        results += ScannedFile(entryPath, entry)
      }
    }
  }

  val cameraFolders = rootEntries.filter { it.isDirectory && it.name.uppercase() in CAMERA_ROOT_DIRS }
  if (cameraFolders.isEmpty()) {
    return rootEntries.filter(::isMedia).take(MAX_MEDIA_FILES).map { ScannedFile(it.name, it) }
  }
  for (folder in cameraFolders) scan(folder, folder.name, depth = 1)
  return results
}

private const val MAX_MEDIA_FILES = 10_000
private val CAMERA_ROOT_DIRS = setOf("DCIM", "PHOTO", "VIDEO")
