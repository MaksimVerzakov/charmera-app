package com.charmera.app.data.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.core.exif.CharmeraJpegExifRepairer
import com.charmera.core.exif.ExifInspectResult
import com.charmera.core.exif.ExifRepairResult
import com.charmera.core.exif.JpegExifInspection
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import com.charmera.core.scanner.CameraPathPolicy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

sealed interface PhotoImportResult {
  data class Saved(
    val savedUri: String,
    val inspection: JpegExifInspection,
  ) : PhotoImportResult

  data class Failed(val reason: String) : PhotoImportResult
}

/**
 * Losslessly repairs Kodak Charmera JPEG EXIF metadata via `CharmeraJpegExifRepairer` and commits
 * photos atomically into `Pictures/Charmera` via Android `MediaStore` (`IS_PENDING` + `DATE_TAKEN`).
 *
 * Enforces SECURITY.md §1 (camera source is read-only) and §5 (atomic commits + pending row cleanup).
 */
class MediaStorePhotoImporter(
  private val context: Context,
) {
  suspend fun inspectPhoto(item: CameraMediaItem): JpegExifInspection? = withContext(Dispatchers.IO) {
    if (item.type != MediaType.Photo) return@withContext null
    val bytes = readBoundedBytes(Uri.parse(item.uriString)) ?: return@withContext null
    when (val result = CharmeraJpegExifRepairer.inspect(bytes, item.displayName, item.lastModifiedEpochMs)) {
      is ExifInspectResult.Success -> result.inspection
      is ExifInspectResult.Failure -> null
    }
  }

  suspend fun importPhoto(
    item: CameraMediaItem,
    overrideShotEpochMs: Long? = null,
  ): PhotoImportResult = withContext(Dispatchers.IO) {
    if (item.type != MediaType.Photo) {
      return@withContext PhotoImportResult.Failed("Item '${item.displayName}' is not a JPEG photo.")
    }

    val safeName = sanitizeDisplayName(item.displayName)
    val sourceBytes = readBoundedBytes(Uri.parse(item.uriString))
      ?: return@withContext PhotoImportResult.Failed("Unable to read '${item.displayName}' from camera storage.")
    if (sourceBytes.size.toLong() != item.sizeBytes) {
      return@withContext PhotoImportResult.Failed(
        "Read ${sourceBytes.size} of ${item.sizeBytes} bytes of '${item.displayName}' from camera storage.",
      )
    }

    ensureActive()

    val repaired = when (
      val repairResult = CharmeraJpegExifRepairer.repair(
        jpegBytes = sourceBytes,
        fileName = safeName,
        fileLastModifiedEpochMs = item.lastModifiedEpochMs,
        overrideEpochMs = overrideShotEpochMs,
      )
    ) {
      is ExifRepairResult.Success -> repairResult
      is ExifRepairResult.Failure -> return@withContext PhotoImportResult.Failed(repairResult.reason)
    }

    ensureActive()

    val shotEpochMs = repaired.inspection.resolvedDate.epochMillis
    val shotEpochSec = (shotEpochMs / 1000L).coerceAtLeast(0L)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      writeViaMediaStoreQ(
        displayName = safeName,
        jpegBytes = repaired.repairedBytes,
        shotEpochMs = shotEpochMs,
        shotEpochSec = shotEpochSec,
        inspection = repaired.inspection,
      )
    } else {
      writeLegacyPicturesDir(
        displayName = safeName,
        jpegBytes = repaired.repairedBytes,
        shotEpochMs = shotEpochMs,
        inspection = repaired.inspection,
      )
    }
  }

  private fun writeViaMediaStoreQ(
    displayName: String,
    jpegBytes: ByteArray,
    shotEpochMs: Long,
    shotEpochSec: Long,
    inspection: JpegExifInspection,
  ): PhotoImportResult {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
      put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
      put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
      put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM_FOLDER")
      put(MediaStore.Images.Media.DATE_TAKEN, shotEpochMs)
      put(MediaStore.Images.Media.DATE_MODIFIED, shotEpochSec)
      put(MediaStore.Images.Media.IS_PENDING, 1)
    }

    val insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
      ?: return PhotoImportResult.Failed("Android MediaStore refused to create entry for '$displayName'.")

    return try {
      resolver.openOutputStream(insertedUri, "w")?.use { out ->
        out.write(jpegBytes)
        out.flush()
      } ?: error("Unable to open MediaStore output stream.")

      val commitValues = ContentValues().apply {
        put(MediaStore.Images.Media.IS_PENDING, 0)
        put(MediaStore.Images.Media.DATE_TAKEN, shotEpochMs)
        put(MediaStore.Images.Media.DATE_MODIFIED, shotEpochSec)
      }
      resolver.commitVerified(insertedUri, expectedBytes = jpegBytes.size.toLong(), commitValues)

      PhotoImportResult.Saved(
        savedUri = insertedUri.toString(),
        inspection = inspection,
      )
    } catch (t: Throwable) {
      // SECURITY.md §5: Always remove unfinished pending MediaStore row on failure or cancellation.
      runCatching { resolver.delete(insertedUri, null, null) }
      PhotoImportResult.Failed(t.message ?: "Interrupted while saving '$displayName'.")
    }
  }

  @Suppress("DEPRECATION")
  private fun writeLegacyPicturesDir(
    displayName: String,
    jpegBytes: ByteArray,
    shotEpochMs: Long,
    inspection: JpegExifInspection,
  ): PhotoImportResult {
    val dir = File(
      Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
      ALBUM_FOLDER,
    ).apply { mkdirs() }

    val tmpFile = File(dir, ".pending_$displayName")
    val finalFile = File(dir, displayName)

    return try {
      FileOutputStream(tmpFile).use { out ->
        out.write(jpegBytes)
        out.flush()
      }
      tmpFile.setLastModified(shotEpochMs)
      if (!tmpFile.renameTo(finalFile)) {
        tmpFile.copyTo(finalFile, overwrite = true)
        tmpFile.delete()
      }
      finalFile.setLastModified(shotEpochMs)
      MediaScannerConnection.scanFile(context, arrayOf(finalFile.absolutePath), arrayOf("image/jpeg"), null)
      check(finalFile.length() == jpegBytes.size.toLong()) { "Saved copy of '$displayName' is incomplete." }
      PhotoImportResult.Saved(
        savedUri = Uri.fromFile(finalFile).toString(),
        inspection = inspection,
      )
    } catch (t: Throwable) {
      runCatching { tmpFile.delete() }
      PhotoImportResult.Failed(t.message ?: "Failed saving '$displayName'.")
    }
  }

  private fun sanitizeDisplayName(name: String): String {
    val clean = name.substringAfterLast('/').substringAfterLast('\\')
    if (CameraPathPolicy.isSafeName(clean)) return clean
    return "CHARMERA_SHOT.jpg"
  }

  private fun readBoundedBytes(uri: Uri): ByteArray? = runCatching {
    val stream: InputStream = when (uri.scheme) {
      UsbMassStorageSessionManager.URI_SCHEME ->
        UsbMassStorageSessionManager.extractRelativePath(uri.toString())?.let { relPath ->
          UsbMassStorageSessionManager.getInstance(context).openReadOnlyInputStream(relPath)
        }
      "file" -> uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
      else -> context.contentResolver.openInputStream(uri)
    } ?: return@runCatching null

    stream.use { input ->
      val buffer = ByteArrayOutputStream()
      val chunk = ByteArray(16 * 1024)
      var total = 0
      while (true) {
        val read = input.read(chunk)
        if (read < 0) break
        total += read
        if (total > MAX_PHOTO_BYTES) return@runCatching null
        buffer.write(chunk, 0, read)
      }
      buffer.toByteArray()
    }
  }.getOrNull()

  companion object {
    const val ALBUM_FOLDER = "Charmera"
    private const val MAX_PHOTO_BYTES = 32 * 1024 * 1024 // 32 MB safety cap
  }
}
