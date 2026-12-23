package com.charmera.app.data.player

import android.content.Context
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.charmera.app.data.media.UriByteSource
import com.charmera.core.avi.AviContainerIndex
import com.charmera.core.avi.AviDemuxer
import com.charmera.core.avi.AviParseResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AviPlayerState(
  val isLoading: Boolean = true,
  val isPlaying: Boolean = false,
  val isMuted: Boolean = false,
  val currentPositionMs: Long = 0L,
  val durationMs: Long = 0L,
  val currentFrameIndex: Int = 0,
  val currentFrame: ImageBitmap? = null,
  val index: AviContainerIndex? = null,
  val errorMessage: String? = null,
)

/**
 * In-app Kodak Charmera AVI player decoding `00dc` MJPEG frames via [BitmapFactory] and
 * streaming `01wb` 16 kHz mono 16-bit PCM via [AudioTrack], synchronized to the `idx1` timeline.
 */
class CharmeraAviPlayer(
  private val context: Context,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val _state = MutableStateFlow(AviPlayerState())
  val state: StateFlow<AviPlayerState> = _state.asStateFlow()

  private var byteSource: UriByteSource? = null
  private var videoJob: Job? = null
  private var audioJob: Job? = null
  private var audioTrack: AudioTrack? = null

  private var lastDecodedFrameOffset: Long = -1L
  private var lastDecodedBitmap: ImageBitmap? = null

  fun load(
    uriString: String,
    autoPlay: Boolean = false,
  ) {
    stopPlaybackJobs()
    closeSource()
    _state.value = AviPlayerState(isLoading = true)

    scope.launch {
      val source = UriByteSource.openReadOnly(context, uriString)
      if (source == null) {
        _state.value = AviPlayerState(
          isLoading = false,
          errorMessage = "Unable to open AVI file from storage.",
        )
        return@launch
      }
      byteSource = source

      when (val parsed = AviDemuxer.parse(source)) {
        is AviParseResult.Failure -> {
          _state.value = AviPlayerState(
            isLoading = false,
            errorMessage = parsed.reason,
          )
        }
        is AviParseResult.Success -> {
          val index = parsed.index
          val firstBitmap = decodeFrame(source, index, 0)
          _state.value = AviPlayerState(
            isLoading = false,
            isPlaying = false,
            currentPositionMs = 0L,
            durationMs = index.durationMs,
            currentFrameIndex = 0,
            currentFrame = firstBitmap,
            index = index,
          )
          if (autoPlay) {
            playFrom(0L)
          }
        }
      }
    }
  }

  fun togglePlayPause() {
    val cur = _state.value
    if (cur.index == null || cur.isLoading) return
    if (cur.isPlaying) {
      pause()
    } else {
      val startMs = if (cur.currentPositionMs >= cur.durationMs - 50L) 0L else cur.currentPositionMs
      playFrom(startMs)
    }
  }

  fun pause() {
    stopPlaybackJobs()
    _state.update { it.copy(isPlaying = false) }
  }

  fun seekTo(positionMs: Long) {
    val cur = _state.value
    val index = cur.index ?: return
    val clamped = positionMs.coerceIn(0L, index.durationMs)
    val wasPlaying = cur.isPlaying
    stopPlaybackJobs()

    if (wasPlaying) {
      playFrom(clamped)
    } else {
      scope.launch {
        val source = byteSource ?: return@launch
        val frameIdx = index.frameIndexForTimeMs(clamped)
        val bitmap = decodeFrame(source, index, frameIdx)
        _state.update {
          it.copy(
            isPlaying = false,
            currentPositionMs = clamped,
            currentFrameIndex = frameIdx,
            currentFrame = bitmap ?: it.currentFrame,
          )
        }
      }
    }
  }

  fun toggleMute() {
    val nextMuted = !_state.value.isMuted
    _state.update { it.copy(isMuted = nextMuted) }
    val track = audioTrack
    if (track != null) {
      runCatching { track.setVolume(if (nextMuted) 0f else 1f) }
    }
  }

  fun release() {
    stopPlaybackJobs()
    closeSource()
    scope.cancel()
  }

  private fun playFrom(startMs: Long) {
    val index = _state.value.index ?: return
    val source = byteSource ?: return
    stopPlaybackJobs()

    _state.update { it.copy(isPlaying = true, currentPositionMs = startMs) }

    val startWallNanos = System.nanoTime()
    val startFrame = index.frameIndexForTimeMs(startMs)

    // 1. Video frame loop locked to real wall clock & idx1 timestamps
    videoJob = scope.launch {
      var frameIdx = startFrame
      while (isActive && frameIdx < index.videoFrames.size) {
        val frame = index.videoFrames[frameIdx]
        val frameTimeMs = frame.ptsMicros / 1000L
        val elapsedMs = (System.nanoTime() - startWallNanos) / 1_000_000L
        val targetPlaybackMs = startMs + elapsedMs

        if (frameTimeMs > targetPlaybackMs) {
          delay((frameTimeMs - targetPlaybackMs).coerceAtMost(100L))
          continue
        }

        // Skip late frames if decoding falls slightly behind on slower devices
        while (frameIdx + 1 < index.videoFrames.size) {
          val nextTimeMs = index.videoFrames[frameIdx + 1].ptsMicros / 1000L
          val nowMs = startMs + (System.nanoTime() - startWallNanos) / 1_000_000L
          if (nextTimeMs <= nowMs) frameIdx++ else break
        }

        val bitmap = decodeFrame(source, index, frameIdx)
        val currentMs = (index.videoFrames[frameIdx].ptsMicros / 1000L).coerceAtMost(index.durationMs)
        _state.update {
          it.copy(
            currentPositionMs = currentMs,
            currentFrameIndex = frameIdx,
            currentFrame = bitmap ?: it.currentFrame,
          )
        }
        frameIdx++
      }

      if (isActive) {
        _state.update {
          it.copy(
            isPlaying = false,
            currentPositionMs = index.durationMs,
          )
        }
      }
    }

    // 2. Audio PCM streaming loop (16 kHz mono 16-bit LE)
    val audioFmt = index.audio
    if (audioFmt != null && audioFmt.isPcm16 && index.audioChunks.isNotEmpty()) {
      audioJob = scope.launch {
        streamPcmAudio(source, index, startMs)
      }
    }
  }

  private fun streamPcmAudio(
    source: UriByteSource,
    index: AviContainerIndex,
    startMs: Long,
  ) {
    val audioFmt = index.audio ?: return
    val channelMask = if (audioFmt.channels == 1) {
      AudioFormat.CHANNEL_OUT_MONO
    } else {
      AudioFormat.CHANNEL_OUT_STEREO
    }
    val minBuf = AudioTrack.getMinBufferSize(
      audioFmt.sampleRateHz,
      channelMask,
      AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(4096)

    val track = runCatching {
      AudioTrack.Builder()
        .setAudioAttributes(
          AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build(),
        )
        .setAudioFormat(
          AudioFormat.Builder()
            .setSampleRate(audioFmt.sampleRateHz)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(channelMask)
            .build(),
        )
        .setBufferSizeInBytes(minBuf * 2)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()
    }.getOrNull() ?: return

    audioTrack = track
    try {
      track.setVolume(if (_state.value.isMuted) 0f else 1f)
      track.play()

      val bytesPerSample = audioFmt.blockAlign.coerceAtLeast(2)
      val targetSample = (startMs * audioFmt.sampleRateHz.toLong()) / 1000L

      for (chunk in index.audioChunks) {
        if (!scope.isActive || audioJob?.isActive != true) break
        val chunkEndSample = chunk.startSample + chunk.sampleCount.toLong()
        if (chunkEndSample <= targetSample) continue

        val pcm = AviDemuxer.readAudioChunk(source, chunk) ?: continue
        val skipSamples = (targetSample - chunk.startSample).coerceAtLeast(0L).toInt()
        val byteOffset = (skipSamples * bytesPerSample).coerceAtMost(pcm.size)
        val remaining = pcm.size - byteOffset
        if (remaining > 0) {
          track.write(pcm, byteOffset, remaining)
        }
      }
    } finally {
      runCatching { track.pause() }
      runCatching { track.flush() }
      runCatching { track.release() }
      if (audioTrack === track) audioTrack = null
    }
  }

  private fun decodeFrame(
    source: UriByteSource,
    index: AviContainerIndex,
    frameIdx: Int,
  ): ImageBitmap? {
    val frame = index.videoFrames.getOrNull(frameIdx) ?: return null
    if (frame.dataOffset == lastDecodedFrameOffset && lastDecodedBitmap != null) {
      return lastDecodedBitmap
    }
    val jpeg = AviDemuxer.readVideoFrameJpeg(source, frame) ?: return null
    val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.asImageBitmap() ?: return null
    lastDecodedFrameOffset = frame.dataOffset
    lastDecodedBitmap = bmp
    return bmp
  }

  private fun stopPlaybackJobs() {
    videoJob?.cancel()
    videoJob = null
    audioJob?.cancel()
    audioJob = null
    audioTrack?.let { track ->
      runCatching { track.pause() }
      runCatching { track.flush() }
      runCatching { track.release() }
    }
    audioTrack = null
  }

  private fun closeSource() {
    byteSource?.close()
    byteSource = null
    lastDecodedFrameOffset = -1L
    lastDecodedBitmap = null
  }
}
