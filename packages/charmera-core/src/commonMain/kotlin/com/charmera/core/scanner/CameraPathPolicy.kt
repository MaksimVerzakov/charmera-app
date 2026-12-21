package com.charmera.core.scanner

import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaDateGroup
import com.charmera.core.model.MediaFilter
import com.charmera.core.model.MediaType
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Pure Kotlin Multiplatform path validation, directory filtering, and chronological grouping rules
 * enforcing SECURITY.md §4 (path traversal rejection) and docs/HARDWARE.md §3 (/DCIM/ priority).
 */
object CameraPathPolicy {
  private val ignoredDirectoryNames = setOf(
    "system volume information",
    "lost.dir",
    ".fseventsd",
    ".spotlight-v100",
    ".trashes",
    "android",
  )

  private val priorityDirectories = listOf("dcim", "photo", "video", "spidcim")

  fun isSafeName(name: String): Boolean {
    if (name.isBlank()) return false
    if (name == "." || name == "..") return false
    if (name.contains('/') || name.contains('\\')) return false
    if (name.any { it.code < 0x20 || it.code == 0x7F }) return false
    return true
  }

  fun isSafeRelativePath(relativePath: String): Boolean {
    if (relativePath.isBlank()) return false
    if (relativePath.startsWith("/") || relativePath.startsWith("\\")) return false
    if (relativePath.contains('\\')) return false
    val segments = relativePath.split('/')
    return segments.all { isSafeName(it) }
  }

  fun shouldIgnoreEntry(name: String): Boolean {
    if (!isSafeName(name)) return true
    if (name.startsWith(".")) return true
    return name.lowercase() in ignoredDirectoryNames
  }

  fun classifyMediaType(fileName: String): MediaType? {
    if (shouldIgnoreEntry(fileName)) return null
    val lower = fileName.lowercase()
    return when {
      lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> MediaType.Photo
      lower.endsWith(".avi") -> MediaType.Video
      else -> null
    }
  }

  fun directoryScanPriority(dirName: String): Int {
    val idx = priorityDirectories.indexOf(dirName.lowercase())
    return if (idx >= 0) idx else priorityDirectories.size
  }

  fun filterItems(items: List<CameraMediaItem>, filter: MediaFilter): List<CameraMediaItem> =
    when (filter) {
      MediaFilter.All -> items
      MediaFilter.Photos -> items.filter { it.type == MediaType.Photo }
      MediaFilter.Videos -> items.filter { it.type == MediaType.Video }
      MediaFilter.Unsynced -> items.filter { !it.isSynced }
    }

  fun groupChronologically(
    items: List<CameraMediaItem>,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
  ): List<MediaDateGroup> {
    val sorted = items.sortedWith(
      compareByDescending<CameraMediaItem> { it.lastModifiedEpochMs }
        .thenByDescending { it.displayName.lowercase() },
    )
    return sorted
      .groupBy { item ->
        Instant.fromEpochMilliseconds(item.lastModifiedEpochMs)
          .toLocalDateTime(timeZone)
          .date
      }
      .entries
      .sortedByDescending { it.key }
      .map { (date, dayItems) -> MediaDateGroup(date = date, items = dayItems) }
  }
}
