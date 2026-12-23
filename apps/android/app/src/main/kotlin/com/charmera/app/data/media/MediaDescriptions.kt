package com.charmera.app.data.media

import com.charmera.core.model.MediaType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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
  return "$kind, ${DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", locale).format(taken)}"
}
