package com.charmera.app.data.sync

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.charmera.app.data.db.SyncHistoryEntry
import com.charmera.app.data.media.PhotoImportResult
import com.charmera.app.data.media.UriByteSource
import com.charmera.app.data.media.VideoImportResult
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.sync.ContentFingerprinter
import com.charmera.core.sync.DeletedMediaTombstone
import com.charmera.core.sync.SyncedLedgerRecord
import java.io.File

/** What [OneWaySyncEngine] needs from the sync history. */
interface SyncLedger {
  suspend fun recordSynced(entry: SyncHistoryEntry)

  suspend fun getSyncedLedgerMap(): Map<String, SyncedLedgerRecord>

  suspend fun getDeletedTombstones(): List<DeletedMediaTombstone>
}

/**
 * Saves one photo on the phone. [importPhoto] calls `onSaved` right after the photo is published, and
 * a cancelled sync can't come between the two. Otherwise the next sync would save the photo again.
 */
fun interface PhotoImporter {
  suspend fun importPhoto(
    item: CameraMediaItem,
    onSaved: suspend (PhotoImportResult.Saved) -> Unit,
  ): PhotoImportResult
}

/** Saves one video on the phone, with the same promise about `onSaved` as [PhotoImporter]. */
fun interface VideoImporter {
  suspend fun importVideo(
    item: CameraMediaItem,
    onProgress: (Float) -> Unit,
    onSaved: suspend (VideoImportResult.Saved) -> Unit,
  ): VideoImportResult
}

/** Identifies a camera file by content, or returns null when it cannot be read in full. */
fun interface CameraFingerprinter {
  fun fingerprint(item: CameraMediaItem): String?
}

data class PhoneMedia(
  val displayName: String,
  val sizeBytes: Long,
)

/** Finds media the app saved earlier, or returns null when it is no longer on the phone. */
fun interface PhoneMediaLookup {
  fun find(savedUri: String): PhoneMedia?
}

internal class UriCameraFingerprinter(private val context: Context) : CameraFingerprinter {
  override fun fingerprint(item: CameraMediaItem): String? = runCatching {
    UriByteSource.openReadOnly(context, item.uriString)?.use { ContentFingerprinter.fingerprint(it) }
  }.getOrNull()
}

internal class MediaStorePhoneMediaLookup(private val context: Context) : PhoneMediaLookup {
  override fun find(savedUri: String): PhoneMedia? = runCatching {
    val uri = Uri.parse(savedUri)
    if (uri.scheme == "file") {
      uri.path?.let(::File)?.takeIf(File::isFile)?.let { PhoneMedia(it.name, it.length()) }
    } else {
      val columns = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE)
      context.contentResolver.query(uri, columns, null, null, null)?.use { row ->
        if (row.moveToFirst()) PhoneMedia(row.getString(0).orEmpty(), row.getLong(1)) else null
      }
    }
  }.getOrNull()
}
