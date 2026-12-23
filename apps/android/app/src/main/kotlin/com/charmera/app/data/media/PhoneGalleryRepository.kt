package com.charmera.app.data.media

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.charmera.core.model.MediaType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

data class PhoneMediaItem(
  val id: String,
  val mediaStoreId: Long,
  val contentUriString: String,
  val displayName: String,
  val type: MediaType,
  val sizeBytes: Long,
  val capturedEpochMs: Long,
  val durationMs: Long? = null,
  val mimeType: String = "",
) {
  val isAvi: Boolean
    get() = isAviVideo(displayName, mimeType)

  companion object {
    fun isAviVideo(displayName: String, mimeType: String): Boolean {
      val lowerName = displayName.lowercase()
      val lowerMime = mimeType.lowercase()
      return lowerName.endsWith(".avi") ||
        lowerMime.contains("msvideo") ||
        lowerMime == "video/avi"
    }
  }
}

data class PhoneMediaDateGroup(
  val date: LocalDate,
  val items: List<PhoneMediaItem>,
)

object PhoneMediaGrouper {
  fun groupChronologically(
    items: List<PhoneMediaItem>,
    zoneId: ZoneId = ZoneId.systemDefault(),
  ): List<PhoneMediaDateGroup> {
    if (items.isEmpty()) return emptyList()
    val sorted = items.sortedWith(
      compareByDescending<PhoneMediaItem> { it.capturedEpochMs }
        .thenByDescending { it.displayName.lowercase() },
    )
    return sorted
      .groupBy { item ->
        Instant.ofEpochMilli(item.capturedEpochMs.coerceAtLeast(0L))
          .atZone(zoneId)
          .toLocalDate()
      }
      .entries
      .sortedByDescending { it.key }
      .map { (date, dayItems) -> PhoneMediaDateGroup(date = date, items = dayItems) }
  }

  fun formatDuration(durationMs: Long?): String? {
    val ms = durationMs ?: return null
    if (ms <= 0L) return null
    val totalSeconds = (ms / 1000L).coerceAtLeast(1L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
      String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
      String.format("%d:%02d", minutes, seconds)
    }
  }

  fun mergeVideosDeduplicated(
    videoStoreItems: List<PhoneMediaItem>,
    fileStoreAviItems: List<PhoneMediaItem>,
  ): List<PhoneMediaItem> {
    if (fileStoreAviItems.isEmpty()) return videoStoreItems
    val seenIds = videoStoreItems.mapTo(HashSet()) { it.mediaStoreId }
    val seenNameSizes = videoStoreItems.mapTo(HashSet()) { "${it.displayName.lowercase()}|${it.sizeBytes}" }
    val out = ArrayList<PhoneMediaItem>(videoStoreItems.size + fileStoreAviItems.size)
    out.addAll(videoStoreItems)
    for (avi in fileStoreAviItems) {
      val key = "${avi.displayName.lowercase()}|${avi.sizeBytes}"
      if (avi.mediaStoreId !in seenIds && key !in seenNameSizes) {
        seenIds += avi.mediaStoreId
        seenNameSizes += key
        out += avi
      }
    }
    return out
  }
}

/**
 * Reads photos from `Pictures/Charmera` and videos (including unconverted `.avi` clips) from
 * `Movies/Charmera`, `Pictures/Charmera`, and legacy `DCIM/Charmera` via Android `MediaStore`,
 * observing external changes (including deletions from Google Photos or the Files app).
 */
