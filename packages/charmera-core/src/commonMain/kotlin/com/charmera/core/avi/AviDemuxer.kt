package com.charmera.core.avi

/**
 * Pure Kotlin Multiplatform bounds-checked RIFF/AVI demuxer tuned for the Kodak Charmera
 * (`Generalplus AviPackerV3`, verified on `DCIM/MOVI0004.avi` in docs/HARDWARE.md §5).
 *
 * Key hardware behavior handled:
 * - Drives video frame timing from `idx1` so repeated `movi` offsets (sensor frame holds padding
 *   ~13fps capture to 30.000fps) keep exact A/V sync and flag `isDuplicateOfPrevious = true` for
 *   fast cached-frame reuse during playback & MP4 transcoding.
 * - Falls back cleanly to sequential `movi` scanning (skipping `JUNK` chunks) if `idx1` is absent.
 * - Trims Generalplus trailing alignment bytes (~16B) after JPEG EOI (`0xFFD9`) when reading frames.
 * - Surfaces hardcoded `LIST INFO / ICRD` (e.g. `2010-06-29`) strictly for diagnostics, never as shot date.
 */
object AviDemuxer {
  private const val MAX_IDX1_ENTRIES = 500_000
  private const val MAX_VIDEO_FRAME_BYTES = 8 * 1024 * 1024 // 8 MB per JPEG frame cap
  private const val MAX_AUDIO_CHUNK_BYTES = 4 * 1024 * 1024 // 4 MB per PCM chunk cap
  private const val MAX_MOVI_CHUNKS_FALLBACK = 500_000

