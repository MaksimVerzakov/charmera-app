package com.charmera.core.model

import kotlinx.datetime.LocalDate

enum class MediaType {
  Photo,
  Video,
}

enum class MediaFilter(val label: String) {
  All("All"),
  Photos("Photos"),
  Videos("Videos"),
  Unsynced("Unsynced"),
}

enum class MediaSourceKind {
  SafCameraVolume,
  UsbMassStorage,
}

data class CameraMediaItem(
  val id: String,
  val displayName: String,
  val relativePath: String,
  val uriString: String,
  val type: MediaType,
  val sizeBytes: Long,
  val lastModifiedEpochMs: Long,
  val isSynced: Boolean = false,
  val sourceKind: MediaSourceKind = MediaSourceKind.SafCameraVolume,
)

data class MediaDateGroup(
  val date: LocalDate,
  val items: List<CameraMediaItem>,
)
