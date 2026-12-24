package com.charmera.core.model

enum class MediaType {
  Photo,
  Video,
}

data class CameraMediaItem(
  val id: String,
  val displayName: String,
  val relativePath: String,
  val uriString: String,
  val type: MediaType,
  val sizeBytes: Long,
  val lastModifiedEpochMs: Long,
)
