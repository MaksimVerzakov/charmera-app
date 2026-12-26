package com.charmera.app.data.media

import com.charmera.core.model.MediaType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val SpokenDateFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()

/**
 * What TalkBack reads for a photo or video, e.g. "Photo, Tuesday 22 December 2026, 12:35".
 * File names such as PICT0003.jpg mean nothing to a listener.
 */
fun PhoneMediaItem.spokenDescription(
  zoneId: ZoneId = ZoneId.systemDefault(),
  locale: Locale = Locale.getDefault(),
): String {
  val taken = Instant.ofEpochMilli(capturedEpochMs.coerceAtLeast(0L)).atZone(zoneId)
  val kind = if (type == MediaType.Photo) "Photo" else "Video"
  val formatter = SpokenDateFormatters.computeIfAbsent(locale) {
    DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", it)
  }
  return "$kind, ${formatter.format(taken)}"
}
