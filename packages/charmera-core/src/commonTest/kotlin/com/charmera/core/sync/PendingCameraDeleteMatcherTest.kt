package com.charmera.core.sync

import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import kotlin.test.Test
import kotlin.test.assertEquals

class PendingCameraDeleteMatcherTest {

  private fun camItem(name: String, mtime: Long, fp: String): FingerprintedCameraItem =
    FingerprintedCameraItem(
      item = CameraMediaItem(
        id = "usb:$name:$mtime",
        displayName = name,
        relativePath = "DCIM/$name",
        uriString = "charmera-usb:///DCIM/$name",
        type = if (name.endsWith(".avi")) MediaType.Video else MediaType.Photo,
        sizeBytes = 2048L,
        lastModifiedEpochMs = mtime,
      ),
      fingerprint = fp,
    )

  @Test
  fun matchesByExactFingerprintAndFallsBackToStemAndTimeWhenUntracked() {
    val t0 = 1_797_970_000_000L
    val dayMs = 86_400_000L
    val syncedPhoto = camItem("PICT0001.jpg", t0, "fp_exact")
    val untrackedVideo = camItem("MOVI0004.avi", t0 + 5_000L, "fp_untracked_vid")
    val futureReusedName = camItem("PICT0002.jpg", t0 + 7 * dayMs, "fp_future")

    val targets = listOf(
      PendingCameraDeleteTarget(1L, "fp_exact", "PICT0001", MediaType.Photo, t0),
      PendingCameraDeleteTarget(2L, null, "MOVI0004.mp4", MediaType.Video, t0 + 5_000L),
      PendingCameraDeleteTarget(3L, null, "PICT0002.jpg", MediaType.Photo, t0),
    )

    val matched = PendingCameraDeleteMatcher.match(
      cameraItems = listOf(syncedPhoto, untrackedVideo, futureReusedName),
      targets = targets,
    )

    assertEquals(listOf(1L, 2L), matched.map { it.target.id })
    assertEquals(listOf("PICT0001.jpg", "MOVI0004.avi"), matched.map { it.cameraItem.item.displayName })
  }

  @Test
  fun aNewShotThatReusesTheNameOnTheSameDayIsNeverDeleted() {
    val deletedAt = 1_797_970_000_000L
    val target = PendingCameraDeleteTarget(1L, null, "PICT0000", MediaType.Photo, deletedAt)

    fun matchesShotTakenAfter(ms: Long) = PendingCameraDeleteMatcher.match(
      cameraItems = listOf(camItem("PICT0000.jpg", deletedAt + ms, "fp_new")),
      targets = listOf(target),
    ).isNotEmpty()

    assertEquals(false, matchesShotTakenAfter(5 * 3_600_000L))
    assertEquals(false, matchesShotTakenAfter(60_000L))
    assertEquals(true, matchesShotTakenAfter(2_000L))
  }
}
