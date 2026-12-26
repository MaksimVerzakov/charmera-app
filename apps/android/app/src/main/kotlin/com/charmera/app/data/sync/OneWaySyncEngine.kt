package com.charmera.app.data.sync

import android.content.Context
import com.charmera.app.data.db.SyncHistoryEntry
import com.charmera.app.data.db.SyncLedgerDatabase
import com.charmera.app.data.media.EarlierImports
import com.charmera.app.data.media.MediaStorePhotoImporter
import com.charmera.app.data.media.MediaStoreVideoImporter
import com.charmera.app.data.media.PhoneEarlierImports
import com.charmera.app.data.media.PhotoImportResult
import com.charmera.app.data.media.VideoImportResult
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import com.charmera.core.sync.FingerprintedCameraItem
import com.charmera.core.sync.OneWaySyncPlanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class SyncPhase { Checking, Importing }

data class SyncRunProgress(
  val phase: SyncPhase,
  val completed: Int,
  val total: Int,
  val itemPercent: Int? = null,
) {
  /** Checking files has no share of its own, so the bar fills once, during the import. */
  val fraction: Float?
    get() = if (phase == SyncPhase.Checking || total <= 0) {
      null
    } else {
      ((completed + (itemPercent ?: 0) / 100f) / total).coerceIn(0f, 1f)
    }

  val label: String
    get() = if (phase == SyncPhase.Checking || total <= 0) {
      "Checking for new items"
    } else {
      val left = (total - completed).coerceAtLeast(1)
      if (left == 1) "1 item left" else "$left items left"
    }
}

data class SyncRunReport(
  val importedPhotos: Int,
  val importedVideos: Int,
  val skippedAlreadySynced: Int,
  val failedPhotos: Int,
  val failedVideos: Int,
  /** Could not be read at all, so they may be new or already on the phone. */
  val uncheckedPhotos: Int = 0,
  val uncheckedVideos: Int = 0,
) {
  /** What to tell the user when shots were not saved or not even checked, or null when everything is fine. */
  val problem: String?
    get() = listOfNotNull(
      when (failedPhotos + failedVideos) {
        0 -> null
        1 -> "${countLabel(failedPhotos, failedVideos)} wasn't saved."
        else -> "${countLabel(failedPhotos, failedVideos)} weren't saved."
      },
      "${countLabel(uncheckedPhotos, uncheckedVideos)} couldn't be checked."
        .takeIf { uncheckedPhotos + uncheckedVideos > 0 },
    ).joinToString(" ").ifEmpty { null }

  /** What to tell the user after a sync that saved everything. */
  val summary: String
    get() = if (importedPhotos + importedVideos == 0) {
      "No new photos or videos"
    } else {
      "${countLabel(importedPhotos, importedVideos)} added"
    }
}

/** For example "3 photos and 1 video". */
internal fun countLabel(photos: Int, videos: Int): String =
  listOf(photos to "photo", videos to "video")
    .filter { (count, _) -> count > 0 }
    .joinToString(" and ") { (count, noun) -> if (count == 1) "1 $noun" else "$count ${noun}s" }

/**
 * Strict One-Way Non-Destructive Sync Engine (Camera -> Phone).
 *
 * SECURITY.md §1 & §5 guarantees:
 * - Camera volume is strictly read-only.
 * - Empty or cleared camera cards NEVER delete phone media.
 * - Entries are recorded in [SyncLedgerDatabase] ONLY AFTER atomic `MediaStore` commit succeeds.
 */
