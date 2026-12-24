package com.charmera.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** The phone still has the photos of an earlier installation, and the sync history is empty. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EarlierImportsTest {

  private val context: Context = RuntimeEnvironment.getApplication()
  private lateinit var store: FakeMediaStore

  @Before
  fun installMediaStore() {
    store = FakeMediaStore.install()
  }

  @Test
  fun aPhotoFromAnEarlierInstallationIsFoundAlsoWhenItWasTurned() = runTest {
    val shot = cameraPhoto("PICT0000.jpg", Color.RED)
    val saved = MediaStorePhotoImporter(context).importPhoto(shot) {} as PhotoImportResult.Saved
    assertEquals(RotationResult.Rotated, PhotoRotator(context, scanFile = {}).rotateClockwise(saved.savedUri))
    var recorded: PhotoImportResult.Saved? = null

    val importer = MediaStorePhotoImporter(context, earlier(phonePhoto(saved)))
    val again = importer.importPhoto(shot) { recorded = it } as PhotoImportResult.Saved

    assertTrue(again.wasOnPhone)
    assertEquals(again, recorded)
    assertEquals(saved.savedUri, again.savedUri)
    assertEquals(1, store.rows.size)
  }

  @Test
  fun anotherPhotoWithTheSameNameAndTimeIsImported() = runTest {
    val saved = MediaStorePhotoImporter(context).importPhoto(cameraPhoto("PICT0000.jpg", Color.RED)) {}
    val importer = MediaStorePhotoImporter(context, earlier(phonePhoto(saved as PhotoImportResult.Saved)))

    val other = importer.importPhoto(cameraPhoto("PICT0000.jpg", Color.BLUE)) {} as PhotoImportResult.Saved

    assertFalse(other.wasOnPhone)
    assertEquals(2, store.rows.size)
  }

  @Test
  fun aPhotoThatTheHistoryKnowsBelongsToAnotherShot() = runTest {
    val shot = cameraPhoto("PICT0000.jpg", Color.RED)
    val saved = MediaStorePhotoImporter(context).importPhoto(shot) {} as PhotoImportResult.Saved
    val imports = earlier(phonePhoto(saved), knownUris = listOf(saved.savedUri))

    assertNull(imports.findPhoto(File(requireNotNull(Uri.parse(shot.uriString).path)).readBytes()))
  }

  @Test
  fun aVideoNeedsTheSameNameTimeAndLength() = runTest {
    suspend fun find(phoneName: String, shotMs: Long = SHOT_MS, lengthMs: Long? = 3_000L) =
      earlier(phoneVideo(phoneName)).findVideo("MOVI0001.avi", shotMs) { lengthMs }

    assertEquals("MOVI0001.mp4", find("MOVI0001.mp4")?.displayName)
    assertEquals("MOVI0001 (3).mp4", find("MOVI0001 (3).mp4")?.displayName)
    assertEquals("a dated name", 7L, find("MOVI0001_20261225_070440_324.mp4")?.mediaStoreId)
    assertNull("another name", find("MOVI0002.mp4"))
    assertNull("another time", find("MOVI0001.mp4", shotMs = SHOT_MS + 4_000L))
    assertNull("another length", find("MOVI0001.mp4", lengthMs = 4_000L))
    assertNull("an unreadable camera file", find("MOVI0001.mp4", lengthMs = null))
  }

  @Test
  fun oneCopyOnThePhoneStandsForOneShot() = runTest {
    val imports = earlier(phoneVideo("MOVI0001.mp4"))

    assertEquals(7L, imports.findVideo("MOVI0001.avi", SHOT_MS) { 3_000L }?.mediaStoreId)
    assertNull(imports.findVideo("MOVI0001.avi", SHOT_MS) { 3_000L })
  }

  private fun earlier(vararg media: PhoneMediaItem, knownUris: List<String> = emptyList()) =
    PhoneEarlierImports(context, loadMedia = { media.toList() }, knownUris = { knownUris })

  private fun phonePhoto(saved: PhotoImportResult.Saved) = PhoneMediaItem(
    id = "img:1",
    mediaStoreId = saved.savedUri.substringAfterLast('/').toLong(),
    contentUriString = saved.savedUri,
    displayName = saved.outputFileName,
    type = MediaType.Photo,
    sizeBytes = 1_000,
    capturedEpochMs = SHOT_MS,
  )

  private fun phoneVideo(name: String) = PhoneMediaItem(
    id = "vid:7",
    mediaStoreId = 7L,
    contentUriString = "content://media/external/video/media/7",
    displayName = name,
    type = MediaType.Video,
    sizeBytes = 5_000,
    capturedEpochMs = SHOT_MS + 1_000L,
    durationMs = 3_020L,
    mimeType = "video/mp4",
  )

  private fun cameraPhoto(name: String, color: Int): CameraMediaItem {
    val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
    val file = File(context.cacheDir, "$color-$name").apply { writeBytes(bytes) }
    return CameraMediaItem(
      id = name,
      displayName = name,
      relativePath = "DCIM/$name",
      uriString = "file://${file.path}",
      type = MediaType.Photo,
      sizeBytes = bytes.size.toLong(),
      lastModifiedEpochMs = SHOT_MS,
    )
  }

  private companion object {
    const val SHOT_MS = 1_790_000_000_000L
  }
}
