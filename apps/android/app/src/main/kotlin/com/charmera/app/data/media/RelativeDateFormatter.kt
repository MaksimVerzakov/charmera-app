package com.charmera.app.data.media

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Progressive relative date formatter (also known as adaptive/humanized relative dates) used
 * for the floating gallery date pill:
 * - Same day -> "Today"
 * - Previous day -> "Yesterday"
 * - Earlier within the current calendar week -> weekday name (e.g. "Monday")
 * - Same year -> day and month (e.g. "15 Dec")
 * - Different year -> full date with year (e.g. "15 Dec 2025")
 */
object RelativeDateFormatter {
  private val weekdayFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()
  private val sameYearFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()
  private val fullYearFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()
  private val monthYearFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()
  private val shortMonthFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()

  fun formatMonthYear(
    epochMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
  ): String {
    val ym = YearMonth.from(
      Instant.ofEpochMilli(epochMs.coerceAtLeast(0L)).atZone(zoneId),
    )
    return formatMonthYear(ym, locale)
  }

  fun formatMonthYear(
    yearMonth: YearMonth,
    locale: Locale = Locale.getDefault(),
  ): String = monthYearFormatters
    .computeIfAbsent(locale) { DateTimeFormatter.ofPattern("MMM yyyy", it) }
    .format(yearMonth)

  fun formatShortMonth(
    yearMonth: YearMonth,
    locale: Locale = Locale.getDefault(),
  ): String = shortMonthFormatters
    .computeIfAbsent(locale) { DateTimeFormatter.ofPattern("MMM", it) }
    .format(yearMonth)

  fun formatEpochMs(
    epochMs: Long,
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
  ): String {
    val date = Instant.ofEpochMilli(epochMs.coerceAtLeast(0L))
      .atZone(zoneId)
      .toLocalDate()
    return formatDate(date = date, today = today, locale = locale)
  }

  fun formatDate(
    date: LocalDate,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
  ): String {
    if (date == today) return "Today"
    if (date == today.minusDays(1)) return "Yesterday"

    val firstDayOfWeek = WeekFields.of(locale).firstDayOfWeek
    val startOfWeek = today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
    if (!date.isBefore(startOfWeek) && date.isBefore(today.minusDays(1))) {
      return weekdayFormatters
        .computeIfAbsent(locale) { DateTimeFormatter.ofPattern("EEEE", it) }
        .format(date)
    }

    return if (date.year == today.year) {
      sameYearFormatters
        .computeIfAbsent(locale) { DateTimeFormatter.ofPattern("d MMM", it) }
        .format(date)
    } else {
      fullYearFormatters
        .computeIfAbsent(locale) { DateTimeFormatter.ofPattern("d MMM yyyy", it) }
        .format(date)
    }
  }
}
