package com.charmera.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import com.charmera.core.exif.JpegOrientation
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoRotatorTest {

  private val context: Context = RuntimeEnvironment.getApplication()
  private val scannedTimes = mutableListOf<Long>()
  private val rotator = PhotoRotator(context, scanFile = { scannedTimes += it.lastModified() })
  private lateinit var store: FakeMediaStore

  @Before
  fun installMediaStore() {
    store = FakeMediaStore.install()
  }

  @Test
  fun aTurnChangesOneByteAndFourTurnsRestoreTheFile() = runTest {
    val (uri, file) = importPhoto()
    val original = file.readBytes()

    assertEquals(RotationResult.Rotated, rotator.rotateClockwise(uri))
    val turned = file.readBytes()
    assertEquals(original.size, turned.size)
    assertEquals(1, original.indices.count { original[it] != turned[it] })
    assertEquals(6, JpegOrientation.find(turned)?.value)

    repeat(3) { assertEquals(RotationResult.Rotated, rotator.rotateClockwise(uri)) }
    assertArrayEquals(original, file.readBytes())
  }

  @Test
  fun aTurnedPhotoKeepsItsModifiedTime() = runTest {
    val (uri, file) = importPhoto()
    val saved = 1_797_741_880_000L
    file.setLastModified(saved)
    var timeWhenShown = 0L

    repeat(2) { rotator.rotateClockwise(uri, onTurned = { timeWhenShown = file.lastModified() }) }

    assertEquals(saved, file.lastModified())
    assertTrue(timeWhenShown > saved)
    // Each turn: Android first sees a changed file, then the old time
    assertEquals(listOf(false, true, false, true), scannedTimes.map { it == saved })
  }

  @Test
  fun aTurnedPhotoIsShownTurned() = runTest {
    val (uri, _) = importPhoto()
    val loader = ThumbnailLoader(context)
    val before = loader.loadFullPhoto(uri)!!.asAndroidBitmap()
    assertEquals(400 to 300, before.width to before.height)
    assertTrue(Color.red(before.getPixel(20, 150)) > 200)

    rotator.rotateClockwise(uri)
    loader.reloadPhoto(uri)

    assertEquals(1, loader.revisionOf(uri))
    // The red left edge is now at the top, also in a loader that starts fresh
    for (photo in listOf(loader.getCachedFullPhoto(uri), loader.getCached(uri), ThumbnailLoader(context).loadFullPhoto(uri))) {
      val bitmap = photo!!.asAndroidBitmap()
      assertEquals(300 to 400, bitmap.width to bitmap.height)
      assertTrue(Color.red(bitmap.getPixel(150, 20)) > 200)
      assertTrue(Color.red(bitmap.getPixel(150, 380)) < 60)
    }
  }

  @Test
  fun aPhotoWithoutOrientationOrWithoutAFileIsLeftAlone() = runTest {
    val (uri, file) = importPhoto()
    val plain = "not a photo".encodeToByteArray()
    file.writeBytes(plain)

    assertEquals(RotationResult.Failed, rotator.rotateClockwise(uri))
    assertArrayEquals(plain, file.readBytes())
    assertEquals(RotationResult.Failed, rotator.rotateClockwise("content://missing.provider/1"))
  }

  @Test
  fun aPhotoOfAnEarlierInstallationNeedsConsent() = runTest {
    val (uri, _) = importPhoto()
    store.refuseWrites = true

    assertEquals(RotationResult.NeedsConsent, rotator.rotateClockwise(uri))
  }

  /** Red on the left, blue elsewhere. */
  private suspend fun importPhoto(): Pair<String, File> {
    val bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
    for (x in 0 until 400) for (y in 0 until 300) bitmap.setPixel(x, y, if (x < 100) Color.RED else Color.BLUE)
    val source = File(context.cacheDir, "PICT0000.jpg")
    source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    val item = CameraMediaItem(
      id = "1",
      displayName = source.name,
      relativePath = "DCIM/${source.name}",
      uriString = "file://${source.path}",
      type = MediaType.Photo,
      sizeBytes = source.length(),
      lastModifiedEpochMs = 0L,
    )
    val saved = MediaStorePhotoImporter(context).importPhoto(item) {} as PhotoImportResult.Saved
    return saved.savedUri to store.file(store.rows.keys.single())
  }
}