  fun parse(source: RandomAccessByteSource): AviParseResult {
    val fileSize = source.sizeBytes
    if (fileSize < 12L) {
      return AviParseResult.Failure("File too small to be a valid AVI ($fileSize bytes).")
    }

    val riffHdr = readExact(source, 0L, 12)
      ?: return AviParseResult.Failure("Unable to read RIFF header.")
    val riffId = ascii4(riffHdr, 0)
    val riffDeclaredSize = readU32LE(riffHdr, 4)
    val formType = ascii4(riffHdr, 8)

    if (riffId != "RIFF" || formType != "AVI ") {
      return AviParseResult.Failure("Not a valid RIFF/AVI container (header='$riffId'/'$formType').")
    }

    val effectiveEnd = minOf(fileSize, safeAdd(8L, riffDeclaredSize).coerceAtLeast(12L))

    var avihWidth = 0
    var avihHeight = 0
    var avihUsPerFrame = 33_333L
    var avihTotalFrames = 0

    var videoFormat: AviVideoFormat? = null
    var audioFormat: AviAudioFormat? = null
    var muxerSignature: String? = null
    var ignoredIcrd: String? = null

    var moviDataStart = -1L
    var moviDataEnd = -1L
    var idx1DataStart = -1L
    var idx1DataSize = 0L

    var pos = 12L
    val chunkHdr = ByteArray(8)
    val listTypeBuf = ByteArray(4)

    while (pos + 8L <= effectiveEnd) {
      if (source.readAt(pos, chunkHdr, 0, 8) < 8) break
      val cid = ascii4(chunkHdr, 0)
      val csz = readU32LE(chunkHdr, 4)
      val dataStart = pos + 8L
      val dataEnd = safeAdd(dataStart, csz).coerceAtMost(effectiveEnd)
      val nextPos = safeAdd(dataStart, csz + (csz and 1L))
      if (nextPos <= pos) break

      when (cid) {
        "LIST" -> {
          if (csz >= 4L && source.readAt(dataStart, listTypeBuf, 0, 4) == 4) {
            val listType = ascii4(listTypeBuf, 0)
            when (listType) {
              "hdrl" -> {
                val hdrl = parseHdrl(source, dataStart + 4L, dataEnd)
                avihWidth = hdrl.avihWidth
                avihHeight = hdrl.avihHeight
                avihUsPerFrame = hdrl.avihUsPerFrame
                avihTotalFrames = hdrl.avihTotalFrames
                videoFormat = hdrl.videoFormat
                audioFormat = hdrl.audioFormat
                if (hdrl.muxerSignature != null) muxerSignature = hdrl.muxerSignature
              }
              "movi" -> {
                moviDataStart = dataStart + 4L
                moviDataEnd = dataEnd
              }
              "INFO" -> {
                val infoIcrd = parseInfoIcrd(source, dataStart + 4L, dataEnd)
                if (infoIcrd != null) ignoredIcrd = infoIcrd
              }
            }
          }
        }
        "idx1" -> {
          idx1DataStart = dataStart
          idx1DataSize = (dataEnd - dataStart).coerceAtLeast(0L)
        }
      }

      pos = nextPos
    }

    if (moviDataStart < 0L || moviDataEnd <= moviDataStart) {
      return AviParseResult.Failure("AVI container missing 'movi' media list.")
    }

    val resolvedVideo = videoFormat ?: AviVideoFormat(
      width = avihWidth,
      height = avihHeight,
      fps = if (avihUsPerFrame > 0L) 1_000_000.0 / avihUsPerFrame.toDouble() else 30.0,
      scale = 1,
      rate = if (avihUsPerFrame > 0L) (1_000_000L / avihUsPerFrame).toInt().coerceAtLeast(1) else 30,
      fourCc = "MJPG",
      declaredFrames = avihTotalFrames,
    )

    if (resolvedVideo.width <= 0 || resolvedVideo.height <= 0) {
      return AviParseResult.Failure("AVI video stream has invalid dimensions (${resolvedVideo.width}x${resolvedVideo.height}).")
    }

    val bytesPerSample = audioFormat?.blockAlign?.takeIf { it > 0 } ?: 2

    val parsedTimeline = if (idx1DataStart >= 0L && idx1DataSize >= 16L) {
      parseIdx1Timeline(
        source = source,
        idx1Start = idx1DataStart,
        idx1Size = idx1DataSize,
        moviDataStart = moviDataStart,
        moviDataEnd = moviDataEnd,
        fps = resolvedVideo.fps,
        bytesPerSample = bytesPerSample,
      )
    } else {
      null
    }

    val timeline = if (parsedTimeline != null && parsedTimeline.videoFrames.isNotEmpty()) {
      parsedTimeline
    } else {
      scanMoviFallback(
        source = source,
        moviDataStart = moviDataStart,
        moviDataEnd = moviDataEnd,
        fps = resolvedVideo.fps,
        bytesPerSample = bytesPerSample,
      )
    }

    if (timeline.videoFrames.isEmpty()) {
      return AviParseResult.Failure("AVI container contains zero decodable video frames.")
    }

    val videoDurationMs = ((timeline.videoFrames.size.toDouble() / resolvedVideo.fps) * 1000.0).toLong()
    val audioDurationMs = if (audioFormat != null && audioFormat.sampleRateHz > 0 && bytesPerSample > 0) {
      val totalSamples = timeline.totalAudioBytes / bytesPerSample.toLong()
      (totalSamples * 1000L) / audioFormat.sampleRateHz.toLong()
    } else {
      0L
    }

    return AviParseResult.Success(
      AviContainerIndex(
        video = resolvedVideo,
        audio = audioFormat,
        videoFrames = timeline.videoFrames,
        uniquePhysicalVideoFrames = timeline.uniquePhysicalFrames,
        audioChunks = timeline.audioChunks,
        totalAudioBytes = timeline.totalAudioBytes,
        durationMs = maxOf(videoDurationMs, audioDurationMs),
        usedIdx1Timeline = timeline.usedIdx1,
        muxerSignature = muxerSignature,
        ignoredContainerIcrd = ignoredIcrd,
      ),
    )
  }

  /**
   * Reads a single MJPEG video frame and trims any Generalplus trailing alignment bytes
   * after the JPEG EOI (`0xFF 0xD9`) marker.
   */
  fun readVideoFrameJpeg(
    source: RandomAccessByteSource,
    frame: AviFrameEntry,
  ): ByteArray? {
    if (frame.dataSize <= 4 || frame.dataSize > MAX_VIDEO_FRAME_BYTES) return null
    val raw = readExact(source, frame.dataOffset, frame.dataSize) ?: return null
    return trimTrailingPaddingAfterEoi(raw)
  }

  fun extractFirstThumbnailJpeg(
    source: RandomAccessByteSource,
    index: AviContainerIndex,
  ): ByteArray? {
    val first = index.videoFrames.firstOrNull() ?: return null
    return readVideoFrameJpeg(source, first)
  }

