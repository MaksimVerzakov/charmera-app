package com.charmera.app.data.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Access to photos and videos that this installation didn't save. Everything works without it, but shots
 * from an earlier installation are then missing from the gallery and get imported again.
 */
object PhotoAccess {
  val permissions: Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
      Manifest.permission.READ_MEDIA_IMAGES,
      Manifest.permission.READ_MEDIA_VIDEO,
      Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
      Manifest.permission.READ_MEDIA_IMAGES,
      Manifest.permission.READ_MEDIA_VIDEO,
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
  }

  /** False too when only selected photos are allowed, because the app then misses the others. */
  fun isFull(context: Context): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    isGranted(context, Manifest.permission.READ_MEDIA_IMAGES) &&
      isGranted(context, Manifest.permission.READ_MEDIA_VIDEO)
  } else {
    isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
  }

  /** Android then only lets people pick more photos, and offers full access in its settings alone. */
  fun isLimitedToSelection(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !isFull(context) &&
      isGranted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

  private fun isGranted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
