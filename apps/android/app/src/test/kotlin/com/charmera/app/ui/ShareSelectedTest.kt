package com.charmera.app.ui

import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.service.chooser.AdditionalContentContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.IntentCompat
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.SharedItemsProvider
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w390dp-h844dp")
class ShareSelectedTest {

  @get:Rule
  val compose = createComposeRule()

  private fun item(id: Int, type: MediaType = MediaType.Photo, mimeType: String = "image/jpeg") =
    PhoneMediaItem("$type:$id", id.toLong(), "content://media/external/$type/$id", "PICT$id", type, 1L, 0L, mimeType = mimeType)

  private fun Intent.streams() =
    IntentCompat.getParcelableArrayListExtra(this, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()

  @Test
  fun severalPhotosGoOutTogetherAndInOrder() {
    val photos = listOf(item(3), item(1), item(2))
    val intent = shareIntent(photos)
    val uris = photos.map { Uri.parse(it.contentUriString) }

    assertEquals(Intent.ACTION_SEND_MULTIPLE, intent.action)
    assertEquals("image/jpeg", intent.type)
    assertEquals(uris, intent.streams())
    // The other app may only read what is in the clip data
    val clip = intent.clipData!!
    assertEquals(uris, List(clip.itemCount) { clip.getItemAt(it).uri })
    assertNotEquals(0, intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
  }

  @Test
  fun onePhotoIsSentAsASingleItem() {
    val photo = item(1)
    val intent = shareIntent(listOf(photo))
    assertEquals(Intent.ACTION_SEND, intent.action)
    assertEquals(
      Uri.parse(photo.contentUriString),
      IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java),
    )
  }

  @Test
  fun theTypeFitsEverythingShared() {
    val mp4 = item(1, MediaType.Video, "video/mp4")
    val avi = item(2, MediaType.Video, "video/x-msvideo")
    assertEquals("video/mp4", shareIntent(listOf(mp4, mp4)).type)
    assertEquals("video/*", shareIntent(listOf(mp4, avi)).type)
    assertEquals("*/*", shareIntent(listOf(mp4, item(3))).type)
    assertEquals("image/jpeg", shareIntent(listOf(item(3, mimeType = ""))).type)
  }

  @Test
  fun sharingOpensAndroidsShareSheet() {
    val activity = Robolectric.buildActivity(Activity::class.java).get()
    shareMedia(activity, emptyList())
    assertEquals(null, shadowOf(activity).nextStartedActivity)

    shareMedia(activity, listOf(item(1), item(2)))
    val chooser = shadowOf(activity).nextStartedActivity
    assertEquals(Intent.ACTION_CHOOSER, chooser.action)
    val shared = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)!!
    assertEquals(2, shared.streams().size)
    // Without these on the chooser itself, the previews stay blank
    val readable = chooser.clipData!!.let { clip -> List(clip.itemCount) { clip.getItemAt(it).uri } }
    assertTrue(readable.containsAll(shared.streams()))
    assertNotEquals(0, chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
  }

  @Test
  fun theShareSheetCanListTheSharedItemsToUnselectThem() {
    val context = RuntimeEnvironment.getApplication()
    val photos = listOf(item(3), item(1), item(2))
    val chooser = chooserIntent(context, photos)
    val list = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_CHOOSER_ADDITIONAL_CONTENT_URI, Uri::class.java)!!

    // The share sheet asks the way it is documented for EXTRA_CHOOSER_ADDITIONAL_CONTENT_URI
    val question = Bundle().apply { putParcelable(Intent.EXTRA_INTENT, chooser) }
    val listed = context.contentResolver.query(list, arrayOf(AdditionalContentContract.Columns.URI), question, null)!!.use {
      buildList { while (it.moveToNext()) add(it.getString(0)) }
    }
    assertEquals(photos.map { it.contentUriString }, listed)

    // Only the share sheet may read the list, not the app that gets the photos
    val shared = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)!!
    assertEquals(3, shared.clipData!!.itemCount)
    assertEquals(list, chooser.clipData!!.getItemAt(3).uri)
    val provider = context.packageManager.resolveContentProvider(list.authority!!, 0)!!
    assertFalse(provider.exported)
    assertTrue(provider.grantUriPermissions)
  }

  @Test
  fun theListIsEmptyWithoutAShare() {
    val context = RuntimeEnvironment.getApplication()
    context.contentResolver.query(SharedItemsProvider.uri(context), null, Bundle(), null)!!.use { assertEquals(0, it.count) }
  }

  @Test
  @Config(sdk = [34])
  fun olderAndroidGetsThePlainShareSheet() {
    val chooser = chooserIntent(RuntimeEnvironment.getApplication(), listOf(item(1), item(2)))
    assertFalse(chooser.hasExtra(Intent.EXTRA_CHOOSER_ADDITIONAL_CONTENT_URI))
    assertEquals(2, chooser.clipData?.itemCount)
  }

  @Test
  fun aSingleItemHasNothingToUnselect() {
    val chooser = chooserIntent(RuntimeEnvironment.getApplication(), listOf(item(1)))
    assertFalse(chooser.hasExtra(Intent.EXTRA_CHOOSER_ADDITIONAL_CONTENT_URI))
  }

  @Test
  fun aSelectionTooLargeToSendSaysSo() {
    val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
      override fun startActivity(intent: Intent) = throw RuntimeException("TransactionTooLargeException")
    }
    shareMedia(context, listOf(item(1), item(2)))
    assertEquals("Couldn't share. Try fewer items.", ShadowToast.getTextOfLatestToast())
  }

  @Test
  fun selectingShowsShareAndDeleteInPlaceOfTheModeSwitch() {
    val photos = List(6) { item(it) }
    var selected by mutableStateOf(emptySet<String>())
    var shares = 0
    var deletes = 0
    compose.setContent {
      CharmeraAppShell(
        galleryState = PhoneGalleryUiState(isLoadingGallery = false, allMedia = photos, selectedIds = selected),
        onShareSelected = { shares++ },
        onDeleteSelected = { deletes++ },
      )
    }
    compose.onNodeWithText("Share").assertDoesNotExist()
    compose.onNodeWithContentDescription("Videos").assertIsDisplayed()

    selected = setOf(photos[0].id, photos[2].id)
    compose.waitForIdle()
    compose.onNodeWithText("2 selected").assertIsDisplayed()
    compose.onNodeWithContentDescription("Videos").assertDoesNotExist()
    compose.onNodeWithText("Share").assertIsDisplayed().performClick()
    compose.onNodeWithText("Delete").assertIsDisplayed().performClick()
    assertTrue(shares == 1 && deletes == 1)

    selected = emptySet()
    compose.waitForIdle()
    compose.onNodeWithText("Share").assertDoesNotExist()
  }
}
