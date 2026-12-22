package com.charmera.core.exif

import com.charmera.core.date.CaptureDateResolver
import com.charmera.core.date.ResolvedCaptureDate
import kotlinx.datetime.TimeZone

data class ExifRational(
  val numerator: Long,
  val denominator: Long,
)

data class PreservedExposureTags(
  val orientation: Int = 1,
  val exposureTime: ExifRational? = null,
  val fNumber: ExifRational? = null,
  val exposureProgram: Int? = null,
  val isoSpeedRatings: Int? = null,
  val meteringMode: Int? = null,
  val lightSource: Int? = null,
  val flash: Int? = null,
  val focalLength: ExifRational? = null,
)

data class JpegExifInspection(
  val width: Int,
  val height: Int,
  val existingExifWidth: Int?,
  val existingExifHeight: Int?,
  val existingMake: String?,
  val existingModel: String?,
  val resolvedDate: ResolvedCaptureDate,
  val preservedExposure: PreservedExposureTags,
  val hadMisplacedApp1: Boolean,
  val hadOutOfBoundsTags: Boolean,
  val hadWrongDimensions: Boolean,
) {
  val needsRepair: Boolean
    get() = resolvedDate.wasColonBugRepaired ||
      hadMisplacedApp1 ||
      hadOutOfBoundsTags ||
      hadWrongDimensions ||
      existingMake == null ||
      existingMake.equals("Generalplus", ignoreCase = true)
}

sealed interface ExifInspectResult {
  data class Success(val inspection: JpegExifInspection) : ExifInspectResult
  data class Failure(val reason: String) : ExifInspectResult
}

sealed interface ExifRepairResult {
  data class Success(
    val repairedBytes: ByteArray,
    val inspection: JpegExifInspection,
  ) : ExifRepairResult

  data class Failure(val reason: String) : ExifRepairResult
}

/**
 * Pure Kotlin Multiplatform lossless JPEG segment walker and EXIF APP1 rebuilder.
 *
 * Fixes all 5 hardware-verified Kodak Charmera JPEG defects (docs/HARDWARE.md §4):
 * 1. Normalizes extra-colon EXIF timestamps (`YYYY:MM:DD:HH:MM:SS` -> `YYYY:MM:DD HH:MM:SS`).
 * 2. Moves rebuilt clean APP1 immediately after SOI (`0xFFD8`), removing misplaced APP1 at offset 616.
 * 3. Strips out-of-bounds MakerNote (`0x927C`) and InteropIFD (`0xA005`) pointers.
 * 4. Writes true SOF pixel dimensions (`1440 x 1080`) into ExifImageWidth/Height (`0xA002`/`0xA003`).
 * 5. Normalizes Make/Model (`Generalplus`/`CBB3` -> `KODAK`/`CHARMERA`) while preserving real exposure EXIF.
 *
 * All non-APP1 markers (SOF, DQT, DRI, DHT) and compressed SOS..EOI entropy data are copied byte-for-byte.
 */
object CharmeraJpegExifRepairer {
  private const val MAX_APP1_LENGTH = 65_535
  private const val MAX_IFD_ENTRIES = 128

  private const val MARKER_SOI = 0xD8
  private const val MARKER_EOI = 0xD9
  private const val MARKER_SOS = 0xDA
  private const val MARKER_APP1 = 0xE1
  private const val MARKER_SOF0 = 0xC0
  private const val MARKER_SOF1 = 0xC1
  private const val MARKER_SOF2 = 0xC2

