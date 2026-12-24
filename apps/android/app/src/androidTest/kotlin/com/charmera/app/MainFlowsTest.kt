package com.charmera.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.charmera.app.simulated.SimulatedCamera
import com.charmera.app.simulated.SimulatedFaults
import java.io.ByteArrayOutputStream
import java.util.regex.Pattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The main flows on a real Android, tapped like a person would, with the simulated Charmera. */
@RunWith(AndroidJUnit4::class)
class MainFlowsTest {

  private val context: Context = ApplicationProvider.getApplicationContext()
  private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
  private val camera = SimulatedCamera.getInstance(context)

  private val photo = By.desc(Pattern.compile("Photo, .*"))
  private val video = By.desc(Pattern.compile("Video, .*"))

  @Before
  fun startLikeANewInstall() {
    waitUntilEarlierPhotosAreGone()
    device.wakeUp()
    device.pressHome()
    val launch = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
    context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    find(By.text("Pick a blind box"))
    find(By.text("Skip")).click()
    // With access, the photos of earlier tests would show too
    find(By.res(Pattern.compile(".*:id/permission_deny_button"))).click()
    find(By.text("Plug in over USB-C to sync."))
  }

  @Test
  fun syncSavesNewShotsOnce() {
    camera.insertCard(photos = 3, videos = 1)
    camera.plugIn()
    find(By.text("3 photos and 1 video added"))
    waitForCount(photo, 3)
    find(By.desc("Videos")).click()
    waitForCount(video, 1)

    camera.unplug()
    camera.plugIn()
    find(By.text("No new photos or videos"))
    waitForCount(video, 1)
  }

  @Test
  fun aPulledCableIsReportedAndTheNextSyncFinishes() {
    camera.insertCard(photos = 3, videos = 1)
    camera.plugIn(SimulatedFaults(unplugAfterBytes = 1_500_000))
    find(By.text("Sync incomplete"))

    camera.plugIn()
    find(By.text("Sync complete"))
    waitForCount(photo, 3)
    find(By.desc("Videos")).click()
    waitForCount(video, 1)
  }

  @Test
  fun selectedPhotosOpenAndroidsShareSheet() {
    syncThreePhotos()
    selectTwoPhotos()

    find(By.text("Share")).click()

    assertTrue("No share sheet", device.wait(Until.gone(By.pkg(context.packageName).depth(0)), TIMEOUT_MS))
    device.pressBack()
    find(By.text("2 selected"))
  }

  @Test
  fun deletedPhotosDoNotComeBack() {
    syncThreePhotos()
    selectTwoPhotos()

    find(By.text("Delete")).click()
    find(By.text("Delete (2)")).click()
    waitForCount(photo, 1)

    camera.unplug()
    camera.plugIn()
    find(By.text("No new photos or videos"))
    waitForCount(photo, 1)
  }

  @Test
  fun cleanUpEmptiesTheCameraAndKeepsThePhone() {
    syncThreePhotos()

    find(By.descStartsWith("Open Charmera settings")).click()
    find(By.text("Clean up Charmera")).click()
    find(By.text("Delete (3)")).click()
    find(By.textContains("(3 removed)"))
    find(By.desc("Back")).click()
    waitForCount(photo, 3)

    camera.unplug()
    camera.plugIn()
    find(By.text("No new photos or videos"))
    find(By.descStartsWith("Open Charmera settings")).click()
    find(By.text("Clean up Charmera")).click()
    find(By.text("Charmera is already empty."))
  }

  /**
   * The test runner clears the app's data before each test. Android then takes the app's earlier photos away from it,
   * but on a slow machine only after this test has started. It would take new photos as well. So this waits until the
   * photos of the earlier test are gone. The first test has none, so it saves one to watch.
   */
  private fun waitUntilEarlierPhotosAreGone() {
    val watched = if (photosOnPhone().startsWith("No result found")) savePhotoToWatch() else null
    val deadline = System.currentTimeMillis() + TIMEOUT_MS
    while (ownPhotos() > 0 && System.currentTimeMillis() < deadline) Thread.sleep(250)
    // Still there after all this time: Android had finished before this photo was saved
    if (watched != null && ownPhotos() > 0) context.contentResolver.delete(watched, null, null)
    assertEquals("Photos of an earlier test still belong to the app", 0, ownPhotos())
  }

  private fun ownPhotos(): Int =
    listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).sumOf { store ->
      context.contentResolver.query(store, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count } ?: 0
    }

  private fun savePhotoToWatch(): Uri {
    val details = ContentValues().apply {
      put(MediaStore.MediaColumns.DISPLAY_NAME, "watched-by-e2e-test.jpg")
      put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
    }
    val saved = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, details))
    requireNotNull(context.contentResolver.openOutputStream(saved)).use {
      Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
    }
    return saved
  }

  private fun photosOnPhone(): String = device.executeShellCommand(
    "content query --uri content://media/external/images/media --projection owner_package_name:date_added",
  )

  private fun syncThreePhotos() {
    camera.insertCard(photos = 3, videos = 0)
    camera.plugIn()
    find(By.text("3 photos added"))
    waitForCount(photo, 3)
  }

  private fun selectTwoPhotos() {
    find(photo).longClick()
    find(By.text("1 selected"))
    device.findObjects(photo).first { !it.parent.isChecked }.click()
    find(By.text("2 selected"))
  }

  private fun find(selector: BySelector): UiObject2 {
    val deadline = System.currentTimeMillis() + TIMEOUT_MS
    var found = device.wait(Until.findObject(selector), POLL_MS)
    while (found == null && System.currentTimeMillis() < deadline) {
      keepWaitingForSystemUi()
      found = device.wait(Until.findObject(selector), POLL_MS)
    }
    assertNotNull("Not on the screen: $selector. On the screen: ${textsOnScreen()}", found)
    return found
  }

  private fun waitForCount(selector: BySelector, count: Int) {
    val deadline = System.currentTimeMillis() + TIMEOUT_MS
    while (device.findObjects(selector).size != count && System.currentTimeMillis() < deadline) {
      keepWaitingForSystemUi()
      Thread.sleep(250)
    }
    assertEquals("$selector. On the screen: ${textsOnScreen()}", count, device.findObjects(selector).size)
  }

  /** A slow machine, such as GitHub's, shows this just after Android starts. It covers the app until it's answered. */
  private fun keepWaitingForSystemUi() {
    if (device.hasObject(By.text("System UI isn't responding"))) device.findObject(By.text("Wait"))?.click()
  }

  private fun textsOnScreen(): String {
    val hierarchy = ByteArrayOutputStream().also(device::dumpWindowHierarchy).toString()
    return Regex("""(?:text|content-desc)="([^"]+)"""").findAll(hierarchy).joinToString(" | ") { it.groupValues[1] } +
      ". Photos on the phone: ${photosOnPhone().replace("\n", "; ")}"
  }

  private companion object {
    /** Converting a video takes a while on an emulator. */
    const val TIMEOUT_MS = 60_000L
    const val POLL_MS = 1_000L
  }
}
