package com.charmera.app.data.media

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import org.robolectric.Robolectric

/** Stands in for Android's MediaStore: rows in memory, file bytes in a temporary folder. */
class FakeMediaStore : ContentProvider() {
  val rows = linkedMapOf<Long, ContentValues>()
  var storeBytes = true

  /** As for files that the app sees but doesn't own. */
  var refuseWrites = false

  /** Names that Android has numbered up to "(31)" already, so it accepts no more of them. */
  val fullNames = mutableSetOf<String>()
  private var nextId = 1L

  fun file(id: Long): File = File(requireNotNull(context).cacheDir, "media-$id")

  override fun onCreate(): Boolean = true

  override fun insert(uri: Uri, values: ContentValues?): Uri {
    val name = values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
    check(name !in fullNames) { "Failed to build unique file: $name" }
    val id = nextId++
    rows[id] = ContentValues(values)
    file(id).writeBytes(ByteArray(0))
    return ContentUris.withAppendedId(uri, id)
  }

  override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
    val row = rows[ContentUris.parseId(uri)] ?: return 0
    row.putAll(values)
    return 1
  }

  override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int =
    if (rows.remove(ContentUris.parseId(uri)) != null) 1 else 0

  override fun query(uri: Uri, projection: Array<String>?, sel: String?, args: Array<String>?, order: String?): Cursor {
    val columns = projection ?: arrayOf(MediaStore.MediaColumns._ID)
    return MatrixCursor(columns).apply {
      val id = ContentUris.parseId(uri)
      val row = rows[id] ?: return@apply
      addRow(
        columns.map {
          when (it) {
            MediaStore.MediaColumns._ID -> id
            MediaStore.MediaColumns.SIZE -> file(id).length()
            MediaStore.MediaColumns.DATA -> file(id).path
            else -> row.get(it)
          }
        },
      )
    }
  }

  override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
    if (refuseWrites && mode.contains("w")) throw SecurityException("Not the owner")
    val real = file(ContentUris.parseId(uri))
    // Simulates storage that accepts the write but keeps nothing.
    val target = if (mode.contains("w") && !storeBytes) File(real.path + "-lost") else real
    return ParcelFileDescriptor.open(target, ParcelFileDescriptor.parseMode(mode) or ParcelFileDescriptor.MODE_CREATE)
  }

  override fun getType(uri: Uri): String? = null

  companion object {
    fun install(): FakeMediaStore =
      Robolectric.buildContentProvider(FakeMediaStore::class.java).create(MediaStore.AUTHORITY).get()
  }
}
