package com.charmera.core.date

import kotlin.math.abs

/**
 * Pure Kotlin Multiplatform calculator for shifting batches of Charmera shots taken when the
 * camera's internal RTC was unset (e.g., stuck in 2010/2020/2024), preserving exact relative
 * intervals between every photo and video in the roll.
 */
object BatchDateOffsetCalculator {

  fun computeOffsetMillis(
    referenceOriginalEpochMs: Long,
    desiredTrueEpochMs: Long,
  ): Long = desiredTrueEpochMs - referenceOriginalEpochMs

  fun applyOffset(
    originalEpochMs: Long,
    offsetMillis: Long,
  ): Long = (originalEpochMs + offsetMillis).coerceAtLeast(0L)

  fun formatOffsetSummary(offsetMillis: Long): String {
    if (offsetMillis == 0L) return "No offset"
    val sign = if (offsetMillis > 0L) "+" else "-"
    val totalMinutes = abs(offsetMillis) / 60_000L
    val days = totalMinutes / (24L * 60L)
    val hours = (totalMinutes % (24L * 60L)) / 60L
    val minutes = totalMinutes % 60L

    return buildString {
      append(sign)
      if (days > 0L) append("${days}d ")
      if (hours > 0L || days > 0L) append("${hours}h ")
      append("${minutes}m")
    }.trim()
  }
}
