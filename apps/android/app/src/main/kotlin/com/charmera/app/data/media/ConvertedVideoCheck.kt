package com.charmera.app.data.media

import kotlin.math.abs

/** Track lengths read back from a finished MP4. A null track is missing from the file. */
internal data class TrackDurations(
  val videoUs: Long?,
  val audioUs: Long?,
)

/**
 * Compares a finished MP4 with what the AVI contained and returns what is wrong, or null when the
 * picture and sound are both complete. [expectedAudioUs] is null when the AVI has no sound.
 */
internal fun findConvertedVideoProblem(
  expectedVideoUs: Long,
  expectedAudioUs: Long?,
  actual: TrackDurations,
): String? = when {
  actual.videoUs == null -> "The converted video has no picture."
  !isCloseTo(actual.videoUs, expectedVideoUs) -> "The converted video has the wrong length."
  expectedAudioUs == null -> null
  actual.audioUs == null -> "The converted video has no sound."
  !isCloseTo(actual.audioUs, expectedAudioUs) -> "The converted sound has the wrong length."
  else -> null
}

/** A few damaged frames show the previous picture. More than that is a failed read, not a video. */
internal fun hasTooManyDamagedFrames(damaged: Int, total: Int): Boolean =
  damaged > maxOf(1, total / MAX_DAMAGED_FRAME_DIVISOR)

internal fun isCloseTo(actualUs: Long, expectedUs: Long): Boolean =
  actualUs > 0L && abs(actualUs - expectedUs) <= maxOf(MIN_TOLERANCE_US, expectedUs / TOLERANCE_DIVISOR)

private const val MAX_DAMAGED_FRAME_DIVISOR = 50 // 2%
private const val MIN_TOLERANCE_US = 250_000L
private const val TOLERANCE_DIVISOR = 50L // 2%
