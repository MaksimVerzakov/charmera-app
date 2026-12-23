package com.charmera.app.data.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.charmera.core.date.CaptureDateResolver
import com.charmera.core.date.ResolvedCaptureDate
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import com.charmera.core.scanner.CameraPathPolicy
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

sealed interface VideoImportResult {
  data class Saved(
    val savedUri: String,
    val outputFileName: String,
    val resolvedDate: ResolvedCaptureDate,
    val durationMs: Long,
  ) : VideoImportResult

  data class Failed(val reason: String) : VideoImportResult
}

/**
 * Transcodes Kodak Charmera `.avi` clips to standard `.mp4` (H.264 + AAC) via [AviToMp4Transcoder]
 * and commits them atomically into `Movies/Charmera` via Android `MediaStore` (`IS_PENDING` + `DATE_TAKEN`).
 *
 * Enforces SECURITY.md §1 (camera source is read-only) and §5 (atomic commits + temp/pending cleanup).
 */
class MediaStoreVideoImporter(
  private val context: Context,
) {
  private val transcoder = AviToMp4Transcoder(context)

  suspend fun importVideo(
    item: CameraMediaItem,
    overrideShotEpochMs: Long? = null,
    onProgress: (Float) -> Unit = {},
  ): VideoImportResult = withContext(Dispatchers.IO) {
    if (item.type != MediaType.Video) {
      return@withContext VideoImportResult.Failed("Item '${item.displayName}' is not an AVI video.")
    }

    // Ignore hardcoded AVI ICRD (2010-06-29); resolve from optional batch offset, filename, or FAT32 mtime.
    val resolvedDate = CaptureDateResolver.resolve(
      fileName = item.displayName,
      fileLastModifiedEpochMs = item.lastModifiedEpochMs,
      overrideEpochMs = overrideShotEpochMs,
    )
    val shotEpochMs = resolvedDate.epochMillis
    val shotEpochSec = (shotEpochMs / 1000L).coerceAtLeast(0L)
    val outputDisplayName = deriveMp4DisplayName(item.displayName)

    val tempDir = File(context.cacheDir, "charmera_transcode").apply { mkdirs() }
    val tempMp4 = File(tempDir, "tmp_${UUID.randomUUID()}.mp4")

    try {
      val transcoded = when (
        val res = transcoder.transcodeToFile(
          sourceUriString = item.uriString,
          outputFile = tempMp4,
          shotEpochMs = shotEpochMs,
          onProgress = { frac -> onProgress(frac * 0.90f) },
        )
      ) {
        is TranscodeResult.Success -> res.result
        is TranscodeResult.Failure -> return@withContext VideoImportResult.Failed(res.reason)
      }

      ensureActive()

      val commitResult = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        writeViaMediaStoreQ(
          displayName = outputDisplayName,
          tempMp4 = tempMp4,
          shotEpochMs = shotEpochMs,
          shotEpochSec = shotEpochSec,
          resolvedDate = resolvedDate,
          durationMs = transcoded.durationMs,
        )
      } else {
        writeLegacyMoviesDir(
          displayName = outputDisplayName,
          tempMp4 = tempMp4,
          shotEpochMs = shotEpochMs,
          resolvedDate = resolvedDate,
          durationMs = transcoded.durationMs,
        )
      }

      onProgress(1.0f)
      commitResult
    } finally {
      // SECURITY.md §5: Always clean up temporary transcode output.
      runCatching { tempMp4.delete() }
    }
  }

  private fun writeViaMediaStoreQ(
    displayName: String,
    tempMp4: File,
    shotEpochMs: Long,
    shotEpochSec: Long,
    resolvedDate: ResolvedCaptureDate,
    durationMs: Long,
  ): VideoImportResult {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
      put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
      put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
      put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM_FOLDER")
      put(MediaStore.Video.Media.DATE_TAKEN, shotEpochMs)
      put(MediaStore.Video.Media.DATE_MODIFIED, shotEpochSec)
      put(MediaStore.Video.Media.IS_PENDING, 1)
    }

    val insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
      ?: return VideoImportResult.Failed("Android MediaStore refused to create video entry for '$displayName'.")

    return try {
      resolver.openOutputStream(insertedUri, "w")?.use { out ->
        FileInputStream(tempMp4).use { input ->
          input.copyTo(out, bufferSize = 64 * 1024)
        }
        out.flush()
      } ?: error("Unable to open MediaStore video output stream.")

      val commitValues = ContentValues().apply {
        put(MediaStore.Video.Media.IS_PENDING, 0)
        put(MediaStore.Video.Media.DATE_TAKEN, shotEpochMs)
        put(MediaStore.Video.Media.DATE_MODIFIED, shotEpochSec)
      }
      resolver.commitVerified(insertedUri, expectedBytes = tempMp4.length(), commitValues)

      VideoImportResult.Saved(
        savedUri = insertedUri.toString(),
        outputFileName = displayName,
        resolvedDate = resolvedDate,
        durationMs = durationMs,
      )
    } catch (t: Throwable) {
      // SECURITY.md §5: Delete unfinished pending MediaStore row on error or disconnect.
      runCatching { resolver.delete(insertedUri, null, null) }
      VideoImportResult.Failed(t.message ?: "Interrupted while saving '$displayName'.")
    }
  }

  @Suppress("DEPRECATION")
  private fun writeLegacyMoviesDir(
    displayName: String,
    tempMp4: File,
    shotEpochMs: Long,
    resolvedDate: ResolvedCaptureDate,
    durationMs: Long,
  ): VideoImportResult {
    val dir = File(
      Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
      ALBUM_FOLDER,
    ).apply { mkdirs() }
    val pendingFile = File(dir, ".pending_$displayName")
    val finalFile = File(dir, displayName)

    return try {
      FileOutputStream(pendingFile).use { out ->
        FileInputStream(tempMp4).use { input ->
          input.copyTo(out, bufferSize = 64 * 1024)
        }
        out.flush()
      }
      pendingFile.setLastModified(shotEpochMs)
      if (!pendingFile.renameTo(finalFile)) {
        pendingFile.copyTo(finalFile, overwrite = true)
        pendingFile.delete()
      }
      finalFile.setLastModified(shotEpochMs)
      MediaScannerConnection.scanFile(context, arrayOf(finalFile.absolutePath), arrayOf("video/mp4"), null)

      check(finalFile.length() == tempMp4.length()) { "Saved copy of '$displayName' is incomplete." }
      VideoImportResult.Saved(
        savedUri = Uri.fromFile(finalFile).toString(),
        outputFileName = displayName,
        resolvedDate = resolvedDate,
        durationMs = durationMs,
      )
    } catch (t: Throwable) {
      runCatching { pendingFile.delete() }
      VideoImportResult.Failed(t.message ?: "Failed saving '$displayName'.")
    }
  }

  private fun deriveMp4DisplayName(originalName: String): String {
    val clean = originalName.substringAfterLast('/').substringAfterLast('\\')
    val stem = clean.substringBeforeLast('.').ifBlank { "CHARMERA_CLIP" }
    val candidate = "$stem.mp4"
    return if (CameraPathPolicy.isSafeName(candidate)) candidate else "CHARMERA_CLIP.mp4"
  }

  companion object {
    const val ALBUM_FOLDER = "Charmera"
  }
}
