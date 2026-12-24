package com.charmera.core.scanner

import com.charmera.core.model.MediaType

/**
 * Pure Kotlin Multiplatform path validation and directory filtering rules enforcing SECURITY.md §4
 * (path traversal rejection).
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
}