  fun readAudioChunk(
    source: RandomAccessByteSource,
    chunk: AviAudioChunk,
  ): ByteArray? {
    if (chunk.dataSize <= 0 || chunk.dataSize > MAX_AUDIO_CHUNK_BYTES) return null
    return readExact(source, chunk.dataOffset, chunk.dataSize)
  }

  internal fun trimTrailingPaddingAfterEoi(jpeg: ByteArray): ByteArray {
    // Search backwards from EOF for 0xFF 0xD9 (EOI). Real Charmera frames have ~16 trailing padding bytes.
    for (i in jpeg.size - 2 downTo 2) {
      if ((jpeg[i].toInt() and 0xFF) == 0xFF && (jpeg[i + 1].toInt() and 0xFF) == 0xD9) {
        val cleanLen = i + 2
        return if (cleanLen == jpeg.size) jpeg else jpeg.copyOf(cleanLen)
      }
    }
    return jpeg
  }

  private data class HdrlInfo(
    val avihWidth: Int = 0,
    val avihHeight: Int = 0,
    val avihUsPerFrame: Long = 33_333L,
    val avihTotalFrames: Int = 0,
    val videoFormat: AviVideoFormat? = null,
    val audioFormat: AviAudioFormat? = null,
    val muxerSignature: String? = null,
  )

  private fun parseHdrl(source: RandomAccessByteSource, start: Long, end: Long): HdrlInfo {
    var width = 0
    var height = 0
    var usPerFrame = 33_333L
    var totalFrames = 0
    var videoFormat: AviVideoFormat? = null
    var audioFormat: AviAudioFormat? = null
    var muxerSig: String? = null

    var pos = start
    val hdr = ByteArray(8)
    while (pos + 8L <= end) {
      if (source.readAt(pos, hdr, 0, 8) < 8) break
      val cid = ascii4(hdr, 0)
      val csz = readU32LE(hdr, 4)
      val dataStart = pos + 8L
      val dataEnd = safeAdd(dataStart, csz).coerceAtMost(end)
      val nextPos = safeAdd(dataStart, csz + (csz and 1L))
      if (nextPos <= pos) break

      when (cid) {
        "avih" -> {
          if (dataEnd - dataStart >= 40L) {
            val avih = readExact(source, dataStart, 40)
            if (avih != null) {
              usPerFrame = readU32LE(avih, 0).takeIf { it > 0L } ?: 33_333L
              totalFrames = readU32LE(avih, 16).toInt().coerceAtLeast(0)
              width = readU32LE(avih, 32).toInt().coerceAtLeast(0)
              height = readU32LE(avih, 36).toInt().coerceAtLeast(0)
            }
          }
        }
        "LIST" -> {
          if (csz >= 4L) {
            val ltype = readExact(source, dataStart, 4)?.let { ascii4(it, 0) }
            if (ltype == "strl") {
              val (v, a) = parseStrl(source, dataStart + 4L, dataEnd, width, height, usPerFrame)
              if (v != null && videoFormat == null) videoFormat = v
              if (a != null && audioFormat == null) audioFormat = a
            }
          }
        }
        "JUNK" -> {
          val sampleLen = (dataEnd - dataStart).coerceAtMost(128L).toInt()
          if (sampleLen > 0 && muxerSig == null) {
            val txt = readExact(source, dataStart, sampleLen)
              ?.decodeToString()
              ?.substringBefore('\u0000')
              ?.trim()
              ?.takeIf { it.length >= 6 && it.all { ch -> ch.code in 0x20..0x7E } }
            if (txt != null) muxerSig = txt
          }
        }
      }
      pos = nextPos
    }

    return HdrlInfo(
      avihWidth = width,
      avihHeight = height,
      avihUsPerFrame = usPerFrame,
      avihTotalFrames = totalFrames,
      videoFormat = videoFormat,
      audioFormat = audioFormat,
      muxerSignature = muxerSig,
    )
  }

