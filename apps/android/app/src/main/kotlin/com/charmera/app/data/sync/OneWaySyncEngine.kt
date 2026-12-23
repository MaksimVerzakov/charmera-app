package com.charmera.app.data.sync

import android.content.Context
import android.net.Uri
import com.charmera.app.data.db.SyncHistoryEntry
import com.charmera.app.data.db.SyncLedgerDatabase
import com.charmera.app.data.media.MediaStorePhotoImporter
import com.charmera.app.data.media.MediaStoreVideoImporter
import com.charmera.app.data.media.PhotoImportResult
import com.charmera.app.data.media.UriByteSource
import com.charmera.app.data.media.VideoImportResult
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import com.charmera.core.sync.ContentFingerprinter
import com.charmera.core.sync.FingerprintedCameraItem
import com.charmera.core.sync.OneWaySyncPlanner
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class SyncRunProgress(
  val phase: String,
  val completed: Int,
  val total: Int,
  val currentFileName: String? = null,
  val itemPercent: Int? = null,
)

data class SyncRunReport(
  val importedPhotos: Int,
  val importedVideos: Int,
  val skippedAlreadySynced: Int,
  val failedCount: Int,
  val summary: String,
)

/**
 * Strict One-Way Non-Destructive Sync Engine (Camera -> Phone).
 *
 * SECURITY.md §1 & §5 guarantees:
 * - Camera volume is strictly read-only.
 * - Empty or cleared camera cards NEVER delete phone media.
 * - Entries are recorded in [SyncLedgerDatabase] ONLY AFTER atomic `MediaStore` commit succeeds.
 */
