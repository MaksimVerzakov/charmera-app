package com.charmera.app.data.media

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.service.chooser.AdditionalContentContract
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat

/**
 * Lets people unselect items in Android's share sheet (Android 15 and later). The share sheet offers
 * that only when it can ask the app which items to list, so this answers with the ones being shared.
 * They are read back from the share itself: nothing is stored, and nothing else is given out.
 */
class SharedItemsProvider : ContentProvider() {

  override fun onCreate() = true

  override fun query(
    uri: Uri,
    projection: Array<out String>?,
    queryArgs: Bundle?,
    cancellationSignal: CancellationSignal?,
  ): Cursor {
    val cursor = MatrixCursor(arrayOf(AdditionalContentContract.Columns.URI))
    val chooser = queryArgs?.let { BundleCompat.getParcelable(it, Intent.EXTRA_INTENT, Intent::class.java) }
    val shared = chooser?.let { IntentCompat.getParcelableExtra(it, Intent.EXTRA_INTENT, Intent::class.java) }
    shared?.let { IntentCompat.getParcelableArrayListExtra(it, Intent.EXTRA_STREAM, Uri::class.java) }
      ?.forEach { cursor.addRow(arrayOf(it.toString())) }
    return cursor
  }

  override fun query(
    uri: Uri,
    projection: Array<out String>?,
    selection: String?,
    selectionArgs: Array<out String>?,
    sortOrder: String?,
  ): Cursor? = null

  override fun getType(uri: Uri): String? = null

  override fun insert(uri: Uri, values: ContentValues?): Uri? = null

  override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

  companion object {
    fun uri(context: Context): Uri = Uri.parse("content://${context.packageName}.shareditems")
  }
}
