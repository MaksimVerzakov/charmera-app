package com.charmera.app.data.usb

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.charmera.app.domain.model.CameraMediaItem
import com.charmera.app.domain.model.MediaSourceKind
import com.charmera.app.domain.scanner.CameraPathPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Strictly READ-ONLY Storage Access Framework (SAF) connector and recursive media scanner.
 * Enforces SECURITY.md §1 (never requests write permission, never mutates or deletes camera files).
 */
class SafCameraRepository(
  private val context: Context,
) {
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun getPersistedTreeUri(): Uri? {
    val stored = prefs.getString(KEY_TREE_URI, null) ?: return null
    val uri = Uri.parse(stored)
    val hasReadGrant = context.contentResolver.persistedUriPermissions.any { perm ->
      perm.uri == uri && perm.isReadPermission
    }
    return if (hasReadGrant) uri else null
  }

  fun persistReadOnlyTreeUri(treeUri: Uri) {
    // SECURITY.md §1: Request READ-ONLY permission exclusively.
    runCatching {
      context.contentResolver.takePersistableUriPermission(
        treeUri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION,
      )
    }
    prefs.edit().putString(KEY_TREE_URI, treeUri.toString()).apply()
  }

  fun clearPersistedTreeUri() {
    prefs.edit().remove(KEY_TREE_URI).apply()
  }

  suspend fun scanTreeReadOnly(treeUri: Uri): Result<List<CameraMediaItem>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val root = DocumentFile.fromTreeUri(context, treeUri)
          ?: error("Unable to open selected folder. Please reconnect your Charmera and select it again.")
        if (!root.exists() || !root.canRead()) {
          error("Selected camera folder is currently unavailable.")
        }

        val discovered = mutableListOf<CameraMediaItem>()
        walkDirectory(
          dir = root,
          relativePrefix = "",
          depth = 0,
          out = discovered,
        )
        discovered
      }
    }

  private fun walkDirectory(
    dir: DocumentFile,
    relativePrefix: String,
    depth: Int,
    out: MutableList<CameraMediaItem>,
  ) {
    if (depth > MAX_SCAN_DEPTH || out.size >= MAX_MEDIA_ITEMS) return

    val children = dir.listFiles()
    val sortedChildren = children.sortedWith(
      compareBy<DocumentFile>(
        { !it.isDirectory },
        { if (it.isDirectory) CameraPathPolicy.directoryScanPriority(it.name.orEmpty()) else 0 },
        { it.name.orEmpty().lowercase() },
      ),
    )

    for (child in sortedChildren) {
      if (out.size >= MAX_MEDIA_ITEMS) break
      val name = child.name ?: continue
      if (CameraPathPolicy.shouldIgnoreEntry(name)) continue

      val relPath = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"
      if (!CameraPathPolicy.isSafeRelativePath(relPath)) continue

      if (child.isDirectory) {
        walkDirectory(
          dir = child,
          relativePrefix = relPath,
          depth = depth + 1,
          out = out,
        )
      } else if (child.isFile) {
        val mediaType = CameraPathPolicy.classifyMediaType(name) ?: continue
        out += CameraMediaItem(
          id = "${relPath}|${child.length()}|${child.lastModified()}",
          displayName = name,
          relativePath = relPath,
          uriString = child.uri.toString(),
          type = mediaType,
          sizeBytes = child.length().coerceAtLeast(0L),
          lastModifiedEpochMs = child.lastModified().coerceAtLeast(0L),
          isSynced = false,
          sourceKind = MediaSourceKind.SafCameraVolume,
        )
      }
    }
  }

  companion object {
    private const val PREFS_NAME = "charmera_camera_prefs"
    private const val KEY_TREE_URI = "persisted_saf_tree_uri"
    private const val MAX_SCAN_DEPTH = 6
    private const val MAX_MEDIA_ITEMS = 10_000
  }
}
