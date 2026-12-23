package com.charmera.app.data.media

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri

/**
 * Publishes a pending `MediaStore` row only after the stored file has [expectedBytes], and throws when
 * either check fails so the caller removes the row and the shot is not recorded as synced.
 */
internal fun ContentResolver.commitVerified(
  pendingUri: Uri,
  expectedBytes: Long,
  commitValues: ContentValues,
) {
  val storedBytes = openFileDescriptor(pendingUri, "r")?.use { it.statSize }
  check(storedBytes == expectedBytes) { "Phone stored $storedBytes of $expectedBytes bytes." }
  check(update(pendingUri, commitValues, null, null) == 1) { "Android did not publish the saved file." }
}
