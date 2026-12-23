package com.charmera.app.data.sync

import android.content.Context
import android.net.Uri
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

fun interface PhotoImporter {
  suspend fun importPhoto(item: CameraMediaItem): PhotoImportResult
}

fun interface VideoImporter {
  suspend fun importVideo(item: CameraMediaItem, onProgress: (Float) -> Unit): VideoImportResult
}

/** Identifies a camera file by content, or returns null when it cannot be read in full. */
fun interface CameraFingerprinter {
  fun fingerprint(item: CameraMediaItem): String?
}

/** Tells whether media the app saved earlier is still on the phone. */
fun interface PhoneMediaLookup {
  fun exists(savedUri: String): Boolean
}

internal class UriCameraFingerprinter(private val context: Context) : CameraFingerprinter {
  override fun fingerprint(item: CameraMediaItem): String? = runCatching {
    UriByteSource.openReadOnly(context, item.uriString)?.use { ContentFingerprinter.fingerprint(it) }
  }.getOrNull()
}

internal class MediaStorePhoneMediaLookup(private val context: Context) : PhoneMediaLookup {
  override fun exists(savedUri: String): Boolean = runCatching {
    val uri = Uri.parse(savedUri)
    if (uri.scheme == "file") {
      uri.path?.let { File(it).exists() } ?: false
    } else {
      context.contentResolver.query(uri, arrayOf("_id"), null, null, null)?.use { it.count > 0 } ?: false
    }
  }.getOrDefault(false)
}