class PhoneGalleryRepository(
  private val context: Context,
) {
  private val resolver = context.contentResolver

  suspend fun loadFolderMedia(): List<PhoneMediaItem> = withContext(Dispatchers.IO) {
    val photos = queryImages()
    val videos = PhoneMediaGrouper.mergeVideosDeduplicated(
      videoStoreItems = queryVideos(),
      fileStoreAviItems = queryFallbackAviFiles(),
    )
    (photos + videos).sortedWith(
      compareByDescending<PhoneMediaItem> { it.capturedEpochMs }
        .thenByDescending { it.displayName.lowercase() },
    )
  }

  data class DirectDeleteResult(
    val deleted: List<PhoneMediaItem>,
    val needsSystemConsent: List<PhoneMediaItem>,
  )

  /**
   * Attempts silent direct deletion via `ContentResolver.delete` for items created/owned by this
   * app, avoiding the redundant Android system confirmation dialog. Any items created by other
   * apps (which throw `SecurityException` or return 0 under Scoped Storage) are returned in
   * [DirectDeleteResult.needsSystemConsent] so the caller can request `MediaStore.createDeleteRequest`
   * only for those remaining URIs.
   */
  suspend fun tryDeleteOwnedMedia(items: List<PhoneMediaItem>): DirectDeleteResult =
    withContext(Dispatchers.IO) {
      val deleted = mutableListOf<PhoneMediaItem>()
      val needsConsent = mutableListOf<PhoneMediaItem>()
      for (item in items) {
        val removed = try {
          resolver.delete(Uri.parse(item.contentUriString), null, null) > 0
        } catch (_: SecurityException) {
          false
        } catch (_: Exception) {
          false
        }
        if (removed) {
          deleted += item
        } else {
          needsConsent += item
        }
      }
      DirectDeleteResult(deleted = deleted, needsSystemConsent = needsConsent)
    }

  suspend fun deleteMediaLegacy(contentUriString: String): Boolean = withContext(Dispatchers.IO) {
    runCatching {
      resolver.delete(Uri.parse(contentUriString), null, null) > 0
    }.getOrDefault(false)
  }

  fun observeMediaChanges(): Flow<Unit> = callbackFlow {
    val handler = Handler(Looper.getMainLooper())
    val observer = object : ContentObserver(handler) {
      override fun onChange(selfChange: Boolean) {
        trySend(Unit)
      }

      override fun onChange(selfChange: Boolean, uri: Uri?) {
        trySend(Unit)
      }
    }

    runCatching {
      resolver.registerContentObserver(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        true,
        observer,
      )
      resolver.registerContentObserver(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        true,
        observer,
      )
      resolver.registerContentObserver(
        MediaStore.Files.getContentUri("external"),
        true,
        observer,
      )
    }

    awaitClose {
      runCatching { resolver.unregisterContentObserver(observer) }
    }
  }

  private fun queryImages(): List<PhoneMediaItem> = runCatching {
    val out = mutableListOf<PhoneMediaItem>()
    val projection = arrayOf(
      MediaStore.Images.Media._ID,
      MediaStore.Images.Media.DISPLAY_NAME,
      MediaStore.Images.Media.SIZE,
      MediaStore.Images.Media.DATE_TAKEN,
      MediaStore.Images.Media.DATE_MODIFIED,
      MediaStore.Images.Media.MIME_TYPE,
    )
    val (selection, selectionArgs) = buildFolderSelection(
      dirs = listOf(
        Environment.DIRECTORY_PICTURES,
        Environment.DIRECTORY_DCIM,
      ),
    )
    val sortOrder = "${MediaStore.Images.Media.DATE_TAKEN} DESC, ${MediaStore.Images.Media.DATE_MODIFIED} DESC"

    resolver.query(
      MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
      projection,
      selection,
      selectionArgs,
      sortOrder,
    )?.use { cursor ->
      val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
      val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
      val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
      val takenCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
      val modCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
      val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)

      while (cursor.moveToNext()) {
        val id = cursor.getLong(idCol)
        val displayName = cursor.getString(nameCol) ?: continue
        val sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
        val dateTaken = cursor.getLong(takenCol)
        val dateModifiedSec = cursor.getLong(modCol)
        val capturedMs = if (dateTaken > 0L) dateTaken else dateModifiedSec * 1000L
        val mime = cursor.getString(mimeCol) ?: "image/jpeg"
        val contentUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

        out += PhoneMediaItem(
          id = "img:$id",
          mediaStoreId = id,
          contentUriString = contentUri.toString(),
          displayName = displayName,
          type = MediaType.Photo,
          sizeBytes = sizeBytes,
          capturedEpochMs = capturedMs,
          durationMs = null,
          mimeType = mime,
        )
      }
    }
    out
  }.getOrDefault(emptyList())

  private fun queryVideos(): List<PhoneMediaItem> = runCatching {
    val out = mutableListOf<PhoneMediaItem>()
    val projection = arrayOf(
      MediaStore.Video.Media._ID,
      MediaStore.Video.Media.DISPLAY_NAME,
      MediaStore.Video.Media.SIZE,
      MediaStore.Video.Media.DATE_TAKEN,
      MediaStore.Video.Media.DATE_MODIFIED,
      MediaStore.Video.Media.DURATION,
      MediaStore.Video.Media.MIME_TYPE,
    )
    val (selection, selectionArgs) = buildFolderSelection(
      dirs = listOf(
        Environment.DIRECTORY_MOVIES,
        Environment.DIRECTORY_DCIM,
        Environment.DIRECTORY_PICTURES,
      ),
    )
    val sortOrder = "${MediaStore.Video.Media.DATE_TAKEN} DESC, ${MediaStore.Video.Media.DATE_MODIFIED} DESC"

    resolver.query(
      MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
      projection,
      selection,
      selectionArgs,
      sortOrder,
    )?.use { cursor ->
      val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
      val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
      val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
      val takenCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_TAKEN)
      val modCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
      val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
      val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)

      while (cursor.moveToNext()) {
        val id = cursor.getLong(idCol)
        val displayName = cursor.getString(nameCol) ?: continue
        val sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
        val dateTaken = cursor.getLong(takenCol)
        val dateModifiedSec = cursor.getLong(modCol)
        val capturedMs = if (dateTaken > 0L) dateTaken else dateModifiedSec * 1000L
        val durationMs = cursor.getLong(durationCol).takeIf { it > 0L }
        val mime = cursor.getString(mimeCol) ?: if (displayName.lowercase().endsWith(".avi")) "video/x-msvideo" else "video/mp4"
        val contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)

        out += PhoneMediaItem(
          id = "vid:$id",
          mediaStoreId = id,
          contentUriString = contentUri.toString(),
          displayName = displayName,
          type = MediaType.Video,
          sizeBytes = sizeBytes,
          capturedEpochMs = capturedMs,
          durationMs = durationMs,
          mimeType = mime,
        )
      }
    }
    out
  }.getOrDefault(emptyList())

  private fun queryFallbackAviFiles(): List<PhoneMediaItem> = runCatching {
    val out = mutableListOf<PhoneMediaItem>()
    val filesUri = MediaStore.Files.getContentUri("external")
    val projection = arrayOf(
      MediaStore.Files.FileColumns._ID,
      MediaStore.Files.FileColumns.DISPLAY_NAME,
      MediaStore.Files.FileColumns.SIZE,
      MediaStore.Files.FileColumns.DATE_MODIFIED,
      MediaStore.Files.FileColumns.MIME_TYPE,
    )
    val (folderSel, folderArgs) = buildFolderSelection(
      dirs = listOf(
        Environment.DIRECTORY_MOVIES,
        Environment.DIRECTORY_DCIM,
        Environment.DIRECTORY_PICTURES,
      ),
    )
    val selection = "($folderSel) AND LOWER(${MediaStore.Files.FileColumns.DISPLAY_NAME}) LIKE ?"
    val args = folderArgs + "%.avi"

    resolver.query(
      filesUri,
      projection,
      selection,
      args,
      "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC",
    )?.use { cursor ->
      val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
      val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
      val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
      val modCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
      val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)

      while (cursor.moveToNext()) {
        val id = cursor.getLong(idCol)
        val displayName = cursor.getString(nameCol) ?: continue
        if (!displayName.lowercase().endsWith(".avi")) continue
        val sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
        if (sizeBytes <= 0L) continue
        val dateModifiedSec = cursor.getLong(modCol)
        val mime = cursor.getString(mimeCol)?.takeIf { it.isNotBlank() } ?: "video/x-msvideo"
        val contentUri = ContentUris.withAppendedId(filesUri, id)

        out += PhoneMediaItem(
          id = "avi:$id",
          mediaStoreId = id,
          contentUriString = contentUri.toString(),
          displayName = displayName,
          type = MediaType.Video,
          sizeBytes = sizeBytes,
          capturedEpochMs = dateModifiedSec * 1000L,
          durationMs = null,
          mimeType = mime,
        )
      }
    }
    out
  }.getOrDefault(emptyList())

  @Suppress("DEPRECATION")
  private fun buildFolderSelection(
    dirs: List<String>,
  ): Pair<String, Array<String>> {
    val folderPaths = dirs.map { "$it/${MediaStorePhotoImporter.ALBUM_FOLDER}" }
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val rel = MediaStore.MediaColumns.RELATIVE_PATH
      val clauses = folderPaths.joinToString(" OR ") { "$rel = ? OR $rel = ? OR $rel LIKE ?" }
      val args = folderPaths.flatMap { path -> listOf("$path/", path, "$path/%") }.toTypedArray()
      "($clauses) AND ${MediaStore.MediaColumns.IS_PENDING} = 0" to args
    } else {
      val clauses = folderPaths.joinToString(" OR ") { "${MediaStore.MediaColumns.DATA} LIKE ?" }
      val args = folderPaths.map { path -> "%/$path/%" }.toTypedArray()
      "($clauses)" to args
    }
  }
}
