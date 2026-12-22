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
)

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
}

/**
 * Reads photos from `Pictures/Charmera` and videos from `Movies/Charmera` (plus legacy
 * `DCIM/Charmera` imports) via Android `MediaStore` and observes external changes (including
 * deletions from Google Photos or the Files app).
 */
class PhoneGalleryRepository(
  private val context: Context,
) {
  private val resolver = context.contentResolver

  suspend fun loadFolderMedia(): List<PhoneMediaItem> = withContext(Dispatchers.IO) {
    val photos = queryImages()
    val videos = queryVideos()
    (photos + videos).sortedWith(
      compareByDescending<PhoneMediaItem> { it.capturedEpochMs }
        .thenByDescending { it.displayName.lowercase() },
    )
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
      primaryDir = Environment.DIRECTORY_PICTURES,
      legacyDir = Environment.DIRECTORY_DCIM,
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
      primaryDir = Environment.DIRECTORY_MOVIES,
      legacyDir = Environment.DIRECTORY_DCIM,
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
        val mime = cursor.getString(mimeCol) ?: "video/mp4"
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

  @Suppress("DEPRECATION")
  private fun buildFolderSelection(
    primaryDir: String,
    legacyDir: String,
  ): Pair<String, Array<String>> {
    val primaryPath = "$primaryDir/${MediaStorePhotoImporter.ALBUM_FOLDER}"
    val legacyPath = "$legacyDir/${MediaStorePhotoImporter.ALBUM_FOLDER}"
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val rel = MediaStore.MediaColumns.RELATIVE_PATH
      val selection =
        "($rel = ? OR $rel = ? OR $rel LIKE ? OR $rel = ? OR $rel = ? OR $rel LIKE ?) AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
      val args = arrayOf(
        "$primaryPath/",
        primaryPath,
        "$primaryPath/%",
        "$legacyPath/",
        legacyPath,
        "$legacyPath/%",
      )
      selection to args
    } else {
      val selection = "(${MediaStore.MediaColumns.DATA} LIKE ? OR ${MediaStore.MediaColumns.DATA} LIKE ?)"
      val args = arrayOf("%/$primaryPath/%", "%/$legacyPath/%")
      selection to args
    }
  }
}