  private fun parseStrl(
    source: RandomAccessByteSource,
    start: Long,
    end: Long,
    fallbackWidth: Int,
    fallbackHeight: Int,
    fallbackUsPerFrame: Long,
  ): Pair<AviVideoFormat?, AviAudioFormat?> {
    var streamType: String? = null
    var handler = ""
    var scale = 1
    var rate = 30
    var length = 0

    var video: AviVideoFormat? = null
    var audio: AviAudioFormat? = null

    var pos = start
    val hdr = ByteArray(8)
    while (pos + 8L <= end) {
      if (source.readAt(pos, hdr, 0, 8) < 8) break
      val cid = ascii4(hdr, 0)
      val csz = readU32LE(hdr, 4)
      val dataStart = pos + 8L
      val dataEnd = safeAdd(dataStart, csz).coerceAtMost(end)
      val nextPos = safeAdd(dataStart, csz + (csz and 1L))
      if (nextPos <= pos) break

      when (cid) {
        "strh" -> {
          if (dataEnd - dataStart >= 36L) {
            val strh = readExact(source, dataStart, 36)
            if (strh != null) {
              streamType = ascii4(strh, 0)
              handler = ascii4(strh, 4)
              scale = readU32LE(strh, 20).toInt().coerceAtLeast(1)
              rate = readU32LE(strh, 24).toInt().coerceAtLeast(1)
              length = readU32LE(strh, 32).toInt().coerceAtLeast(0)
            }
          }
        }
        "strf" -> {
          when (streamType) {
            "vids" -> {
              if (dataEnd - dataStart >= 24L) {
                val strf = readExact(source, dataStart, 24)
                if (strf != null) {
                  val w = readI32LE(strf, 4).let { if (it > 0) it else fallbackWidth }
                  val h = kotlin.math.abs(readI32LE(strf, 8)).let { if (it > 0) it else fallbackHeight }
                  val comp = ascii4(strf, 16).ifBlank { handler.uppercase() }
                  val fps = if (scale > 0 && rate > 0) {
                    rate.toDouble() / scale.toDouble()
                  } else {
                    1_000_000.0 / fallbackUsPerFrame.toDouble()
                  }
                  video = AviVideoFormat(
                    width = w,
                    height = h,
                    fps = fps.coerceIn(1.0, 240.0),
                    scale = scale,
                    rate = rate,
                    fourCc = comp.uppercase(),
                    declaredFrames = length,
                  )
                }
              }
            }
            "auds" -> {
              if (dataEnd - dataStart >= 16L) {
                val strf = readExact(source, dataStart, 16)
                if (strf != null) {
                  val formatTag = readU16LE(strf, 0)
                  val channels = readU16LE(strf, 2)
                  val sampleRate = readU32LE(strf, 4).toInt().coerceAtLeast(0)
                  val avgBps = readU32LE(strf, 8).toInt().coerceAtLeast(0)
                  val blockAlign = readU16LE(strf, 12)
                  val bitsPerSample = readU16LE(strf, 14)
                  audio = AviAudioFormat(
                    formatTag = formatTag,
                    channels = channels,
                    sampleRateHz = sampleRate,
                    bitsPerSample = bitsPerSample,
                    blockAlign = blockAlign,
                    avgBytesPerSec = avgBps,
                  )
                }
              }
            }
          }
        }
      }
      pos = nextPos
    }
    return video to audio
  }

  private fun parseInfoIcrd(source: RandomAccessByteSource, start: Long, end: Long): String? {
    var pos = start
    val hdr = ByteArray(8)
    while (pos + 8L <= end) {
      if (source.readAt(pos, hdr, 0, 8) < 8) break
      val cid = ascii4(hdr, 0)
      val csz = readU32LE(hdr, 4)
      val dataStart = pos + 8L
      val dataEnd = safeAdd(dataStart, csz).coerceAtMost(end)
      val nextPos = safeAdd(dataStart, csz + (csz and 1L))
      if (nextPos <= pos) break

      if (cid == "ICRD") {
        val len = (dataEnd - dataStart).coerceAtMost(64L).toInt()
        if (len > 0) {
          return readExact(source, dataStart, len)
            ?.decodeToString()
            ?.trimEnd('\u0000')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        }
      }
      pos = nextPos
    }
    return null
  }

  private data class ParsedTimeline(
    val videoFrames: List<AviFrameEntry>,
    val uniquePhysicalFrames: Int,
    val audioChunks: List<AviAudioChunk>,
    val totalAudioBytes: Long,
    val usedIdx1: Boolean,
  )

