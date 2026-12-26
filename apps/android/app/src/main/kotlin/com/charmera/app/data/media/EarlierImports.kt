package com.charmera.app.data.media

import android.content.Context
import android.net.Uri
import com.charmera.core.exif.JpegPictureFingerprint
import com.charmera.core.model.MediaType
import com.charmera.core.sync.OneWaySyncPlanner
import kotlin.math.abs

/** Finds copies that an earlier installation left in the Charmatic folders, so a sync doesn't save them twice. */
interface EarlierImports {
  /** The copy that shows exactly the same picture as [jpeg], also when it was turned. */
  suspend fun findPhoto(jpeg: ByteArray): PhoneMediaItem?

  /**
   * The copy with the same name, shot time and length. A converted video can't be compared by content.
   * [durationMs] is only called when name and time already match, because it reads from the camera.
   */
  suspend fun findVideo(cameraName: String, shotEpochMs: Long, durationMs: suspend () -> Long?): PhoneMediaItem?

  object None : EarlierImports {
    override suspend fun findPhoto(jpeg: ByteArray): PhoneMediaItem? = null
    override suspend fun findVideo(cameraName: String, shotEpochMs: Long, durationMs: suspend () -> Long?): PhoneMediaItem? = null
  }
}

/**
 * Looks through the media that the sync history doesn't know. The app only sees files of an earlier
 * installation with photo access. Without it there is nothing to find, and every shot is imported.
 * Make a new one for each sync: the folders are read once, on first use.
 */
class PhoneEarlierImports(
  private val context: Context,
  private val loadMedia: suspend () -> List<PhoneMediaItem> = PhoneGalleryRepository(context)::loadFolderMedia,
  private val knownUris: suspend () -> Collection<String>,
) : EarlierImports {
  private var unknown: MutableList<PhoneMediaItem>? = null
  private var photosByPicture: MutableMap<String, PhoneMediaItem>? = null

  override suspend fun findPhoto(jpeg: ByteArray): PhoneMediaItem? {
    val byPicture = photosByPicture ?: indexPhotos().also { photosByPicture = it }
    if (byPicture.isEmpty()) return null
    return JpegPictureFingerprint.of(jpeg)?.let(byPicture::remove)
  }

  override suspend fun findVideo(
    cameraName: String,
    shotEpochMs: Long,
    durationMs: suspend () -> Long?,
  ): PhoneMediaItem? {
    val stem = OneWaySyncPlanner.normalizeStem(cameraName)
    val candidates = unknownMedia().filter {
      it.type == MediaType.Video && !it.isAvi && cameraStemOf(it.displayName) == stem &&
        abs(it.capturedEpochMs - shotEpochMs) <= TIME_TOLERANCE_MS
    }
    if (candidates.isEmpty()) return null
    val expected = durationMs() ?: return null
    return candidates
      .firstOrNull { copy -> copy.durationMs?.let { isCloseTo(it * 1000L, expected * 1000L) } == true }
      ?.also { unknownMedia().remove(it) }
  }

  private suspend fun unknownMedia(): MutableList<PhoneMediaItem> = unknown ?: run {
    val known = knownUris().mapNotNullTo(HashSet(), ::mediaStoreId)
    loadMedia().filterTo(ArrayList()) { it.mediaStoreId !in known && it.sizeBytes > 0L }
  }.also { unknown = it }

  private suspend fun indexPhotos(): MutableMap<String, PhoneMediaItem> {
    val index = HashMap<String, PhoneMediaItem>()
    for (photo in unknownMedia()) {
      if (photo.type != MediaType.Photo || photo.sizeBytes > MAX_PHOTO_BYTES) continue
      val picture = runCatching {
        context.contentResolver.openInputStream(Uri.parse(photo.contentUriString))?.use { it.readBytes() }
      }.getOrNull()?.let(JpegPictureFingerprint::of)
      if (picture != null) index[picture] = photo
    }
    return index
  }

  private fun mediaStoreId(uri: String): Long? = uri.substringAfterLast('/').toLongOrNull()

  private companion object {
    const val MAX_PHOTO_BYTES = 32L * 1024 * 1024
    const val TIME_TOLERANCE_MS = 2_000L // The card stores times in steps of two seconds
  }
}

/** The camera's name for a shot, without what Android or [saveWithFreeName] added to a taken name. */
internal fun cameraStemOf(phoneName: String): String =
  OneWaySyncPlanner.normalizeStem(phoneName)
    .replace(Regex(""" \(\d+\)$"""), "")
    .replace(Regex("""_\d{8}_\d{6}_\d{3}$"""), "")