class OneWaySyncEngine(
  private val ledger: SyncLedger,
  private val fingerprinter: CameraFingerprinter,
  private val photoImporter: PhotoImporter,
  private val videoImporter: VideoImporter,
  private val phoneMedia: PhoneMediaLookup,
) {
  constructor(context: Context) : this(
    context = context,
    ledger = SyncLedgerDatabase.getInstance(context),
  )

  private constructor(context: Context, ledger: SyncLedger) : this(
    context = context,
    ledger = ledger,
    earlierImports = PhoneEarlierImports(context) { ledger.getSyncedLedgerMap().values.map { it.savedUri } },
  )

  private constructor(context: Context, ledger: SyncLedger, earlierImports: EarlierImports) : this(
    ledger = ledger,
    fingerprinter = UriCameraFingerprinter(context),
    photoImporter = MediaStorePhotoImporter(context, earlierImports),
    videoImporter = MediaStoreVideoImporter(context, earlierImports = earlierImports),
    phoneMedia = MediaStorePhoneMediaLookup(context),
  )

  suspend fun syncItemsOneWay(
    cameraItems: List<CameraMediaItem>,
    onProgress: (SyncRunProgress) -> Unit = {},
  ): SyncRunReport = withContext(Dispatchers.IO) {
    if (cameraItems.isEmpty()) {
      return@withContext SyncRunReport(0, 0, 0, 0, 0)
    }

    onProgress(SyncRunProgress(phase = SyncPhase.Checking, completed = 0, total = cameraItems.size))

    var failedPhotos = 0
    var failedVideos = 0
    fun countFailure(type: MediaType) {
      if (type == MediaType.Video) failedVideos++ else failedPhotos++
    }

    var uncheckedPhotos = 0
    var uncheckedVideos = 0
    val fingerprinted = ArrayList<FingerprintedCameraItem>(cameraItems.size)
    cameraItems.forEach { item ->
      currentCoroutineContext().ensureActive()
      val fp = fingerprinter.fingerprint(item)
      if (fp != null) {
        fingerprinted += FingerprintedCameraItem(item = item, fingerprint = fp)
      } else {
        // Usually because the camera was unplugged
        if (item.type == MediaType.Video) uncheckedVideos++ else uncheckedPhotos++
      }
    }

    val ledgerMap = ledger.getSyncedLedgerMap()
    val deletedTombstones = ledger.getDeletedTombstones()
    val plan = OneWaySyncPlanner.plan(
      cameraItems = fingerprinted,
      syncedLedger = ledgerMap,
      skipDeletedFromPhone = true,
      phoneUriExists = { phoneMedia.find(it) != null },
      deletedTombstones = deletedTombstones,
    )

    var importedPhotos = 0
    var importedVideos = 0
    var foundOnPhone = 0

    plan.toImport.forEachIndexed { idx, candidate ->
      currentCoroutineContext().ensureActive()
      val item = candidate.item

      onProgress(
        SyncRunProgress(
          phase = SyncPhase.Importing,
          completed = idx,
          total = plan.toImport.size,
          itemPercent = if (item.type == MediaType.Video) 0 else null,
        ),
      )

      if (item.type == MediaType.Video) {
        var reportedPercent = 0
        val result = videoImporter.importVideo(
          item = item,
          onProgress = { frac ->
            // The converter reports every frame, but only a new percentage is worth showing
            val percent = (frac * 100f).toInt().coerceIn(0, 100)
            if (percent != reportedPercent) {
              reportedPercent = percent
              onProgress(
                SyncRunProgress(
                  phase = SyncPhase.Importing,
                  completed = idx,
                  total = plan.toImport.size,
                  itemPercent = percent,
                ),
              )
            }
          },
          onSaved = { saved ->
            ledger.recordSynced(
              SyncHistoryEntry(
                fingerprint = candidate.fingerprint,
                displayName = saved.outputFileName,
                relativePath = item.relativePath,
                type = MediaType.Video,
                sizeBytes = item.sizeBytes,
                shotEpochMs = saved.resolvedDate.epochMillis,
                syncedEpochMs = System.currentTimeMillis(),
                savedUri = saved.savedUri,
              ),
            )
          },
        )
        when (result) {
          is VideoImportResult.Saved -> if (result.wasOnPhone) foundOnPhone++ else importedVideos++
          is VideoImportResult.Failed -> countFailure(item.type)
        }
      } else {
        val result = photoImporter.importPhoto(item) { saved ->
          ledger.recordSynced(
            SyncHistoryEntry(
              fingerprint = candidate.fingerprint,
              displayName = saved.outputFileName,
              relativePath = item.relativePath,
              type = MediaType.Photo,
              sizeBytes = item.sizeBytes,
              shotEpochMs = saved.inspection.resolvedDate.epochMillis,
              syncedEpochMs = System.currentTimeMillis(),
              savedUri = saved.savedUri,
            ),
          )
        }
        when (result) {
          is PhotoImportResult.Saved -> if (result.wasOnPhone) foundOnPhone++ else importedPhotos++
          is PhotoImportResult.Failed -> countFailure(item.type)
        }
      }
    }

    SyncRunReport(
      importedPhotos = importedPhotos,
      importedVideos = importedVideos,
      skippedAlreadySynced = plan.alreadySyncedCount + foundOnPhone,
      failedPhotos = failedPhotos,
      failedVideos = failedVideos,
      uncheckedPhotos = uncheckedPhotos,
      uncheckedVideos = uncheckedVideos,
    )
  }
}