  private fun parseIdx1Timeline(
    source: RandomAccessByteSource,
    idx1Start: Long,
    idx1Size: Long,
    moviDataStart: Long,
    moviDataEnd: Long,
    fps: Double,
    bytesPerSample: Int,
  ): ParsedTimeline? {
    val entryCount = (idx1Size / 16L).coerceAtMost(MAX_IDX1_ENTRIES.toLong()).toInt()
    if (entryCount <= 0) return null

    // Read idx1 in chunks (64 KB buffer = 4096 entries per read) to minimize syscalls.
    val moviBaseForRelative = moviDataStart - 4L // Points to the 'movi' fourCC inside LIST header!
    var offsetModeResolved = false
    var useRelativeToMovi = true

    val frames = ArrayList<AviFrameEntry>(entryCount)
    val audioChunks = ArrayList<AviAudioChunk>()
    val uniqueOffsets = HashSet<Long>()
    var prevVideoOffset = -1L
    var prevVideoSize = -1
    var totalAudioBytes = 0L
    var cumulativeSamples = 0L

    val batchBytes = ByteArray(4096 * 16)
    val probeBuf = ByteArray(4)
    var remaining = entryCount
    var cursor = idx1Start

    while (remaining > 0) {
      val batchCount = minOf(remaining, 4096)
      val toRead = batchCount * 16
      val got = source.readAt(cursor, batchBytes, 0, toRead)
      if (got < 16) break
      val actualCount = got / 16

      for (i in 0 until actualCount) {
        val off = i * 16
        val chunkId = ascii4(batchBytes, off)
        val rawOffset = readU32LE(batchBytes, off + 8)
        val rawSize = readU32LE(batchBytes, off + 12)

        val isVideo = isVideoChunkId(chunkId)
        val isAudio = isAudioChunkId(chunkId)
        if (!isVideo && !isAudio) continue

        if (!offsetModeResolved) {
          val relHeaderPos = safeAdd(moviBaseForRelative, rawOffset)
          val matchesRelative = relHeaderPos >= moviDataStart &&
            relHeaderPos + 8L <= moviDataEnd &&
            source.readAt(relHeaderPos, probeBuf, 0, 4) == 4 &&
            ascii4(probeBuf, 0) == chunkId
          useRelativeToMovi = matchesRelative
          offsetModeResolved = true
        }

        val chunkHeaderPos = if (useRelativeToMovi) safeAdd(moviBaseForRelative, rawOffset) else rawOffset
        val payloadOffset = safeAdd(chunkHeaderPos, 8L)
        if (payloadOffset < moviDataStart || safeAdd(payloadOffset, rawSize) > moviDataEnd) {
          continue
        }

        if (isVideo) {
          if (rawSize == 0L || rawSize > MAX_VIDEO_FRAME_BYTES.toLong()) continue
          val sizeInt = rawSize.toInt()
          val frameIdx = frames.size
          val ptsMicros = ((frameIdx.toDouble() * 1_000_000.0) / fps).toLong()
          val isDup = payloadOffset == prevVideoOffset && sizeInt == prevVideoSize
          frames += AviFrameEntry(
            frameIndex = frameIdx,
            dataOffset = payloadOffset,
            dataSize = sizeInt,
            ptsMicros = ptsMicros,
            isDuplicateOfPrevious = isDup,
          )
          uniqueOffsets += payloadOffset
          prevVideoOffset = payloadOffset
          prevVideoSize = sizeInt
        } else {
          if (rawSize == 0L || rawSize > MAX_AUDIO_CHUNK_BYTES.toLong()) continue
          val sizeInt = rawSize.toInt()
          val sampleCount = sizeInt / bytesPerSample.coerceAtLeast(1)
          audioChunks += AviAudioChunk(
            chunkIndex = audioChunks.size,
            dataOffset = payloadOffset,
            dataSize = sizeInt,
            startSample = cumulativeSamples,
            sampleCount = sampleCount,
          )
          cumulativeSamples += sampleCount.toLong()
          totalAudioBytes += sizeInt.toLong()
        }
      }

      remaining -= actualCount
      cursor += (actualCount * 16).toLong()
      if (actualCount < batchCount) break
    }

    return ParsedTimeline(
      videoFrames = frames,
      uniquePhysicalFrames = uniqueOffsets.size,
      audioChunks = audioChunks,
      totalAudioBytes = totalAudioBytes,
      usedIdx1 = true,
    )
  }

