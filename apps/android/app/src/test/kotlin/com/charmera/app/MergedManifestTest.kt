package com.charmera.app

import android.content.Context
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Checks the permissions of the built app, including the ones that libraries add to the manifest. */
@RunWith(RobolectricTestRunner::class)
class MergedManifestTest {

  private val context: Context = RuntimeEnvironment.getApplication()

  @Test
  fun builtAppAsksForNoOtherPermissions() {
    val requested = context.packageManager
      .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
      .requestedPermissions.orEmpty().toSet()

    assertEquals(
      setOf(
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
        // Finds shots from an earlier installation. READ_EXTERNAL_STORAGE is for Android 12 and older only.
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
        // WorkManager: keeps the phone awake during a sync and restores unfinished work after a restart.
        "android.permission.WAKE_LOCK",
        "android.permission.RECEIVE_BOOT_COMPLETED",
        // AndroidX: keeps the app's own broadcasts private.
        "${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
      ),
      requested,
    )
  }
}
