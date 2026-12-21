package com.charmera.core.avi

data class AviVideoFormat(
  val width: Int,
  val height: Int,
  val fps: Double,
  val scale: Int,
  val rate: Int,
  val fourCc: String,
  val declaredFrames: Int,
)

data class AviAudioFormat(
  val formatTag: Int,
  val channels: Int,
  val sampleRateHz: Int,
  val bitsPerSample: Int,
  val blockAlign: Int,
  val avgBytesPerSec: Int,
) {
  val isPcm16: Boolean
    get() = formatTag == PCM_FORMAT_TAG && bitsPerSample == 16 && channels in 1..2 && sampleRateHz > 0

  companion object {
    const val PCM_FORMAT_TAG = 0x0001
  }
}

data class AviFrameEntry(
  val frameIndex: Int,
  val dataOffset: Long,
  val dataSize: Int,
  val ptsMicros: Long,
  val isDuplicateOfPrevious: Boolean,
)

data class AviAudioChunk(
  val chunkIndex: Int,
  val dataOffset: Long,
  val dataSize: Int,
  val startSample: Long,
  val sampleCount: Int,
)

data class AviContainerIndex(
  val video: AviVideoFormat,
  val audio: AviAudioFormat?,
  val videoFrames: List<AviFrameEntry>,
  val uniquePhysicalVideoFrames: Int,
  val audioChunks: List<AviAudioChunk>,
  val totalAudioBytes: Long,
  val durationMs: Long,
  val usedIdx1Timeline: Boolean,
  val muxerSignature: String? = null,
  val ignoredContainerIcrd: String? = null,
) {
  fun frameIndexForTimeMs(positionMs: Long): Int {
    if (videoFrames.isEmpty()) return 0
    val clampedMs = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
    val idx = ((clampedMs * video.fps) / 1000.0).toInt()
    return idx.coerceIn(0, videoFrames.lastIndex)
  }
}

sealed interface AviParseResult {
  data class Success(val index: AviContainerIndex) : AviParseResult
  data class Failure(val reason: String) : AviParseResult
}