  private fun scanMoviFallback(
    source: RandomAccessByteSource,
    moviDataStart: Long,
    moviDataEnd: Long,
    fps: Double,
    bytesPerSample: Int,
  ): ParsedTimeline {
    val frames = ArrayList<AviFrameEntry>()
    val audioChunks = ArrayList<AviAudioChunk>()
    var totalAudioBytes = 0L
    var cumulativeSamples = 0L

    var pos = moviDataStart
    val hdr = ByteArray(8)
    var seen = 0

    while (pos + 8L <= moviDataEnd && seen < MAX_MOVI_CHUNKS_FALLBACK) {
      if (source.readAt(pos, hdr, 0, 8) < 8) break
      val cid = ascii4(hdr, 0)
      val csz = readU32LE(hdr, 4)
      val payloadOffset = pos + 8L
      val nextPos = safeAdd(payloadOffset, csz + (csz and 1L))
      if (nextPos <= pos) break
      seen++

      if (safeAdd(payloadOffset, csz) <= moviDataEnd) {
        if (isVideoChunkId(cid) && csz in 1L..MAX_VIDEO_FRAME_BYTES.toLong()) {
          val frameIdx = frames.size
          frames += AviFrameEntry(
            frameIndex = frameIdx,
            dataOffset = payloadOffset,
            dataSize = csz.toInt(),
            ptsMicros = ((frameIdx.toDouble() * 1_000_000.0) / fps).toLong(),
            isDuplicateOfPrevious = false,
          )
        } else if (isAudioChunkId(cid) && csz in 1L..MAX_AUDIO_CHUNK_BYTES.toLong()) {
          val sizeInt = csz.toInt()
          val sampleCount = sizeInt / bytesPerSample.coerceAtLeast(1)
          audioChunks += AviAudioChunk(
            chunkIndex = audioChunks.size,
            dataOffset = payloadOffset,
            dataSize = sizeInt,
            startSample = cumulativeSamples,
            sampleCount = sampleCount,
          )
          cumulativeSamples += sampleCount.toLong()
          totalAudioBytes += sizeInt.toLong()
        }
      }
      pos = nextPos
    }

    return ParsedTimeline(
      videoFrames = frames,
      uniquePhysicalFrames = frames.size,
      audioChunks = audioChunks,
      totalAudioBytes = totalAudioBytes,
      usedIdx1 = false,
    )
  }

  private fun isVideoChunkId(id: String): Boolean =
    id.length == 4 && id[0].isDigit() && id[1].isDigit() &&
      ((id[2] == 'd' && (id[3] == 'c' || id[3] == 'b')) || (id[2] == 'D' && (id[3] == 'C' || id[3] == 'B')))

  private fun isAudioChunkId(id: String): Boolean =
    id.length == 4 && id[0].isDigit() && id[1].isDigit() &&
      ((id[2] == 'w' && id[3] == 'b') || (id[2] == 'W' && id[3] == 'B'))

  private fun readExact(source: RandomAccessByteSource, offset: Long, length: Int): ByteArray? {
    if (length <= 0 || offset < 0L || offset + length.toLong() > source.sizeBytes) return null
    val buf = ByteArray(length)
    var readTotal = 0
    while (readTotal < length) {
      val n = source.readAt(offset + readTotal.toLong(), buf, readTotal, length - readTotal)
      if (n <= 0) return null
      readTotal += n
    }
    return buf
  }

  private fun ascii4(buf: ByteArray, offset: Int): String =
    charArrayOf(
      (buf[offset].toInt() and 0xFF).toChar(),
      (buf[offset + 1].toInt() and 0xFF).toChar(),
      (buf[offset + 2].toInt() and 0xFF).toChar(),
      (buf[offset + 3].toInt() and 0xFF).toChar(),
    ).concatToString()

  private fun readU16LE(buf: ByteArray, offset: Int): Int =
    (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)

  private fun readU32LE(buf: ByteArray, offset: Int): Long =
    (buf[offset].toInt() and 0xFF).toLong() or
      ((buf[offset + 1].toInt() and 0xFF).toLong() shl 8) or
      ((buf[offset + 2].toInt() and 0xFF).toLong() shl 16) or
      ((buf[offset + 3].toInt() and 0xFF).toLong() shl 24)

  private fun readI32LE(buf: ByteArray, offset: Int): Int = readU32LE(buf, offset).toInt()

  private fun safeAdd(a: Long, b: Long): Long {
    val sum = a + b
    return if (sum < a) Long.MAX_VALUE else sum
  }
}