class OneWaySyncEngine(
  private val context: Context,
) {
  private val ledger = SyncLedgerDatabase.getInstance(context)
  private val prefs = SyncPreferences.getInstance(context)
  private val photoImporter = MediaStorePhotoImporter(context)
  private val videoImporter = MediaStoreVideoImporter(context)

  suspend fun computeFingerprint(item: CameraMediaItem): String? = withContext(Dispatchers.IO) {
    runCatching {
      UriByteSource.openReadOnly(context, item.uriString)?.use { source ->
        ContentFingerprinter.fingerprint(source)
      }
    }.getOrNull()
  }

  suspend fun syncItemsOneWay(
    cameraItems: List<CameraMediaItem>,
    onProgress: (SyncRunProgress) -> Unit = {},
  ): SyncRunReport = withContext(Dispatchers.IO) {
    if (cameraItems.isEmpty()) {
      val msg = "Camera card has 0 files · Phone gallery untouched"
      prefs.recordLastSync(System.currentTimeMillis(), msg)
      return@withContext SyncRunReport(0, 0, 0, 0, msg)
    }

    onProgress(SyncRunProgress(phase = "Fingerprinting", completed = 0, total = cameraItems.size))

    val fingerprinted = ArrayList<FingerprintedCameraItem>(cameraItems.size)
    cameraItems.forEachIndexed { idx, item ->
      currentCoroutineContext().ensureActive()
      val fp = computeFingerprint(item)
      if (fp != null) {
        fingerprinted += FingerprintedCameraItem(item = item, fingerprint = fp)
      }
      onProgress(
        SyncRunProgress(
          phase = "Fingerprinting",
          completed = idx + 1,
          total = cameraItems.size,
          currentFileName = item.displayName,
        ),
      )
    }

    val ledgerMap = ledger.getSyncedLedgerMap()
    val deletedTombstones = ledger.getDeletedTombstones()
    val plan = OneWaySyncPlanner.plan(
      cameraItems = fingerprinted,
      syncedLedger = ledgerMap,
      skipDeletedFromPhone = true,
      phoneUriExists = { uriStr -> phoneMediaStillExists(uriStr) },
      deletedTombstones = deletedTombstones,
    )

    if (plan.toImport.isEmpty()) {
      val itemLabel = if (plan.alreadySyncedCount == 1) "item" else "items"
      val msg = "Up to date · ${plan.alreadySyncedCount} $itemLabel already synced"
      prefs.recordLastSync(System.currentTimeMillis(), msg)
      return@withContext SyncRunReport(
        importedPhotos = 0,
        importedVideos = 0,
        skippedAlreadySynced = plan.alreadySyncedCount,
        failedCount = 0,
        summary = msg,
      )
    }

    var importedPhotos = 0
    var importedVideos = 0
    var failedCount = 0

    plan.toImport.forEachIndexed { idx, candidate ->
      currentCoroutineContext().ensureActive()
      val item = candidate.item

      onProgress(
        SyncRunProgress(
          phase = if (item.type == MediaType.Video) "Transcoding" else "Importing",
          completed = idx,
          total = plan.toImport.size,
          currentFileName = item.displayName,
          itemPercent = if (item.type == MediaType.Video) 0 else null,
        ),
      )

      if (item.type == MediaType.Video) {
        when (
          val res = videoImporter.importVideo(item) { frac ->
            onProgress(
              SyncRunProgress(
                phase = "Transcoding",
                completed = idx,
                total = plan.toImport.size,
                currentFileName = item.displayName,
                itemPercent = (frac * 100f).toInt().coerceIn(0, 100),
              ),
            )
          }
        ) {
          is VideoImportResult.Saved -> {
            importedVideos++
            ledger.recordSynced(
              SyncHistoryEntry(
                fingerprint = candidate.fingerprint,
                displayName = res.outputFileName,
                relativePath = item.relativePath,
                type = MediaType.Video,
                sizeBytes = item.sizeBytes,
                shotEpochMs = res.resolvedDate.epochMillis,
                syncedEpochMs = System.currentTimeMillis(),
                savedUri = res.savedUri,
              ),
            )
          }
          is VideoImportResult.Failed -> failedCount++
        }
      } else {
        when (val res = photoImporter.importPhoto(item)) {
          is PhotoImportResult.Saved -> {
            importedPhotos++
            ledger.recordSynced(
              SyncHistoryEntry(
                fingerprint = candidate.fingerprint,
                displayName = item.displayName,
                relativePath = item.relativePath,
                type = MediaType.Photo,
                sizeBytes = item.sizeBytes,
                shotEpochMs = res.inspection.resolvedDate.epochMillis,
                syncedEpochMs = System.currentTimeMillis(),
                savedUri = res.savedUri,
              ),
            )
          }
          is PhotoImportResult.Failed -> failedCount++
        }
      }
    }

    val summary = buildString {
      val parts = buildList {
        if (importedPhotos > 0) add(if (importedPhotos == 1) "1 photo" else "$importedPhotos photos")
        if (importedVideos > 0) add(if (importedVideos == 1) "1 video" else "$importedVideos videos")
      }
      if (parts.isNotEmpty()) {
        append("Synced ${parts.joinToString(" & ")}")
      } else {
        append("Sync finished with 0 new imports")
      }
      if (plan.alreadySyncedCount > 0) {
        append(" · ${plan.alreadySyncedCount} skipped")
      }
      if (failedCount > 0) {
        append(" · $failedCount failed")
      }
    }

    prefs.recordLastSync(System.currentTimeMillis(), summary)
    SyncRunReport(
      importedPhotos = importedPhotos,
      importedVideos = importedVideos,
      skippedAlreadySynced = plan.alreadySyncedCount,
      failedCount = failedCount,
      summary = summary,
    )
  }

  private fun phoneMediaStillExists(uriString: String): Boolean = runCatching {
    val uri = Uri.parse(uriString)
    if (uri.scheme == "file") {
      uri.path?.let { File(it).exists() } ?: false
    } else {
      context.contentResolver.query(uri, arrayOf("_id"), null, null, null)?.use { it.count > 0 } ?: false
    }
  }.getOrDefault(false)
}
