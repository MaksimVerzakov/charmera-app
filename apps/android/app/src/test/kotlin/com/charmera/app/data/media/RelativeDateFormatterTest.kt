package com.charmera.app.data.media

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class RelativeDateFormatterTest {

  // Wednesday, 23 Dec 2026 (Monday-first week under Locale.UK)
  private val today = LocalDate.of(2026, 12, 23)
  private val uk = Locale.UK

  @Test
  fun formatsTodayAndYesterday() {
    assertEquals("Today", RelativeDateFormatter.formatDate(LocalDate.of(2026, 12, 23), today, uk))
    assertEquals("Yesterday", RelativeDateFormatter.formatDate(LocalDate.of(2026, 12, 22), today, uk))
  }

  @Test
  fun formatsEarlierInCurrentWeekAsWeekday() {
    assertEquals("Monday", RelativeDateFormatter.formatDate(LocalDate.of(2026, 12, 21), today, uk))
  }

  @Test
  fun formatsPreviousWeekInSameYearAsDayAndMonth() {
    assertEquals("20 Dec", RelativeDateFormatter.formatDate(LocalDate.of(2026, 12, 20), today, uk))
    assertEquals("4 Jun", RelativeDateFormatter.formatDate(LocalDate.of(2026, 6, 4), today, uk))
  }

  @Test
  fun formatsDifferentYearWithFullDate() {
    assertEquals("23 Dec 2025", RelativeDateFormatter.formatDate(LocalDate.of(2025, 12, 23), today, uk))
    assertEquals("5 Jan 2027", RelativeDateFormatter.formatDate(LocalDate.of(2027, 1, 5), today, uk))
  }

  @Test
  fun respectsSundayFirstLocaleWeekBoundary() {
    // Under Locale.US, Sunday 20 Dec 2026 is still in the same calendar week as Wednesday 23 Dec 2026.
    assertEquals("Sunday", RelativeDateFormatter.formatDate(LocalDate.of(2026, 12, 20), today, Locale.US))
    assertEquals("19 Dec", RelativeDateFormatter.formatDate(LocalDate.of(2026, 12, 19), today, Locale.US))
  }
}
