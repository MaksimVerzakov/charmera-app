package com.charmera.app.data.media

import android.content.Context
import android.provider.MediaStore
import com.charmera.app.data.sync.MediaStorePhoneMediaLookup
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import java.io.File
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MediaStoreImporterTest {

  private val context: Context = RuntimeEnvironment.getApplication()
  private lateinit var store: FakeMediaStore
  private var currentSync: Job? = null

  @Before
  fun installMediaStore() {
    store = FakeMediaStore.install()
  }

  @Test
  fun aCompletePhotoIsPublishedInTheCharmeraFolder() = runTest {
    val result = MediaStorePhotoImporter(context).importPhoto(cameraFile("PICT0000.jpg", JPEG)) {}

    assertTrue("$result", result is PhotoImportResult.Saved)
    val (id, row) = store.rows.entries.single()
    assertEquals(0, row.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
    assertEquals("Pictures/Charmatic", row.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
    assertTrue(store.file(id).length() > 0)
  }

  @Test
  fun aSavedPhotoIsFoundUntilItIsDeletedFromThePhone() = runTest {
    val saved = MediaStorePhotoImporter(context).importPhoto(cameraFile("PICT0000.jpg", JPEG)) {} as PhotoImportResult.Saved
    val lookup = MediaStorePhoneMediaLookup(context)

    assertEquals("PICT0000.jpg", lookup.find(saved.savedUri)?.displayName)
    store.rows.clear()
    assertNull(lookup.find(saved.savedUri))
  }

  @Test
  fun aPhotoShorterThanTheCameraSaysIsNotSaved() = runTest {
    val item = cameraFile("PICT0000.jpg", JPEG).copy(sizeBytes = JPEG.size + 1L)

    assertTrue(MediaStorePhotoImporter(context).importPhoto(item) {} is PhotoImportResult.Failed)
    assertTrue(store.rows.isEmpty())
  }

  @Test
  fun aPhotoThatThePhoneDidNotStoreIsRemovedAgain() = runTest {
    store.storeBytes = false

    val result = MediaStorePhotoImporter(context).importPhoto(cameraFile("PICT0000.jpg", JPEG)) {}

    assertTrue("$result", result is PhotoImportResult.Failed)
    assertTrue(store.rows.isEmpty())
  }

  @Test
  fun aPhotoAndAVideoAreSavedWhenThePhoneHasNoFreeNameLeft() = runTest {
    store.fullNames += listOf("PICT0000.jpg", "MOVI0001.mp4")

    val photo = MediaStorePhotoImporter(context).importPhoto(cameraFile("PICT0000.jpg", JPEG)) {}
    val video = videoImporter { it.writeBytes(ByteArray(5000)); null }.importVideo(aviFile(), {}) {}

    assertTrue("$photo", photo is PhotoImportResult.Saved)
    assertTrue("$video", video is VideoImportResult.Saved)
    val names = store.rows.values.map { it.getAsString(MediaStore.MediaColumns.DISPLAY_NAME) }
    assertTrue("$names", names[0].matches(Regex("""PICT0000_\d{8}_\d{6}_\d{3}\.jpg""")))
    assertTrue("$names", names[1].matches(Regex("""MOVI0001_\d{8}_\d{6}_\d{3}\.mp4""")))
  }

  @Test
  fun aConvertedVideoIsPublishedAndTheTemporaryFileRemoved() = runTest {
    val result = videoImporter { it.writeBytes(ByteArray(5000)); null }.importVideo(aviFile(), {}) {}

    assertTrue("$result", result is VideoImportResult.Saved)
    val (id, row) = store.rows.entries.single()
    assertEquals("MOVI0001.mp4", row.getAsString(MediaStore.MediaColumns.DISPLAY_NAME))
    assertEquals("Movies/Charmatic", row.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
    assertEquals(0, row.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
    assertEquals(5000, store.file(id).length())
    assertTrue(temporaryVideos().isEmpty())
  }

  @Test
  fun aFailedConversionLeavesNothingBehind() = runTest {
    val result = videoImporter { it.writeBytes(ByteArray(10)); "Encoder failed" }.importVideo(aviFile(), {}) {}

    assertEquals(VideoImportResult.Failed("Encoder failed"), result)
    assertTrue(store.rows.isEmpty())
    assertTrue(temporaryVideos().isEmpty())
  }

  @Test
  fun cancellingWhileAPhotoIsPublishedStillRecordsIt() = runTest {
    var recorded: PhotoImportResult.Saved? = null
    val sync = launch(start = CoroutineStart.LAZY) {
      MediaStorePhotoImporter(context).importPhoto(cameraFile("PICT0000.jpg", JPEG)) { saved ->
        currentSync?.cancel()
        yield()
        recorded = saved
      }
    }
    currentSync = sync
    sync.join()

    assertTrue(sync.isCancelled)
    assertEquals(1, store.rows.size)
    assertNotNull(recorded)
  }

  @Test
  fun cancellingWhileAVideoIsPublishedStillRecordsIt() = runTest {
    var recorded: VideoImportResult.Saved? = null
    val sync = launch(start = CoroutineStart.LAZY) {
      videoImporter { it.writeBytes(ByteArray(5000)); null }.importVideo(aviFile(), {}) { saved ->
        currentSync?.cancel()
        yield()
        recorded = saved
      }
    }
    currentSync = sync
    sync.join()

    assertTrue(sync.isCancelled)
    assertEquals(1, store.rows.size)
    assertNotNull(recorded)
  }

  /** [convert] writes the output file and returns a failure reason, or null for success. */
  private fun videoImporter(convert: (File) -> String?) = MediaStoreVideoImporter(
    context = context,
    transcoder = object : VideoTranscoder {
      override suspend fun transcodeToFile(
        sourceUriString: String,
        outputFile: File,
        shotEpochMs: Long,
        onProgress: (Float) -> Unit,
      ): TranscodeResult = convert(outputFile)?.let { TranscodeResult.Failure(it) }
        ?: TranscodeResult.Success(TranscodeSuccess(outputFile, 1440, 1080, 1000, 3))
    },
  )

  private fun temporaryVideos() = File(context.cacheDir, "charmera_transcode").listFiles().orEmpty().toList()

  private fun aviFile() = cameraFile("MOVI0001.avi", ByteArray(100), MediaType.Video)

  private fun cameraFile(name: String, bytes: ByteArray, type: MediaType = MediaType.Photo): CameraMediaItem {
    val file = File(context.cacheDir, name).apply { writeBytes(bytes) }
    return CameraMediaItem(
      id = name,
      displayName = name,
      relativePath = "DCIM/$name",
      uriString = "file://${file.path}",
      type = type,
      sizeBytes = bytes.size.toLong(),
      lastModifiedEpochMs = 1_790_000_000_000L,
    )
  }

  private companion object {
    /** SOI, SOF0 (8x8), SOS, a little scan data, EOI. */
    val JPEG = intArrayOf(
      0xFF, 0xD8,
      0xFF, 0xC0, 0x00, 0x0B, 0x08, 0x00, 0x08, 0x00, 0x08, 0x01, 0x01, 0x11, 0x00,
      0xFF, 0xDA, 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00,
      0x12, 0x34, 0x56,
      0xFF, 0xD9,
    ).map { it.toByte() }.toByteArray()
  }
}
