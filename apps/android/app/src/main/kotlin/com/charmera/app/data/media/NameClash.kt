package com.charmera.app.data.media

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saves under [name], or under [name] with the current time added when the phone has no free name left.
 *
 * Android adds "(1)" to "(31)" to a name that is taken, then refuses to save. The camera uses names such
 * as PICT0000 again, so a folder can fill up with them.
 */
internal fun <T> saveWithFreeName(name: String, save: (String) -> T): T = try {
  save(name)
} catch (e: Exception) {
  if (!e.isNameClash()) throw e
  val time = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(Date())
  save("${name.substringBeforeLast('.')}_$time.${name.substringAfterLast('.')}")
}

/** MediaStore has no error type of its own for this, only the message "Failed to build unique file". */
internal fun Throwable.isNameClash(): Boolean = message?.contains("unique file") == true
