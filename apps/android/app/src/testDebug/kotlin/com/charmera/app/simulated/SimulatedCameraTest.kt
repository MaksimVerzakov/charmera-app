package com.charmera.app.simulated

import android.graphics.BitmapFactory
import com.charmera.core.avi.AviDemuxer
import com.charmera.core.avi.AviParseResult
import com.charmera.core.avi.RandomAccessByteSource
import com.charmera.core.exif.CharmeraJpegExifRepairer
import com.charmera.core.exif.ExifRepairResult
import com.charmera.core.fat32.CameraFileEntry
import com.charmera.core.fat32.CameraFileSystem
import com.charmera.core.fat32.CameraMountResult
import com.charmera.core.fat32.Fat32DeleteResult
import com.charmera.core.fat32.mountCameraCard
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Reads the simulated camera through the app's own USB storage protocol and file system. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SimulatedCameraTest {

  @get:Rule
  val folder = TemporaryFolder()

  private val camera by lazy { SimulatedCamera(folder.root.resolve("card.img")) }

  @Test
  fun hasTheShotsAndSpaceOfARealCard() {
    camera.insertCard(photos = 2, videos = 1)
    camera.plugIn()

    val card = mount()
    val stats = card.readStorageStats()

    assertEquals(listOf("PICT0000.jpg", "PICT0001.jpg", "MOVI0002.avi"), card.names())
    assertTrue(stats.totalBytes > 31_000_000_000L)
    assertTrue(stats.usedBytes in 1..20_000_000L)
  }

  @Test
  fun photosHaveTheMistakesThatTheAppRepairs() {
    camera.insertCard(photos = 1, videos = 0)
    camera.plugIn()
    val card = mount()
    val entry = card.scanCameraMedia().single()

    val repair = CharmeraJpegExifRepairer.repair(card.read(entry), entry.displayName, entry.lastModifiedEpochMs)

    val repaired = (repair as ExifRepairResult.Success).repairedBytes
    val picture = BitmapFactory.decodeByteArray(repaired, 0, repaired.size)
    assertEquals(1440 to 1080, picture.width to picture.height)
  }

  @Test
  fun videosPlayForThreeSecondsWithRepeatedFrames() {
    camera.insertCard(photos = 0, videos = 1)
    camera.plugIn()
    val card = mount()

    val result = AviDemuxer.parse(card.openFile(card.scanCameraMedia().single()))

    val video = (result as? AviParseResult.Success)?.index ?: error("$result")
    assertEquals(3_000L, video.durationMs)
    assertEquals(90, video.videoFrames.size)
    assertEquals(45, video.uniquePhysicalVideoFrames)
    assertTrue(video.usedIdx1Timeline)
    assertEquals(96_000L, video.totalAudioBytes)
  }

  @Test
  fun aDeletedShotStaysDeletedAndItsNumberIsNotUsedAgain() {
    camera.insertCard(photos = 2, videos = 0)
    camera.plugIn()
    val card = mount()
    assertTrue(card.deleteFile(card.scanCameraMedia().last()) is Fat32DeleteResult.Deleted)
    card.flushWrites()

    camera.takeShots(photos = 1, videos = 0)
    camera.plugIn()

    assertEquals(listOf("PICT0000.jpg", "PICT0002.jpg"), mount().names())
  }

  @Test
  fun pullingTheCableFailsTheReadAndTellsTheApp() {
    camera.insertCard(photos = 1, videos = 0)
    camera.plugIn(SimulatedFaults(unplugAfterBytes = 100_000))
    val card = mount()
    val photo = card.scanCameraMedia().single()
    var changes = 0
    camera.observe { changes++ }

    assertThrows(IOException::class.java) { repeat(10) { card.read(photo) } }

    assertNull(camera.connection)
    assertEquals(1, changes)
  }

  @Test
  fun anUnreadableCardAndAMissingPermissionAreReported() {
    camera.insertUnreadableCard()
    camera.plugIn(SimulatedFaults(needsPermission = true))

    assertFalse(camera.connection!!.hasPermission)
    camera.allow()
    assertTrue(camera.connection!!.hasPermission)
    assertTrue(mountCameraCard(camera.connection!!.openStorage().getOrThrow()) is CameraMountResult.Failure)
  }

  private fun mount(): CameraFileSystem {
    val result = mountCameraCard(camera.connection!!.openStorage().getOrThrow())
    return (result as? CameraMountResult.Success)?.fileSystem ?: error("$result")
  }

  private fun CameraFileSystem.names() = scanCameraMedia().map { it.displayName }

  private fun CameraFileSystem.read(entry: CameraFileEntry): ByteArray {
    val source: RandomAccessByteSource = openFile(entry)
    return ByteArray(entry.sizeBytes.toInt()).also { source.readAt(0L, it, 0, it.size) }
  }
}
