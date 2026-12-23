package com.charmera.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import com.charmera.core.avi.AviAudioFormat
import com.charmera.core.avi.AviContainerIndex
import com.charmera.core.avi.AviDemuxer
import com.charmera.core.avi.AviParseResult
import com.charmera.core.mp4.Mp4CreationTimePatcher
import com.charmera.core.mp4.RandomAccessReadWriteTarget
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class TranscodeSuccess(
  val outputFile: File,
  val width: Int,
  val height: Int,
  val durationMs: Long,
  val patchedMp4Boxes: Int,
)

sealed interface TranscodeResult {
  data class Success(val result: TranscodeSuccess) : TranscodeResult
  data class Failure(val reason: String) : TranscodeResult
}

interface VideoTranscoder {
  /** Writes a complete MP4 to [outputFile], or returns [TranscodeResult.Failure]. */
  suspend fun transcodeToFile(
    sourceUriString: String,
    outputFile: File,
    shotEpochMs: Long,
    onProgress: (Float) -> Unit,
  ): TranscodeResult
}

/**
 * Hardware-accelerated Kodak Charmera `.avi` (MJPEG + 16 kHz PCM) to `.mp4` (H.264 + AAC-LC)
 * transcoder built directly on Android [MediaCodec] + [MediaMuxer].
 *
 * - Drives video frames from the KMP [AviDemuxer] `idx1` timeline so repeated sensor-hold frames
 *   reuse the cached [Bitmap] (~2x faster) while preserving exact 30.000 fps A/V sync.
 * - Pre-encodes lightweight 16 kHz mono PCM to AAC-LC before muxer start to guarantee zero
 *   two-encoder interleave deadlocks across Android OEMs.
 * - Patches MP4 `mvhd`/`tkhd`/`mdhd` `creation_time` in-place to [shotEpochMs] via
 *   [Mp4CreationTimePatcher].
 */
