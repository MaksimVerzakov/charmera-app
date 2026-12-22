package com.charmera.core.date

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

enum class CaptureDateSource {
  UserBatchOffset,
  ExifOriginal,
  ExifRepairedColon,
  Filename,
  FileMtime,
  Unknown,
}

data class ResolvedCaptureDate(
  val localDateTime: LocalDateTime,
  val epochMillis: Long,
  val exifFormatted: String,
  val offsetTime: String,
  val source: CaptureDateSource,
  val rawExifDate: String? = null,
) {
  val wasColonBugRepaired: Boolean
    get() = source == CaptureDateSource.ExifRepairedColon
}

/**
 * Pure Kotlin Multiplatform deterministic capture-date resolver.
 *
 * Precedence (docs/ARCHITECTURE.md §3A & docs/HARDWARE.md §4):
 * 1. EXIF DateTimeOriginal / DateTimeDigitized / DateTime — fixing Charmera's extra-colon bug
 *    (`2026:12:21:19:12:35` -> `2026:12:21 19:12:35`) and rejecting bogus factory years (<= 2010)
 *    when `fileLastModifiedEpochMs` is plausible (>= 2015).
 * 2. Filename timestamp (`YYYYMMDD_HHMMSS`).
 * 3. FAT32 file `mtime` (`fileLastModifiedEpochMs`).
 */
object CaptureDateResolver {
  private val standardExifRegex =
    Regex("""^(\d{4})[:\-](\d{2})[:\-](\d{2})[ T](\d{2}):(\d{2}):(\d{2})$""")
  private val charmeraColonExifRegex =
    Regex("""^(\d{4}):(\d{2}):(\d{2}):(\d{2}):(\d{2}):(\d{2})$""")
  private val filenameTimestampRegex =
    Regex("""(?:^|[^0-9])(20\d{2})(\d{2})(\d{2})[_-](\d{2})(\d{2})(\d{2})(?:$|[^0-9])""")

  private const val MIN_PLAUSIBLE_MTIME_YEAR = 2015
  private const val MAX_BOGUS_FACTORY_YEAR = 2010

  fun resolve(
    exifDateTimeOriginal: String? = null,
    exifDateTimeDigitized: String? = null,
    exifDateTime: String? = null,
    fileName: String? = null,
    fileLastModifiedEpochMs: Long = 0L,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    overrideEpochMs: Long? = null,
  ): ResolvedCaptureDate {
    if (overrideEpochMs != null && overrideEpochMs > 0L) {
      val dt = Instant.fromEpochMilliseconds(overrideEpochMs).toLocalDateTime(timeZone)
      return buildResolved(
        localDateTime = dt,
        source = CaptureDateSource.UserBatchOffset,
        rawExifDate = exifDateTimeOriginal?.trim()?.trimEnd('\u0000'),
        timeZone = timeZone,
      )
    }

    val mtimeLocal = fileLastModifiedEpochMs
      .takeIf { it > 0L }
      ?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(timeZone) }
    val hasPlausibleMtime = mtimeLocal != null && mtimeLocal.year >= MIN_PLAUSIBLE_MTIME_YEAR

    // 1. EXIF candidates in priority order
    val exifCandidates = listOfNotNull(
      exifDateTimeOriginal?.trim()?.trimEnd('\u0000')?.takeIf { it.isNotEmpty() },
      exifDateTimeDigitized?.trim()?.trimEnd('\u0000')?.takeIf { it.isNotEmpty() },
      exifDateTime?.trim()?.trimEnd('\u0000')?.takeIf { it.isNotEmpty() },
    )

    for (raw in exifCandidates) {
      val parsed = parseExifDateString(raw) ?: continue
      val (dt, wasColonBug) = parsed
      if (dt.year <= MAX_BOGUS_FACTORY_YEAR && hasPlausibleMtime) {
        // Reject hardcoded factory dates like 2010-06-29 when FAT32 mtime is plausible.
        continue
      }
      return buildResolved(
        localDateTime = dt,
        source = if (wasColonBug) CaptureDateSource.ExifRepairedColon else CaptureDateSource.ExifOriginal,
        rawExifDate = raw,
        timeZone = timeZone,
      )
    }

