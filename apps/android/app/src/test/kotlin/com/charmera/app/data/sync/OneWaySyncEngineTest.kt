package com.charmera.app.data.sync

import com.charmera.app.data.db.SyncHistoryEntry
import com.charmera.app.data.media.PhotoImportResult
import com.charmera.app.data.media.VideoImportResult
import com.charmera.core.date.CaptureDateResolver
import com.charmera.core.exif.JpegExifInspection
import com.charmera.core.exif.PreservedExposureTags
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import com.charmera.core.sync.DeletedMediaTombstone
import com.charmera.core.sync.SyncedLedgerRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OneWaySyncEngineTest {

  private val ledger = FakeLedger()
  private val photoResults = mutableMapOf<String, () -> PhotoImportResult>()
  private val videoResults = mutableMapOf<String, () -> VideoImportResult>()
  private val importedNames = mutableListOf<String>()
  private val unreadable = mutableSetOf<String>()
  private var videoProgress = emptyList<Float>()

  private val engine = OneWaySyncEngine(
    ledger = ledger,
    fingerprinter = { item -> "fp-${item.displayName}".takeUnless { item.displayName in unreadable } },
    photoImporter = { item, onSaved ->
      importedNames += item.displayName
      val result = photoResults[item.displayName]?.invoke() ?: savedPhoto(item)
      result.also { if (it is PhotoImportResult.Saved) onSaved(it) }
    },
    videoImporter = { item, onProgress, onSaved ->
      importedNames += item.displayName
      videoProgress.forEach(onProgress)
      val result = videoResults[item.displayName]?.invoke() ?: savedVideo(item)
      result.also { if (it is VideoImportResult.Saved) onSaved(it) }
    },
    phoneMedia = { PhoneMedia("PICT0000.jpg", 1200) },
  )

  @Test
  fun recordsEachImportOnceAndSkipsItOnTheNextSync() = runTest {
    val items = listOf(photo("PICT0000.jpg"), video("MOVI0001.avi"))

    val first = engine.syncItemsOneWay(items)
    val second = engine.syncItemsOneWay(items)

    assertEquals(1, first.importedPhotos)
    assertEquals(1, first.importedVideos)
    assertEquals(setOf("fp-PICT0000.jpg", "fp-MOVI0001.avi"), ledger.entries.keys)
    assertEquals(2, second.skippedAlreadySynced)
    assertEquals("1 photo and 1 video added", first.summary)
    assertEquals("No new photos or videos", second.summary)
    assertEquals(listOf("PICT0000.jpg", "MOVI0001.avi"), importedNames)
  }

  @Test
  fun shotsFoundOnThePhoneAreRecordedButNotCalledAdded() = runTest {
    photoResults["PICT0000.jpg"] = { savedPhoto(photo("PICT0000.jpg")).copy(wasOnPhone = true) }
    videoResults["MOVI0001.avi"] = { savedVideo(video("MOVI0001.avi")).copy(wasOnPhone = true) }

    val report = engine.syncItemsOneWay(listOf(photo("PICT0000.jpg"), video("MOVI0001.avi")))

    assertEquals("No new photos or videos", report.summary)
    assertEquals(2, report.skippedAlreadySynced)
    assertEquals(setOf("fp-PICT0000.jpg", "fp-MOVI0001.avi"), ledger.entries.keys)
  }

  @Test
  fun recordsThePhotosNameOnThePhoneSoCleanUpFindsTheCopy() = runTest {
    val item = photo("PICT0000.jpg")
    val phoneName = "PICT0000_20261225_070440_324.jpg"
    photoResults["PICT0000.jpg"] = { savedPhoto(item).copy(outputFileName = phoneName) }

    engine.syncItemsOneWay(listOf(item))

    val record = ledger.getSyncedLedgerMap().getValue("fp-PICT0000.jpg")
    assertTrue(PhoneMediaLookup { PhoneMedia(phoneName, 1200) }.hasCopyOf(record))
  }

  @Test
  fun aFailedFileIsNotRecordedAndDoesNotStopTheOthers() = runTest {
    photoResults["PICT0000.jpg"] = { PhotoImportResult.Failed("Read 512 of 1200 bytes") }
    videoResults["MOVI0001.avi"] = { VideoImportResult.Failed("Encoder failed") }

    val report = engine.syncItemsOneWay(
      listOf(photo("PICT0000.jpg"), video("MOVI0001.avi"), photo("PICT0002.jpg")),
    )

    assertEquals(setOf("fp-PICT0002.jpg"), ledger.entries.keys)
    assertEquals("1 photo and 1 video weren't saved.", report.problem)
  }

  @Test
  fun savedShotsThatCannotBeReadAgainAreNotCalledUnsaved() = runTest {
    val items = listOf(photo("PICT0000.jpg"), photo("PICT0001.jpg"))
    engine.syncItemsOneWay(items)
    unreadable += "PICT0000.jpg"
    photoResults["PICT0002.jpg"] = { PhotoImportResult.Failed("Read 512 of 1200 bytes") }

    val report = engine.syncItemsOneWay(items + photo("PICT0002.jpg"))

    assertEquals("1 photo wasn't saved. 1 photo couldn't be checked.", report.problem)
  }

  @Test
  fun unpluggingBeforeAnythingIsReadIsNotReportedAsUpToDate() = runTest {
    unreadable += listOf("PICT0000.jpg", "PICT0001.jpg")

    val report = engine.syncItemsOneWay(listOf(photo("PICT0000.jpg"), photo("PICT0001.jpg")))

    assertEquals("2 photos couldn't be checked.", report.problem)
    assertTrue(ledger.entries.isEmpty())
  }

  @Test
  fun progressFillsOnceWithoutFileNames() = runTest {
    val updates = mutableListOf<SyncRunProgress>()
    engine.syncItemsOneWay(listOf(photo("PICT0000.jpg"), photo("PICT0001.jpg"))) { updates += it }

    assertEquals(listOf("Checking for new items", "2 items left", "1 item left"), updates.map { it.label })
    assertEquals(listOf(null, 0f, 0.5f), updates.map { it.fraction })
    assertEquals(0.75f, SyncRunProgress(SyncPhase.Importing, completed = 1, total = 2, itemPercent = 50).fraction)
  }

  @Test
  fun convertingAVideoReportsEachPercentageOnce() = runTest {
    videoProgress = List(1_801) { frame -> frame / 1_800f }
    val updates = mutableListOf<SyncRunProgress>()

    engine.syncItemsOneWay(listOf(video("MOVI0001.avi"))) { updates += it }

    assertEquals((0..100).toList(), updates.mapNotNull { it.itemPercent })
  }

  @Test
  fun aFailedFileIsTriedAgainOnTheNextSync() = runTest {
    photoResults["PICT0000.jpg"] = { PhotoImportResult.Failed("Unplugged") }
    engine.syncItemsOneWay(listOf(photo("PICT0000.jpg")))

    photoResults.clear()
    val retry = engine.syncItemsOneWay(listOf(photo("PICT0000.jpg")))

    assertEquals(1, retry.importedPhotos)
    assertNull(retry.problem)
    assertEquals(setOf("fp-PICT0000.jpg"), ledger.entries.keys)
  }

  @Test
  fun stoppingMidwayKeepsOnlyFinishedImports() = runTest {
    photoResults["PICT0001.jpg"] = { throw CancellationException("Sync cancelled") }

    val outcome = runCatching {
      engine.syncItemsOneWay(listOf(photo("PICT0000.jpg"), photo("PICT0001.jpg"), photo("PICT0002.jpg")))
    }

    assertTrue(outcome.exceptionOrNull() is CancellationException)
    assertEquals(setOf("fp-PICT0000.jpg"), ledger.entries.keys)
  }

  @Test
  fun anEmptyCardChangesNothing() = runTest {
    engine.syncItemsOneWay(listOf(photo("PICT0000.jpg")))

    val report = engine.syncItemsOneWay(emptyList())

    assertNull(report.problem)
    assertEquals(setOf("fp-PICT0000.jpg"), ledger.entries.keys)
  }

  private class FakeLedger : SyncLedger {
    val entries = linkedMapOf<String, SyncHistoryEntry>()

    override suspend fun recordSynced(entry: SyncHistoryEntry) {
      entries[entry.fingerprint] = entry
    }

    override suspend fun getSyncedLedgerMap(): Map<String, SyncedLedgerRecord> =
      entries.mapValues { (fingerprint, entry) -> SyncedLedgerRecord(fingerprint, entry.savedUri, entry.displayName) }

    override suspend fun getDeletedTombstones(): List<DeletedMediaTombstone> = emptyList()
  }

  private fun photo(name: String) = item(name, MediaType.Photo)

  private fun video(name: String) = item(name, MediaType.Video)

  private fun item(name: String, type: MediaType) = CameraMediaItem(
    id = name,
    displayName = name,
    relativePath = "DCIM/$name",
    uriString = "charmera-usb:///DCIM/$name",
    type = type,
    sizeBytes = 1200,
    lastModifiedEpochMs = SHOT_MS + name.filter(Char::isDigit).toLong(),
  )

  private fun savedPhoto(item: CameraMediaItem) = PhotoImportResult.Saved(
    savedUri = "content://media/${item.displayName}",
    outputFileName = item.displayName,
    inspection = INSPECTION,
  )

  private fun savedVideo(item: CameraMediaItem) = VideoImportResult.Saved(
    savedUri = "content://media/${item.displayName}",
    outputFileName = item.displayName.replace(".avi", ".mp4"),
    resolvedDate = DATE,
    durationMs = 1000,
  )

  private companion object {
    const val SHOT_MS = 1_790_000_000_000L
    val DATE = CaptureDateResolver.resolve(fileName = "PICT0000.jpg", fileLastModifiedEpochMs = SHOT_MS)
    val INSPECTION = JpegExifInspection(
      width = 1440,
      height = 1080,
      existingExifWidth = null,
      existingExifHeight = null,
      existingMake = null,
      existingModel = null,
      resolvedDate = DATE,
      preservedExposure = PreservedExposureTags(),
      hadMisplacedApp1 = false,
      hadOutOfBoundsTags = false,
      hadWrongDimensions = false,
    )
  }
}
