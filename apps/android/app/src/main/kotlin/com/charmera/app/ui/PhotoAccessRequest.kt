package com.charmera.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.charmera.app.data.media.PhotoAccess

class PhotoAccessRequest(
  val isFull: Boolean,
  private val ask: () -> Unit,
  private val openSettings: () -> Unit,
  private val canAskAgain: () -> Boolean,
) {
  /** With full access already given, Android answers right away without a dialog. */
  fun askFirstTime() = ask()

  /** Android shows its dialog at most twice. After that, only its settings can change the answer. */
  fun askAgain() = if (canAskAgain()) ask() else openSettings()
}

@Composable
fun rememberPhotoAccessRequest(
  onAnswered: () -> Unit,
  onAccessChanged: () -> Unit,
): PhotoAccessRequest {
  val context = LocalContext.current
  val activity = LocalActivity.current
  var isFull by remember { mutableStateOf(PhotoAccess.isFull(context)) }
  // Turning the phone while the dialog is open must not ask a second time
  var isAsking by rememberSaveable { mutableStateOf(false) }

  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
    isAsking = false
    isFull = PhotoAccess.isFull(context)
    onAccessChanged()
    onAnswered()
  }
  // Access can also change in Android's settings
  LifecycleResumeEffect(Unit) {
    val isFullNow = PhotoAccess.isFull(context)
    if (isFullNow != isFull) {
      isFull = isFullNow
      onAccessChanged()
    }
    onPauseOrDispose {}
  }

  return PhotoAccessRequest(
    isFull = isFull,
    ask = {
      if (!isAsking) {
        isAsking = true
        launcher.launch(PhotoAccess.permissions)
      }
    },
    openSettings = { openAppSettings(context) },
    canAskAgain = { activity != null && canAskAgain(activity) },
  )
}

private fun canAskAgain(activity: Activity): Boolean =
  !PhotoAccess.isLimitedToSelection(activity) &&
    ActivityCompat.shouldShowRequestPermissionRationale(activity, PhotoAccess.permissions.first())

private fun openAppSettings(context: Context) {
  try {
    context.startActivity(
      Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    )
  } catch (_: ActivityNotFoundException) {
    // Every Android phone has this screen; nothing else would help here
  }
}