    // 2. Filename timestamp pattern
    if (!fileName.isNullOrBlank()) {
      parseFilenameDate(fileName)?.let { dt ->
        if (!(dt.year <= MAX_BOGUS_FACTORY_YEAR && hasPlausibleMtime)) {
          return buildResolved(
            localDateTime = dt,
            source = CaptureDateSource.Filename,
            rawExifDate = exifCandidates.firstOrNull(),
            timeZone = timeZone,
          )
        }
      }
    }

    // 3. FAT32 mtime fallback
    if (mtimeLocal != null) {
      return buildResolved(
        localDateTime = mtimeLocal,
        source = CaptureDateSource.FileMtime,
        rawExifDate = exifCandidates.firstOrNull(),
        timeZone = timeZone,
      )
    }

    // 4. Last-resort deterministic fallback (1987 Kodak Fling epoch)
    val fallback = LocalDateTime(1987, 1, 1, 0, 0, 0)
    return buildResolved(
      localDateTime = fallback,
      source = CaptureDateSource.Unknown,
      rawExifDate = exifCandidates.firstOrNull(),
      timeZone = timeZone,
    )
  }

  fun parseExifDateString(raw: String): Pair<LocalDateTime, Boolean>? {
    val clean = raw.trim().trimEnd('\u0000')
    charmeraColonExifRegex.matchEntire(clean)?.let { m ->
      val dt = buildSafeLocalDateTime(m.groupValues) ?: return null
      return dt to true
    }
    standardExifRegex.matchEntire(clean)?.let { m ->
      val dt = buildSafeLocalDateTime(m.groupValues) ?: return null
      return dt to false
    }
    return null
  }

  fun parseFilenameDate(fileName: String): LocalDateTime? {
    val match = filenameTimestampRegex.find(fileName) ?: return null
    return buildSafeLocalDateTime(match.groupValues)
  }

  fun formatExifDateTime(dt: LocalDateTime): String {
    val y = dt.year.toString().padStart(4, '0')
    val mo = dt.monthNumber.toString().padStart(2, '0')
    val d = dt.dayOfMonth.toString().padStart(2, '0')
    val h = dt.hour.toString().padStart(2, '0')
    val mi = dt.minute.toString().padStart(2, '0')
    val s = dt.second.toString().padStart(2, '0')
    return "$y:$mo:$d $h:$mi:$s"
  }

  fun formatOffsetTime(timeZone: TimeZone, instant: Instant): String {
    val totalSec = timeZone.offsetAt(instant).totalSeconds
    val sign = if (totalSec >= 0) "+" else "-"
    val absSec = kotlin.math.abs(totalSec)
    val hours = (absSec / 3600).toString().padStart(2, '0')
    val minutes = ((absSec % 3600) / 60).toString().padStart(2, '0')
    return "$sign$hours:$minutes"
  }

  private fun buildResolved(
    localDateTime: LocalDateTime,
    source: CaptureDateSource,
    rawExifDate: String?,
    timeZone: TimeZone,
  ): ResolvedCaptureDate {
    val instant = localDateTime.toInstant(timeZone)
    return ResolvedCaptureDate(
      localDateTime = localDateTime,
      epochMillis = instant.toEpochMilliseconds(),
      exifFormatted = formatExifDateTime(localDateTime),
      offsetTime = formatOffsetTime(timeZone, instant),
      source = source,
      rawExifDate = rawExifDate,
    )
  }

  private fun buildSafeLocalDateTime(groups: List<String>): LocalDateTime? {
    if (groups.size < 7) return null
    val year = groups[1].toIntOrNull() ?: return null
    val month = groups[2].toIntOrNull() ?: return null
    val day = groups[3].toIntOrNull() ?: return null
    val hour = groups[4].toIntOrNull() ?: return null
    val minute = groups[5].toIntOrNull() ?: return null
    val second = groups[6].toIntOrNull() ?: return null

    if (year !in 1980..2100) return null
    if (month !in 1..12) return null
    if (day !in 1..daysInMonth(year, month)) return null
    if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null

    return LocalDateTime(year, month, day, hour, minute, second)
  }

  private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
    else -> 0
  }
}