  private val EXIF_HEADER = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0)

  private data class ParsedJpeg(
    val segmentsToPreserve: List<IntRange>,
    val sosOffset: Int,
    val inspection: JpegExifInspection,
  )

  private data class ParsedExifData(
    val make: String? = null,
    val model: String? = null,
    val dateTime: String? = null,
    val dateTimeOriginal: String? = null,
    val dateTimeDigitized: String? = null,
    val exifWidth: Int? = null,
    val exifHeight: Int? = null,
    val exposure: PreservedExposureTags = PreservedExposureTags(),
    val hadOutOfBoundsTags: Boolean = false,
  )

  fun inspect(
    jpegBytes: ByteArray,
    fileName: String? = null,
    fileLastModifiedEpochMs: Long = 0L,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
  ): ExifInspectResult {
    return when (val parsed = parseJpeg(jpegBytes, fileName, fileLastModifiedEpochMs, timeZone)) {
      is ParseInternalResult.Ok -> ExifInspectResult.Success(parsed.value.inspection)
      is ParseInternalResult.Err -> ExifInspectResult.Failure(parsed.reason)
    }
  }

  fun repair(
    jpegBytes: ByteArray,
    fileName: String? = null,
    fileLastModifiedEpochMs: Long = 0L,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    overrideEpochMs: Long? = null,
  ): ExifRepairResult {
    val parsed = when (
      val result = parseJpeg(jpegBytes, fileName, fileLastModifiedEpochMs, timeZone, overrideEpochMs)
    ) {
      is ParseInternalResult.Ok -> result.value
      is ParseInternalResult.Err -> return ExifRepairResult.Failure(result.reason)
    }

    val cleanApp1 = buildCleanApp1Segment(parsed.inspection)
    val scanDataLen = jpegBytes.size - parsed.sosOffset
    val preservedTotalLen = parsed.segmentsToPreserve.sumOf { it.last - it.first + 1 }
    val out = ByteArray(2 + cleanApp1.size + preservedTotalLen + scanDataLen)

    var cursor = 0
    // 1. SOI
    out[cursor++] = 0xFF.toByte()
    out[cursor++] = MARKER_SOI.toByte()
    // 2. Clean APP1 immediately after SOI
    cleanApp1.copyInto(out, cursor)
    cursor += cleanApp1.size
    // 3. Original non-EXIF-APP1 segments (SOF, COM, DQT, DRI, DHT, etc.) byte-for-byte
    for (range in parsed.segmentsToPreserve) {
      val len = range.last - range.first + 1
      jpegBytes.copyInto(out, cursor, range.first, range.last + 1)
      cursor += len
    }
    // 4. Original SOS..EOI entropy scan payload byte-for-byte (lossless)
    jpegBytes.copyInto(out, cursor, parsed.sosOffset, jpegBytes.size)

    return ExifRepairResult.Success(
      repairedBytes = out,
      inspection = parsed.inspection,
    )
  }

  private sealed interface ParseInternalResult {
    data class Ok(val value: ParsedJpeg) : ParseInternalResult
    data class Err(val reason: String) : ParseInternalResult
  }

  private fun parseJpeg(
    data: ByteArray,
    fileName: String?,
    fileLastModifiedEpochMs: Long,
    timeZone: TimeZone,
    overrideEpochMs: Long? = null,
  ): ParseInternalResult {
    if (data.size < 4) return ParseInternalResult.Err("File too small to be a valid JPEG (${data.size} bytes).")
    if ((data[0].toInt() and 0xFF) != 0xFF || (data[1].toInt() and 0xFF) != MARKER_SOI) {
      return ParseInternalResult.Err("Missing JPEG SOI marker (0xFFD8).")
    }

    var pos = 2
    var sofWidth = 0
    var sofHeight = 0
    var seenNonApp1BeforeApp1 = false
    var hadMisplacedApp1 = false
    var parsedExif: ParsedExifData? = null
    val preservedSegments = mutableListOf<IntRange>()
    var sosOffset = -1

    while (pos < data.size - 1) {
      val segStart = pos
      if ((data[pos].toInt() and 0xFF) != 0xFF) {
        return ParseInternalResult.Err("Corrupt JPEG marker alignment at byte offset $pos.")
      }
      while (pos < data.size && (data[pos].toInt() and 0xFF) == 0xFF) {
        pos++
      }
      if (pos >= data.size) {
        return ParseInternalResult.Err("Truncated JPEG marker at EOF.")
      }
      val marker = data[pos].toInt() and 0xFF
      pos++

      if (marker == MARKER_SOS) {
        sosOffset = segStart
        break
      }
      if (marker == MARKER_EOI) {
        return ParseInternalResult.Err("Unexpected JPEG EOI before SOS scan data.")
      }
      // Standalone markers without length payload (RST0..RST7, TEM, SOI)
      if (marker == 0x01 || marker in 0xD0..0xD8) {
        preservedSegments += segStart until pos
        continue
      }

      if (pos + 2 > data.size) {
        return ParseInternalResult.Err("Truncated length field for marker 0xFF${marker.toString(16)}.")
      }
      val segLen = readU16BE(data, pos)
      if (segLen < 2 || pos + segLen > data.size) {
        return ParseInternalResult.Err("Invalid JPEG segment length $segLen at offset $segStart.")
      }

      val payloadStart = pos + 2
      val payloadLen = segLen - 2
      val segEndExclusive = pos + segLen

      if (marker == MARKER_SOF0 || marker == MARKER_SOF1 || marker == MARKER_SOF2) {
        if (payloadLen >= 5) {
          sofHeight = readU16BE(data, payloadStart + 1)
          sofWidth = readU16BE(data, payloadStart + 3)
        }
      }

      val isExifApp1 = marker == MARKER_APP1 &&
        payloadLen >= EXIF_HEADER.size &&
        matchesPrefix(data, payloadStart, EXIF_HEADER)

      if (isExifApp1) {
        if (seenNonApp1BeforeApp1) {
          hadMisplacedApp1 = true
        }
        if (parsedExif == null && payloadLen <= MAX_APP1_LENGTH) {
          parsedExif = parseExifTiffBlock(
            data = data,
            tiffStart = payloadStart + EXIF_HEADER.size,
            tiffLength = payloadLen - EXIF_HEADER.size,
          )
        }
        // Drop old EXIF APP1 segment so we emit a single clean APP1 right after SOI.
      } else {
        seenNonApp1BeforeApp1 = true
        preservedSegments += segStart until segEndExclusive
      }

      pos = segEndExclusive
    }

    if (sosOffset < 0) {
      return ParseInternalResult.Err("JPEG missing Start Of Scan (0xFFDA) image payload.")
    }

    val exif = parsedExif ?: ParsedExifData()
    val resolvedDate = CaptureDateResolver.resolve(
      exifDateTimeOriginal = exif.dateTimeOriginal,
      exifDateTimeDigitized = exif.dateTimeDigitized,
      exifDateTime = exif.dateTime,
      fileName = fileName,
      fileLastModifiedEpochMs = fileLastModifiedEpochMs,
      timeZone = timeZone,
      overrideEpochMs = overrideEpochMs,
    )

    val wrongDims = (sofWidth > 0 && sofHeight > 0) &&
      (exif.exifWidth != sofWidth || exif.exifHeight != sofHeight)

    val inspection = JpegExifInspection(
      width = sofWidth,
      height = sofHeight,
      existingExifWidth = exif.exifWidth,
      existingExifHeight = exif.exifHeight,
      existingMake = exif.make,
      existingModel = exif.model,
      resolvedDate = resolvedDate,
      preservedExposure = exif.exposure,
      hadMisplacedApp1 = hadMisplacedApp1,
      hadOutOfBoundsTags = exif.hadOutOfBoundsTags,
      hadWrongDimensions = wrongDims,
    )

    return ParseInternalResult.Ok(
      ParsedJpeg(
        segmentsToPreserve = preservedSegments,
        sosOffset = sosOffset,
        inspection = inspection,
      ),
    )
  }

  private fun parseExifTiffBlock(
    data: ByteArray,
    tiffStart: Int,
    tiffLength: Int,
  ): ParsedExifData {
    if (tiffLength < 8 || tiffStart + tiffLength > data.size) {
      return ParsedExifData(hadOutOfBoundsTags = true)
    }

    val littleEndian = when {
      data[tiffStart] == 'I'.code.toByte() && data[tiffStart + 1] == 'I'.code.toByte() -> true
      data[tiffStart] == 'M'.code.toByte() && data[tiffStart + 1] == 'M'.code.toByte() -> false
      else -> return ParsedExifData(hadOutOfBoundsTags = true)
    }

    val magic = readU16(data, tiffStart + 2, littleEndian)
    if (magic != 42) return ParsedExifData(hadOutOfBoundsTags = true)

    val ifd0RelOffset = readU32(data, tiffStart + 4, littleEndian)
    var hadOob = false

    fun readIfd(relOffset: Long): Map<Int, ByteArray> {
      if (relOffset < 8L || relOffset + 2L > tiffLength.toLong()) {
        hadOob = true
        return emptyMap()
      }
      val absOff = tiffStart + relOffset.toInt()
      val count = readU16(data, absOff, littleEndian)
      if (count > MAX_IFD_ENTRIES) {
        hadOob = true
        return emptyMap()
      }

      val map = LinkedHashMap<Int, ByteArray>()
      for (i in 0 until count) {
        val entryRel = relOffset + 2L + i.toLong() * 12L
        if (entryRel + 12L > tiffLength.toLong()) {
          hadOob = true
          break
        }
        val entryAbs = tiffStart + entryRel.toInt()
        val tag = readU16(data, entryAbs, littleEndian)
        val type = readU16(data, entryAbs + 2, littleEndian)
        val elemCount = readU32(data, entryAbs + 4, littleEndian)
        val typeSize = tiffTypeSize(type)
        if (typeSize == 0 || elemCount > 65_536L) {
          hadOob = true
          continue
        }
        val byteLen = elemCount * typeSize.toLong()
        if (byteLen <= 4L) {
          map[tag] = data.copyOfRange(entryAbs + 8, entryAbs + 8 + byteLen.toInt())
        } else {
          val valueRel = readU32(data, entryAbs + 8, littleEndian)
          if (valueRel < 0L || valueRel + byteLen > tiffLength.toLong()) {
            // Expected on real Charmera JPEGs for MakerNote (0x927C)!
            hadOob = true
            continue
          }
          val valAbs = tiffStart + valueRel.toInt()
          map[tag] = data.copyOfRange(valAbs, valAbs + byteLen.toInt())
        }
      }
      return map
    }

    val ifd0 = readIfd(ifd0RelOffset)
    val exifIfdOffset = ifd0[0x8769]?.takeIf { it.size >= 4 }?.let { readU32(it, 0, littleEndian) }
    val exifIfd = if (exifIfdOffset != null) readIfd(exifIfdOffset) else emptyMap()

    // Check if InteropIFD pointer (0xA005) points out of bounds (real Charmera defect #3).
    exifIfd[0xA005]?.takeIf { it.size >= 4 }?.let { raw ->
      val interopOff = readU32(raw, 0, littleEndian)
      if (interopOff >= tiffLength.toLong()) {
        hadOob = true
      }
    }

    fun ascii(map: Map<Int, ByteArray>, tag: Int): String? =
      map[tag]?.decodeToString()?.trimEnd('\u0000')?.trim()?.takeIf { it.isNotEmpty() }

    fun u16(map: Map<Int, ByteArray>, tag: Int): Int? =
      map[tag]?.takeIf { it.size >= 2 }?.let { readU16(it, 0, littleEndian) }

    fun u16OrU32(map: Map<Int, ByteArray>, tag: Int): Int? {
      val b = map[tag] ?: return null
      return when {
        b.size >= 4 -> readU32(b, 0, littleEndian).toInt()
        b.size >= 2 -> readU16(b, 0, littleEndian)
        else -> null
      }
    }

    fun rational(map: Map<Int, ByteArray>, tag: Int): ExifRational? {
      val b = map[tag] ?: return null
      if (b.size < 8) return null
      val num = readU32(b, 0, littleEndian)
      val den = readU32(b, 4, littleEndian)
      if (den == 0L) return null
      return ExifRational(num, den)
    }

    val orientation = u16(ifd0, 0x0112)?.takeIf { it in 1..8 } ?: 1
    val exposure = PreservedExposureTags(
      orientation = orientation,
      exposureTime = rational(exifIfd, 0x829A),
      fNumber = rational(exifIfd, 0x829D),
      exposureProgram = u16(exifIfd, 0x8822),
      isoSpeedRatings = u16(exifIfd, 0x8827),
      meteringMode = u16(exifIfd, 0x9207),
      lightSource = u16(exifIfd, 0x9208),
      flash = u16(exifIfd, 0x9209),
      focalLength = rational(exifIfd, 0x920A),
    )

    return ParsedExifData(
      make = ascii(ifd0, 0x010F),
      model = ascii(ifd0, 0x0110),
      dateTime = ascii(ifd0, 0x0132),
      dateTimeOriginal = ascii(exifIfd, 0x9003),
      dateTimeDigitized = ascii(exifIfd, 0x9004),
      exifWidth = u16OrU32(exifIfd, 0xA002),
      exifHeight = u16OrU32(exifIfd, 0xA003),
      exposure = exposure,
      hadOutOfBoundsTags = hadOob,
    )
  }

  private fun buildCleanApp1Segment(inspection: JpegExifInspection): ByteArray {
    val dateStr = inspection.resolvedDate.exifFormatted
    val offsetStr = inspection.resolvedDate.offsetTime
    val exp = inspection.preservedExposure

    val ifd0Entries = mutableListOf(
      IfdEntry.ascii(0x010F, "KODAK"),
      IfdEntry.ascii(0x0110, "CHARMERA"),
      IfdEntry.short(0x0112, exp.orientation),
      IfdEntry.rational(0x011A, ExifRational(180, 1)),
      IfdEntry.rational(0x011B, ExifRational(180, 1)),
      IfdEntry.short(0x0128, 2),
      IfdEntry.ascii(0x0131, "Companion for Charmera"),
      IfdEntry.ascii(0x0132, dateStr),
      // Placeholder for 0x8769 ExifIFDPointer — patched once IFD0 data size is known.
      IfdEntry.long(0x8769, 0L),
    ).sortedBy { it.tag }

    val exifEntries = buildList {
      exp.exposureTime?.let { add(IfdEntry.rational(0x829A, it)) }
      exp.fNumber?.let { add(IfdEntry.rational(0x829D, it)) }
      exp.exposureProgram?.let { add(IfdEntry.short(0x8822, it)) }
      exp.isoSpeedRatings?.let { add(IfdEntry.short(0x8827, it)) }
      add(IfdEntry.undefined(0x9000, byteArrayOf('0'.code.toByte(), '2'.code.toByte(), '3'.code.toByte(), '2'.code.toByte())))
      add(IfdEntry.ascii(0x9003, dateStr))
      add(IfdEntry.ascii(0x9004, dateStr))
      add(IfdEntry.ascii(0x9010, offsetStr))
      add(IfdEntry.ascii(0x9011, offsetStr))
      add(IfdEntry.ascii(0x9012, offsetStr))
      exp.meteringMode?.let { add(IfdEntry.short(0x9207, it)) }
      exp.lightSource?.let { add(IfdEntry.short(0x9208, it)) }
      exp.flash?.let { add(IfdEntry.short(0x9209, it)) }
      exp.focalLength?.let { add(IfdEntry.rational(0x920A, it)) }
      add(IfdEntry.short(0xA001, 1)) // sRGB
      if (inspection.width > 0) add(IfdEntry.long(0xA002, inspection.width.toLong()))
      if (inspection.height > 0) add(IfdEntry.long(0xA003, inspection.height.toLong()))
    }.sortedBy { it.tag }

    // Layout: TIFF header (8) + IFD0 (2 + 12*N + 4) + IFD0 overflow + ExifIFD (2 + 12*M + 4) + ExifIFD overflow
    val ifd0Start = 8
    val ifd0DirSize = 2 + ifd0Entries.size * 12 + 4
    val ifd0OverflowSize = ifd0Entries.sumOf { if (it.payload.size > 4) paddedEven(it.payload.size) else 0 }
    val exifIfdStart = ifd0Start + ifd0DirSize + ifd0OverflowSize
    val exifDirSize = 2 + exifEntries.size * 12 + 4
    val exifOverflowSize = exifEntries.sumOf { if (it.payload.size > 4) paddedEven(it.payload.size) else 0 }
    val tiffSize = exifIfdStart + exifDirSize + exifOverflowSize

    val patchedIfd0 = ifd0Entries.map { entry ->
      if (entry.tag == 0x8769) IfdEntry.long(0x8769, exifIfdStart.toLong()) else entry
    }

    val tiff = ByteArray(tiffSize)
    // TIFF Little-Endian Header: "II", 42, IFD0 offset = 8
    tiff[0] = 'I'.code.toByte()
    tiff[1] = 'I'.code.toByte()
    writeU16LE(tiff, 2, 42)
    writeU32LE(tiff, 4, ifd0Start.toLong())

    writeIfdLE(tiff, ifd0Start, patchedIfd0)
    writeIfdLE(tiff, exifIfdStart, exifEntries)

    val app1PayloadLen = EXIF_HEADER.size + tiff.size
    val segmentLenField = 2 + app1PayloadLen
    val segment = ByteArray(2 + segmentLenField)
    segment[0] = 0xFF.toByte()
    segment[1] = MARKER_APP1.toByte()
    writeU16BE(segment, 2, segmentLenField)
    EXIF_HEADER.copyInto(segment, 4)
    tiff.copyInto(segment, 4 + EXIF_HEADER.size)
    return segment
  }

  private data class IfdEntry(
    val tag: Int,
    val type: Int,
    val count: Int,
    val payload: ByteArray,
  ) {
    companion object {
      fun ascii(tag: Int, value: String): IfdEntry {
        val bytes = (value + '\u0000').encodeToByteArray()
        return IfdEntry(tag = tag, type = 2, count = bytes.size, payload = bytes)
      }

      fun short(tag: Int, value: Int): IfdEntry {
        val bytes = ByteArray(2)
        writeU16LE(bytes, 0, value and 0xFFFF)
        return IfdEntry(tag = tag, type = 3, count = 1, payload = bytes)
      }

      fun long(tag: Int, value: Long): IfdEntry {
        val bytes = ByteArray(4)
        writeU32LE(bytes, 0, value)
        return IfdEntry(tag = tag, type = 4, count = 1, payload = bytes)
      }

      fun rational(tag: Int, value: ExifRational): IfdEntry {
        val bytes = ByteArray(8)
        writeU32LE(bytes, 0, value.numerator)
        writeU32LE(bytes, 4, value.denominator)
        return IfdEntry(tag = tag, type = 5, count = 1, payload = bytes)
      }

      fun undefined(tag: Int, bytes: ByteArray): IfdEntry =
        IfdEntry(tag = tag, type = 7, count = bytes.size, payload = bytes)
    }
  }

  private fun writeIfdLE(buf: ByteArray, ifdOffset: Int, entries: List<IfdEntry>) {
    writeU16LE(buf, ifdOffset, entries.size)
    var entryCursor = ifdOffset + 2
    var overflowCursor = ifdOffset + 2 + entries.size * 12 + 4

    for (entry in entries) {
      writeU16LE(buf, entryCursor, entry.tag)
      writeU16LE(buf, entryCursor + 2, entry.type)
      writeU32LE(buf, entryCursor + 4, entry.count.toLong())
      if (entry.payload.size <= 4) {
        entry.payload.copyInto(buf, entryCursor + 8)
      } else {
        writeU32LE(buf, entryCursor + 8, overflowCursor.toLong())
        entry.payload.copyInto(buf, overflowCursor)
        overflowCursor += paddedEven(entry.payload.size)
      }
      entryCursor += 12
    }
    // Next IFD offset = 0
    writeU32LE(buf, entryCursor, 0L)
  }

  private fun paddedEven(size: Int): Int = if (size % 2 == 0) size else size + 1

  private fun tiffTypeSize(type: Int): Int = when (type) {
    1, 2, 6, 7 -> 1
    3, 8 -> 2
    4, 9, 11 -> 4
    5, 10, 12 -> 8
    else -> 0
  }

  private fun matchesPrefix(data: ByteArray, offset: Int, prefix: ByteArray): Boolean {
    if (offset + prefix.size > data.size) return false
    for (i in prefix.indices) {
      if (data[offset + i] != prefix[i]) return false
    }
    return true
  }

  private fun readU16BE(data: ByteArray, offset: Int): Int =
    ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

  private fun readU16(data: ByteArray, offset: Int, littleEndian: Boolean): Int =
    if (littleEndian) {
      (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
    } else {
      readU16BE(data, offset)
    }

  private fun readU32(data: ByteArray, offset: Int, littleEndian: Boolean): Long {
    val b0 = (data[offset].toInt() and 0xFF).toLong()
    val b1 = (data[offset + 1].toInt() and 0xFF).toLong()
    val b2 = (data[offset + 2].toInt() and 0xFF).toLong()
    val b3 = (data[offset + 3].toInt() and 0xFF).toLong()
    return if (littleEndian) {
      b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    } else {
      (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    }
  }

  private fun writeU16BE(buf: ByteArray, offset: Int, value: Int) {
    buf[offset] = ((value ushr 8) and 0xFF).toByte()
    buf[offset + 1] = (value and 0xFF).toByte()
  }

  private fun writeU16LE(buf: ByteArray, offset: Int, value: Int) {
    buf[offset] = (value and 0xFF).toByte()
    buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
  }

  private fun writeU32LE(buf: ByteArray, offset: Int, value: Long) {
    buf[offset] = (value and 0xFFL).toByte()
    buf[offset + 1] = ((value ushr 8) and 0xFFL).toByte()
    buf[offset + 2] = ((value ushr 16) and 0xFFL).toByte()
    buf[offset + 3] = ((value ushr 24) and 0xFFL).toByte()
  }
}