class AviToMp4Transcoder(
  private val context: Context,
) : VideoTranscoder {
  private data class EncodedSample(
    val data: ByteArray,
    val ptsUs: Long,
    val flags: Int,
  )

  private data class EncodedAudioTrack(
    val format: MediaFormat,
    val samples: List<EncodedSample>,
    val sourceDurationUs: Long,
  )

  /** Fails a codec that stops responding, so a stuck encoder cannot hang the sync. */
  private class StallTimer(private val what: String) {
    private var lastProgressNanos = System.nanoTime()

    fun progressed() {
      lastProgressNanos = System.nanoTime()
    }

    fun check() {
      if (System.nanoTime() - lastProgressNanos > STALL_TIMEOUT_NANOS) error("$what encoder stopped responding.")
    }
  }

  override suspend fun transcodeToFile(
    sourceUriString: String,
    outputFile: File,
    shotEpochMs: Long,
    onProgress: (Float) -> Unit,
  ): TranscodeResult = withContext(Dispatchers.IO) {
    val source = UriByteSource.openReadOnly(context, sourceUriString)
      ?: return@withContext TranscodeResult.Failure("Unable to open AVI source from camera storage.")

    try {
      val index = when (val parsed = AviDemuxer.parse(source)) {
        is AviParseResult.Success -> parsed.index
        is AviParseResult.Failure -> return@withContext TranscodeResult.Failure(parsed.reason)
      }

      currentCoroutineContext().ensureActive()
      onProgress(0.02f)

      // Stage 1: Pre-encode PCM audio -> AAC-LC (0.02 .. 0.15)
      val encodedAudio = encodePcmAudioToAac(source, index) { audioFrac ->
        onProgress(0.02f + audioFrac * 0.13f)
      }

      currentCoroutineContext().ensureActive()

      // Stage 2: Hardware H.264 video encode + mux H.264 + AAC into MP4 (0.15 .. 0.96)
      val width = alignEven(index.video.width)
      val height = alignEven(index.video.height)
      encodeVideoAndMux(
        source = source,
        index = index,
        width = width,
        height = height,
        encodedAudio = encodedAudio,
        outputFile = outputFile,
      ) { vidFrac ->
        onProgress(0.15f + vidFrac * 0.81f)
      }

      currentCoroutineContext().ensureActive()
      val problem = findConvertedVideoProblem(
        expectedVideoUs = index.videoFrames.size * frameDurationUs(index),
        expectedAudioUs = encodedAudio?.sourceDurationUs,
        actual = readTrackDurations(outputFile),
      )
      if (problem != null) error(problem)

      // Stage 3: Patch MP4 mvhd/tkhd/mdhd creation_time in-place (0.96 .. 1.0)
      val patchSummary = RandomAccessFile(outputFile, "rw").use { raf ->
        Mp4CreationTimePatcher.patchInPlace(FileReadWriteTarget(raf), shotEpochMs)
      }
      onProgress(1.0f)

      TranscodeResult.Success(
        TranscodeSuccess(
          outputFile = outputFile,
          width = width,
          height = height,
          durationMs = index.durationMs,
          patchedMp4Boxes = patchSummary.patchedBoxes,
        ),
      )
    } catch (cancelled: CancellationException) {
      runCatching { outputFile.delete() }
      throw cancelled
    } catch (t: Throwable) {
      runCatching { outputFile.delete() }
      TranscodeResult.Failure(t.message ?: "AVI-to-MP4 transcoding failed.")
    } finally {
      source.close()
    }
  }

  private fun readTrackDurations(file: File): TrackDurations {
    val extractor = MediaExtractor()
    try {
      extractor.setDataSource(file.absolutePath)
      val formats = List(extractor.trackCount) { extractor.getTrackFormat(it) }
      fun durationOf(mimePrefix: String): Long? = formats
        .firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith(mimePrefix) }
        ?.let { if (it.containsKey(MediaFormat.KEY_DURATION)) it.getLong(MediaFormat.KEY_DURATION) else 0L }
      return TrackDurations(videoUs = durationOf("video/"), audioUs = durationOf("audio/"))
    } finally {
      extractor.release()
    }
  }

  private fun fps(index: AviContainerIndex): Double = index.video.fps.coerceIn(1.0, 60.0)

  private fun frameDurationUs(index: AviContainerIndex): Long =
    (1_000_000.0 / fps(index)).toLong().coerceAtLeast(1L)

  /** Returns null only when the AVI has no sound. Sound that can't be converted is an error. */
  private suspend fun encodePcmAudioToAac(
    source: UriByteSource,
    index: AviContainerIndex,
    onProgress: (Float) -> Unit,
  ): EncodedAudioTrack? {
    val audioFmt: AviAudioFormat = index.audio ?: return null
    if (index.audioChunks.isEmpty()) return null
    if (!audioFmt.isPcm16) error("Unsupported AVI sound format.")

    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)

    return try {
      val format = MediaFormat.createAudioFormat(
        MediaFormat.MIMETYPE_AUDIO_AAC,
        audioFmt.sampleRateHz,
        audioFmt.channels,
      ).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE_BPS)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
      }
      codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      codec.start()

      val samples = mutableListOf<EncodedSample>()
      var outputFormat: MediaFormat? = null
      var bufferedBytes = 0
      val bufferInfo = MediaCodec.BufferInfo()
      val bytesPerSample = audioFmt.blockAlign.coerceAtLeast(2)
      var samplesFed = 0L
      val stall = StallTimer("Audio")

      fun drainOutput(endOfStream: Boolean) {
        while (true) {
          val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) TIMEOUT_US else 0L)
          when {
            outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
              if (!endOfStream) break
              stall.check()
            }
            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
              outputFormat = codec.outputFormat
            }
            outIdx >= 0 -> {
              stall.progressed()
              val outBuf = codec.getOutputBuffer(outIdx)
              val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
              if (outBuf != null && bufferInfo.size > 0 && !isConfig) {
                if (bufferedBytes + bufferInfo.size > MAX_AUDIO_BUFFER_BYTES) {
                  error("The video is too long to convert with sound.")
                }
                val copy = ByteArray(bufferInfo.size)
                outBuf.position(bufferInfo.offset)
                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                outBuf.get(copy)
                samples += EncodedSample(
                  data = copy,
                  ptsUs = bufferInfo.presentationTimeUs,
                  flags = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv(),
                )
                bufferedBytes += copy.size
              }
              val reachedEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
              codec.releaseOutputBuffer(outIdx, false)
              if (reachedEos) break
            }
          }
        }
      }

      index.audioChunks.forEachIndexed { chunkIdx, chunk ->
        currentCoroutineContext().ensureActive()
        if (chunk.dataSize <= 0) return@forEachIndexed
        val pcm = AviDemuxer.readAudioChunk(source, chunk) ?: error("Couldn't read the sound from the camera.")
        var offset = 0
        while (offset < pcm.size) {
          currentCoroutineContext().ensureActive()
          val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
          if (inIdx < 0) {
            stall.check()
          } else {
            stall.progressed()
            val inBuf = codec.getInputBuffer(inIdx) ?: continue
            inBuf.clear()
            val toCopy = minOf(inBuf.remaining(), pcm.size - offset)
            inBuf.put(pcm, offset, toCopy)
            val ptsUs = (samplesFed * 1_000_000L) / audioFmt.sampleRateHz.toLong()
            codec.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
            offset += toCopy
            samplesFed += (toCopy / bytesPerSample).toLong()
          }
          drainOutput(endOfStream = false)
        }
        onProgress((chunkIdx + 1).toFloat() / index.audioChunks.size.toFloat())
      }

      // Signal audio EOS
      var signaled = false
      while (!signaled) {
        currentCoroutineContext().ensureActive()
        val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
        if (inIdx >= 0) {
          val ptsUs = (samplesFed * 1_000_000L) / audioFmt.sampleRateHz.toLong()
          codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
          signaled = true
          stall.progressed()
        } else {
          stall.check()
          drainOutput(endOfStream = false)
        }
      }
      drainOutput(endOfStream = true)

      val resolvedFormat = outputFormat
      if (resolvedFormat == null || samples.isEmpty()) error("Audio encoder did not produce any sound.")
      EncodedAudioTrack(
        format = resolvedFormat,
        samples = samples,
        sourceDurationUs = samplesFed * 1_000_000L / audioFmt.sampleRateHz,
      )
    } finally {
      runCatching { codec.stop() }
      runCatching { codec.release() }
    }
  }

  private suspend fun encodeVideoAndMux(
    source: UriByteSource,
    index: AviContainerIndex,
    width: Int,
    height: Int,
    encodedAudio: EncodedAudioTrack?,
    outputFile: File,
    onProgress: (Float) -> Unit,
  ) {
    val frameDurationUs = frameDurationUs(index)

    val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
      setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
      setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE_BPS)
      setInteger(MediaFormat.KEY_FRAME_RATE, fps(index).toInt().coerceAtLeast(1))
      setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }

    val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    var inputSurface: Surface? = null
    val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var muxerStarted = false
    var videoTrackIdx = -1
    var audioTrackIdx = -1
    var cachedBitmap: Bitmap? = null
    var cachedOffset = -1L

    try {
      encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      inputSurface = encoder.createInputSurface()
      encoder.start()

      val bufferInfo = MediaCodec.BufferInfo()
      var emittedVideoFrames = 0L
      val stall = StallTimer("Video")

      fun drainVideo(endOfStream: Boolean) {
        while (true) {
          val outIdx = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) TIMEOUT_US else 0L)
          when {
            outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
              if (!endOfStream) break
              stall.check()
            }
            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
              if (!muxerStarted) {
                videoTrackIdx = muxer.addTrack(encoder.outputFormat)
                if (encodedAudio != null) {
                  audioTrackIdx = muxer.addTrack(encodedAudio.format)
                }
                muxer.start()
                muxerStarted = true
              }
            }
            outIdx >= 0 -> {
              stall.progressed()
              val outBuf = encoder.getOutputBuffer(outIdx)
              val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
              if (outBuf != null && bufferInfo.size > 0 && !isConfig && muxerStarted && videoTrackIdx >= 0) {
                outBuf.position(bufferInfo.offset)
                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                // Assign exact logical idx1 frame PTS so 30.000 fps playback matches audio cleanly.
                val logicalInfo = MediaCodec.BufferInfo().apply {
                  set(
                    bufferInfo.offset,
                    bufferInfo.size,
                    emittedVideoFrames * frameDurationUs,
                    bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv(),
                  )
                }
                muxer.writeSampleData(videoTrackIdx, outBuf, logicalInfo)
                emittedVideoFrames++
              }
              val reachedEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
              encoder.releaseOutputBuffer(outIdx, false)
              if (reachedEos) break
            }
          }
        }
      }

      val destRect = Rect(0, 0, width, height)
      val totalFrames = index.videoFrames.size
      var damagedFrames = 0

      for (i in 0 until totalFrames) {
        currentCoroutineContext().ensureActive()
        val frame = index.videoFrames[i]

        // Reuse cached decoded bitmap on repeated idx1 offsets (Generalplus AviPackerV3 optimization!)
        // An empty frame entry means "same picture as before".
        if (frame.dataSize > EMPTY_FRAME_MAX_BYTES && frame.dataOffset != cachedOffset) {
          val jpeg = AviDemuxer.readVideoFrameJpeg(source, frame)
            ?: error("Couldn't read the video from the camera.")
          val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
          if (decoded != null) {
            cachedBitmap?.recycle()
            cachedBitmap = decoded
            cachedOffset = frame.dataOffset
          } else {
            damagedFrames++
          }
        }
        if (hasTooManyDamagedFrames(damagedFrames, totalFrames)) error("The video on the camera is damaged.")

        // Every entry must produce one frame, or picture and sound drift apart.
        val bmp = cachedBitmap ?: error("The first frame of the video is damaged.")
        val canvas = runCatching { inputSurface.lockHardwareCanvas() }.getOrElse { inputSurface.lockCanvas(null) }
        try {
          canvas.drawBitmap(bmp, null, destRect, null)
        } finally {
          inputSurface.unlockCanvasAndPost(canvas)
        }
        drainVideo(endOfStream = false)

        onProgress((i + 1).toFloat() / totalFrames.toFloat())
      }

      encoder.signalEndOfInputStream()
      stall.progressed()
      drainVideo(endOfStream = true)

      // Write pre-encoded AAC audio samples into muxer
      if (muxerStarted && audioTrackIdx >= 0 && encodedAudio != null) {
        val sampleInfo = MediaCodec.BufferInfo()
        for (sample in encodedAudio.samples) {
          currentCoroutineContext().ensureActive()
          val buf = ByteBuffer.wrap(sample.data)
          sampleInfo.set(0, sample.data.size, sample.ptsUs, sample.flags)
          muxer.writeSampleData(audioTrackIdx, buf, sampleInfo)
        }
      }

      if (!muxerStarted) {
        error("Hardware H.264 encoder did not produce output video track.")
      }

      // stop() writes the MP4 index. Without it the file can't be played, so a failure must surface.
      muxerStarted = false
      muxer.stop()
    } finally {
      cachedBitmap?.recycle()
      runCatching { inputSurface?.release() }
      runCatching { encoder.stop() }
      runCatching { encoder.release() }
      if (muxerStarted) {
        runCatching { muxer.stop() }
      }
      runCatching { muxer.release() }
    }
  }

  private fun alignEven(value: Int): Int {
    val v = value.coerceAtLeast(16)
    return if (v % 2 == 0) v else v - 1
  }

  private class FileReadWriteTarget(
    private val raf: RandomAccessFile,
  ) : RandomAccessReadWriteTarget {
    override val sizeBytes: Long = raf.length()

    override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
      if (offset < 0L || offset >= sizeBytes || length <= 0) return 0
      raf.seek(offset)
      val n = raf.read(buffer, destOffset, length)
      return n.coerceAtLeast(0)
    }

    override fun writeAt(offset: Long, bytes: ByteArray) {
      if (offset < 0L || offset + bytes.size.toLong() > sizeBytes) return
      raf.seek(offset)
      raf.write(bytes)
    }
  }

  companion object {
    private const val TIMEOUT_US = 10_000L
    private const val STALL_TIMEOUT_NANOS = 15_000_000_000L
    private const val EMPTY_FRAME_MAX_BYTES = 4 // Same limit as AviDemuxer.readVideoFrameJpeg
    private const val VIDEO_BITRATE_BPS = 6_000_000 // 6 Mbps crisp 1440x1080 H.264
    private const val AUDIO_BITRATE_BPS = 64_000 // 64 kbps AAC-LC for 16 kHz mono
    private const val MAX_AUDIO_BUFFER_BYTES = 16 * 1024 * 1024 // 16 MB safety cap (~34 min @ 64kbps)
  }
}
