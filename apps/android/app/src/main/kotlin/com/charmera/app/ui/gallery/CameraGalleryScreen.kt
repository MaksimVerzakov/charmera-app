package com.charmera.app.ui.gallery

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.usb.UsbConnectionState
import com.charmera.core.date.CaptureDateSource
import com.charmera.core.exif.JpegExifInspection
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaFilter
import com.charmera.core.model.MediaSourceKind
import com.charmera.core.model.MediaType
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraEmptyState
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.components.CharmeraSpecCard
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.SpecRow
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.app.ui.viewer.AviVideoPlayerPanel
import java.time.Instant
import java.time.LocalDate as JavaLocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.datetime.LocalDate

private val DateHeaderFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault())
private val TimestampFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraGalleryScreen(
  uiState: CameraGalleryUiState,
  thumbnailLoader: ThumbnailLoader?,
  onSelectCameraFolder: () -> Unit,
  onRefresh: () -> Unit,
  onDisconnect: () -> Unit,
  onSelectFilter: (MediaFilter) -> Unit,
  onToggleSelection: (String) -> Unit,
  onSelectAll: () -> Unit,
  onClearSelection: () -> Unit,
  onInspectItem: (CameraMediaItem?) -> Unit,
  onSaveSingleItem: (CameraMediaItem) -> Unit,
  onSaveSelected: () -> Unit,
  onSaveSelectedWithOffset: (Long) -> Unit,
  onDismissBanner: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  var showBatchDateOffsetSheet by remember { mutableStateOf(false) }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.surfaceCanvas),
  ) {
    if (uiState.importProgress != null) {
      InlineImportProgressBar(progress = uiState.importProgress)
    }

    if (uiState.errorMessage != null) {
      InlineNoticeBanner(
        message = uiState.errorMessage,
        isError = true,
        onDismiss = onDismissBanner,
      )
    } else if (uiState.statusBannerMessage != null) {
      InlineNoticeBanner(
        message = uiState.statusBannerMessage,
        isError = false,
        onDismiss = onDismissBanner,
      )
    }

    when {
      uiState.isScanning -> {
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
          ) {
            CircularProgressIndicator(color = colors.inkPrimary)
            Text(
              text = "SCANNING CAMERA...",
              style = CharmeraTheme.type.monoMeta,
              color = colors.inkSecondary,
            )
          }
        }
      }

      uiState.activeSource == null -> {
        DisconnectedCameraView(
          usbState = uiState.usbState,
          onSelectCameraFolder = onSelectCameraFolder,
        )
      }

      else -> {
        ConnectedGalleryHeader(
          uiState = uiState,
          onSelectFilter = onSelectFilter,
          onRefresh = onRefresh,
          onSelectCameraFolder = onSelectCameraFolder,
          onDisconnect = onDisconnect,
          onSelectAll = onSelectAll,
          onClearSelection = onClearSelection,
          onFixDateSelected = { showBatchDateOffsetSheet = true },
          onSaveSelected = onSaveSelected,
        )

        val groups = uiState.dateGroups
        if (groups.isEmpty()) {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .padding(CharmeraSpacing.Lg),
            contentAlignment = Alignment.Center,
          ) {
            CharmeraEmptyState(
              headline = if (uiState.allItems.isEmpty()) "No photos or videos found" else "No items match this filter",
              body = if (uiState.allItems.isEmpty()) {
                "No .jpg or .avi files were found inside the selected camera folder. Your phone gallery remains untouched."
              } else {
                "Try switching back to All to see every photo and AVI clip on the card."
              },
              badgeText = "READ-ONLY SCAN COMPLETE",
              primaryActionLabel = if (uiState.allItems.isEmpty()) "Pick Another Folder" else "Show All Media",
              onPrimaryAction = {
                if (uiState.allItems.isEmpty()) onSelectCameraFolder() else onSelectFilter(MediaFilter.All)
              },
            )
          }
        } else {
          LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
              horizontal = CharmeraSpacing.Lg,
              vertical = CharmeraSpacing.Md,
            ),
            horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
          ) {
            groups.forEach { group ->
              item(
                key = "header_${group.date}",
                span = { GridItemSpan(maxLineSpan) },
              ) {
                DateSectionHeader(
                  date = group.date,
                  count = group.items.size,
                )
              }

              items(
                items = group.items,
                key = { it.id },
              ) { item ->
                MediaGridTile(
                  item = item,
                  thumbnailLoader = thumbnailLoader,
                  isSelected = item.id in uiState.selectedIds,
                  isSelectionMode = uiState.isSelectionMode,
                  onClick = {
                    if (uiState.isSelectionMode) {
                      onToggleSelection(item.id)
                    } else {
                      onInspectItem(item)
                    }
                  },
                  onLongClick = { onToggleSelection(item.id) },
                )
              }
            }
          }
        }
      }
    }
  }

  val inspected = uiState.inspectedItem
  if (inspected != null) {
    val detailSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
      onDismissRequest = { onInspectItem(null) },
      sheetState = detailSheetState,
      containerColor = colors.surfaceCanvas,
      shape = CharmeraShapes.Panel,
    ) {
      MediaDetailSheetContent(
        item = inspected,
        exifInspection = uiState.inspectedExif,
        thumbnailLoader = thumbnailLoader,
        isImporting = uiState.isImporting,
        onSaveClick = {
          onInspectItem(null)
          onSaveSingleItem(inspected)
        },
        onClose = { onInspectItem(null) },
      )
    }
  }

  val selectedItems = uiState.allItems.filter { it.id in uiState.selectedIds }
  if (showBatchDateOffsetSheet && selectedItems.isNotEmpty()) {
    val offsetSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
      onDismissRequest = { showBatchDateOffsetSheet = false },
      sheetState = offsetSheetState,
      containerColor = colors.surfaceCanvas,
      shape = CharmeraShapes.Panel,
    ) {
      BatchDateOffsetSheetContent(
        selectedItems = selectedItems,
        onApplyAndSave = { deltaMs ->
          showBatchDateOffsetSheet = false
          onSaveSelectedWithOffset(deltaMs)
        },
        onDismiss = { showBatchDateOffsetSheet = false },
      )
    }
  }
}

@Composable
private fun InlineImportProgressBar(
  progress: ImportProgress,
) {
  val colors = CharmeraTheme.colors
  val step = "${progress.completed + 1}/${progress.total}"
  val label = if (progress.isVideoTranscode) {
    val pct = progress.itemPercent?.let { " · $it%" } ?: ""
    "Transcoding $step · ${progress.currentFileName}$pct"
  } else {
    "Saving $step · ${progress.currentFileName}"
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .background(colors.surfaceSpec)
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
  ) {
    Text(
      text = label,
      style = CharmeraTheme.type.monoMeta,
      color = colors.inkPrimary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    val frac = progress.itemPercent?.let { it / 100f }
      ?: if (progress.total > 0) progress.completed.toFloat() / progress.total.toFloat() else null
    if (frac != null) {
      LinearProgressIndicator(
        progress = { frac.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
        color = colors.brandYellow,
        trackColor = colors.borderHairline,
      )
    } else {
      LinearProgressIndicator(
        modifier = Modifier.fillMaxWidth(),
        color = colors.brandYellow,
        trackColor = colors.borderHairline,
      )
    }
  }
}

@Composable
private fun DisconnectedCameraView(
  usbState: UsbConnectionState,
  onSelectCameraFolder: () -> Unit,
) {
  val usbAttached = usbState is UsbConnectionState.Attached
  val headline = if (usbAttached) "Charmera Detected" else "Connect your Charmera"
  val body = if (usbAttached) {
    "Your camera is plugged in. Open it to browse photos and AVI clips — imports save automatically to DCIM/Charmera."
  } else {
    "Plug your Charmera into USB-C to view photos, play AVI clips, and save with accurate dates to DCIM/Charmera."
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .padding(CharmeraSpacing.Lg),
    contentAlignment = Alignment.Center,
  ) {
    CharmeraEmptyState(
      headline = headline,
      body = body,
      badgeText = null,
      primaryActionLabel = if (usbAttached) "Open Camera" else "Connect Camera",
      onPrimaryAction = onSelectCameraFolder,
    )
  }
}

@Composable
private fun ConnectedGalleryHeader(
  uiState: CameraGalleryUiState,
  onSelectFilter: (MediaFilter) -> Unit,
  onRefresh: () -> Unit,
  onSelectCameraFolder: () -> Unit,
  onDisconnect: () -> Unit,
  onSelectAll: () -> Unit,
  onClearSelection: () -> Unit,
  onFixDateSelected: () -> Unit,
  onSaveSelected: () -> Unit,
) {
  val colors = CharmeraTheme.colors

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .background(colors.surfaceCanvas)
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
  ) {
    if (uiState.isSelectionMode) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(CharmeraShapes.Panel)
          .background(colors.surfaceSpec)
          .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
          .padding(horizontal = CharmeraSpacing.Md, vertical = CharmeraSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
          ) {
            IconButton(onClick = onClearSelection) {
              Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Clear selection",
                tint = colors.inkPrimary,
              )
            }
            Text(
              text = "${uiState.selectedIds.size} SELECTED",
              style = CharmeraTheme.type.monoMeta,
              color = colors.inkPrimary,
            )
          }
          CharmeraPillButton(
            text = "All",
            onClick = onSelectAll,
            variant = CharmeraButtonVariant.Outlined,
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
        ) {
          CharmeraPillButton(
            text = "Fix Date",
            onClick = onFixDateSelected,
            enabled = !uiState.isImporting,
            variant = CharmeraButtonVariant.Outlined,
            modifier = Modifier.weight(1f),
          )
          CharmeraPillButton(
            text = if (uiState.isImporting) "Saving..." else "Save (${uiState.selectedIds.size})",
            onClick = onSaveSelected,
            enabled = !uiState.isImporting,
            variant = CharmeraButtonVariant.Primary,
            modifier = Modifier.weight(1f),
          )
        }
      }
    } else {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = uiState.connectedFolderLabel ?: "Camera Volume",
            style = CharmeraTheme.type.title,
            color = colors.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${uiState.photoCount} PHOTOS · ${uiState.videoCount} VIDEOS · LONG-PRESS TO SELECT",
            style = CharmeraTheme.type.monoMeta,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs)) {
          IconButton(onClick = onRefresh) {
            Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = "Rescan folder",
              tint = colors.inkPrimary,
            )
          }
          IconButton(onClick = onSelectCameraFolder) {
            Icon(
              imageVector = Icons.Outlined.FolderOpen,
              contentDescription = "Change camera folder",
              tint = colors.inkPrimary,
            )
          }
          IconButton(onClick = onDisconnect) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = "Close current roll",
              tint = colors.inkSecondary,
            )
          }
        }
      }
    }

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      MediaFilter.entries.forEach { filter ->
        val selected = uiState.selectedFilter == filter
        Box(
          modifier = Modifier
            .clip(CharmeraShapes.Pill)
            .background(if (selected) colors.inkPrimary else colors.surfaceSpec)
            .border(
              width = CharmeraBorders.Hairline,
              color = if (selected) colors.inkPrimary else colors.borderHairline,
              shape = CharmeraShapes.Pill,
            )
            .clickable(role = Role.Tab) { onSelectFilter(filter) }
            .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
        ) {
          Text(
            text = filter.label,
            style = CharmeraTheme.type.label,
            color = if (selected) colors.inkInverse else colors.inkPrimary,
          )
        }
      }
    }
  }
}

@Composable
private fun DateSectionHeader(
  date: LocalDate,
  count: Int,
) {
  val colors = CharmeraTheme.colors
  val formattedDate = JavaLocalDate.of(date.year, date.monthNumber, date.dayOfMonth).format(DateHeaderFormatter)
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = CharmeraSpacing.Md, bottom = CharmeraSpacing.Xs),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Bottom,
  ) {
    Text(
      text = formattedDate,
      style = CharmeraTheme.type.title,
      color = colors.inkPrimary,
    )
    Text(
      text = "$count SHOTS",
      style = CharmeraTheme.type.monoMeta,
      color = colors.inkSecondary,
    )
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaGridTile(
  item: CameraMediaItem,
  thumbnailLoader: ThumbnailLoader?,
  isSelected: Boolean,
  isSelectionMode: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  var thumbnail by remember(item.uriString) {
    mutableStateOf<ImageBitmap?>(thumbnailLoader?.getCached(item.uriString))
  }

  LaunchedEffect(item.uriString, item.type) {
    if (thumbnail == null && thumbnailLoader != null) {
      thumbnail = if (item.type == MediaType.Photo) {
        thumbnailLoader.loadThumbnail(item.uriString)
      } else {
        thumbnailLoader.loadVideoThumbnail(item.uriString)
      }
    }
  }

  val borderColor = if (isSelected) colors.brandYellow else colors.borderHairline
  val borderWidth = if (isSelected) CharmeraBorders.Emphasis else CharmeraBorders.Hairline

  Box(
    modifier = Modifier
      .fillMaxWidth()
      .aspectRatio(4f / 3f)
      .clip(CharmeraShapes.Card)
      .background(if (item.type == MediaType.Video) colors.surfaceTicker else colors.surfaceSpec)
      .border(borderWidth, borderColor, CharmeraShapes.Card)
      .combinedClickable(
        onClick = onClick,
        onLongClick = onLongClick,
      ),
  ) {
    if (thumbnail != null) {
      Image(
        bitmap = thumbnail!!,
        contentDescription = item.displayName,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
      )
      if (item.type == MediaType.Video) {
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Outlined.PlayCircleOutline,
            contentDescription = "Play AVI video ${item.displayName}",
            tint = colors.brandYellow,
            modifier = Modifier.size(CharmeraSpacing.Xxl),
          )
        }
      }
    } else if (item.type == MediaType.Video) {
      Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Outlined.PlayCircleOutline,
          contentDescription = "AVI video ${item.displayName}",
          tint = colors.brandYellow,
          modifier = Modifier.size(CharmeraSpacing.Xxl),
        )
      }
    } else {
      Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = item.displayName.substringBeforeLast('.'),
          style = CharmeraTheme.type.monoMeta,
          color = colors.inkSecondary,
        )
      }
    }

    // Bottom-left media type badge
    Box(
      modifier = Modifier
        .align(Alignment.BottomStart)
        .padding(CharmeraSpacing.Xs),
    ) {
      if (item.type == MediaType.Video) {
        CharmeraStatusBadge(
          label = "AVI",
          tone = StatusBadgeTone.Video,
          showDot = true,
        )
      } else if (item.isSynced) {
        CharmeraStatusBadge(
          label = "SAVED",
          tone = StatusBadgeTone.Success,
        )
      }
    }

    // Top-right selection state indicator
    if (isSelectionMode) {
      Icon(
        imageVector = if (isSelected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
        contentDescription = if (isSelected) "Selected" else "Not selected",
        tint = if (isSelected) colors.brandYellow else colors.inkInverse,
        modifier = Modifier
          .align(Alignment.TopEnd)
          .padding(CharmeraSpacing.Xs)
          .size(CharmeraSpacing.Xl),
      )
    }
  }
}

@Composable
private fun MediaDetailSheetContent(
  item: CameraMediaItem,
  exifInspection: JpegExifInspection?,
  thumbnailLoader: ThumbnailLoader?,
  isImporting: Boolean,
  onSaveClick: () -> Unit,
  onClose: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  var previewBitmap by remember(item.uriString) {
    mutableStateOf<ImageBitmap?>(thumbnailLoader?.getCached(item.uriString))
  }

  LaunchedEffect(item.uriString, item.type) {
    if (item.type == MediaType.Photo && previewBitmap == null && thumbnailLoader != null) {
      previewBitmap = thumbnailLoader.loadThumbnail(item.uriString, targetPx = 1080)
    }
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Lg),
  ) {
    val formattedTime = exifInspection?.resolvedDate?.exifFormatted
      ?: Instant.ofEpochMilli(item.lastModifiedEpochMs)
        .atZone(ZoneId.systemDefault())
        .format(TimestampFormatter)

    if (item.type == MediaType.Video) {
      AviVideoPlayerPanel(
        item = item,
        formattedShotDate = formattedTime,
        formattedSize = formatFileSize(item.sizeBytes),
      )
    } else {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(4f / 3f)
          .clip(CharmeraShapes.Panel)
          .background(colors.surfaceSpec)
          .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel),
        contentAlignment = Alignment.Center,
      ) {
        if (previewBitmap != null) {
          Image(
            bitmap = previewBitmap!!,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          CircularProgressIndicator(color = colors.inkPrimary)
        }
      }

      val dateSourceLabel = when (exifInspection?.resolvedDate?.source) {
        CaptureDateSource.UserBatchOffset -> "Batch Date Offset"
        CaptureDateSource.ExifRepairedColon -> "EXIF Fixed (Extra Colon)"
        CaptureDateSource.ExifOriginal -> "EXIF Original"
        CaptureDateSource.Filename -> "Filename Timestamp"
        CaptureDateSource.FileMtime -> "FAT32 File Time"
        else -> "FAT32 File Time"
      }

      val specRows = buildList {
        add(SpecRow("Path", item.relativePath, monoValue = true))
        val dims = if (exifInspection != null && exifInspection.width > 0) {
          "${exifInspection.width} × ${exifInspection.height}"
        } else {
          "1440 × 1080"
        }
        add(SpecRow("Type", "JPEG Photo ($dims)"))
        add(SpecRow("Shot Date", formattedTime, monoValue = true))
        add(SpecRow("Date Source", dateSourceLabel))
        if (exifInspection?.needsRepair == true) {
          add(SpecRow("EXIF Health", "Will repair losslessly on save"))
        }
        add(SpecRow("Size", formatFileSize(item.sizeBytes), monoValue = true))
        add(SpecRow("Destination", "DCIM/Charmera", monoValue = true))
      }

      CharmeraSpecCard(
        title = item.displayName,
        rows = specRows,
      )
    }

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(bottom = CharmeraSpacing.Lg),
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      CharmeraPillButton(
        text = "Close",
        onClick = onClose,
        variant = CharmeraButtonVariant.Outlined,
        modifier = Modifier.weight(1f),
      )
      CharmeraPillButton(
        text = if (item.type == MediaType.Photo) "Save Photo" else "Transcode & Save",
        onClick = onSaveClick,
        enabled = !isImporting,
        variant = CharmeraButtonVariant.Primary,
        modifier = Modifier.weight(1f),
      )
    }
  }
}

@Composable
private fun InlineNoticeBanner(
  message: String,
  isError: Boolean,
  onDismiss: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  val bg = if (isError) colors.statusErrorBg else colors.statusWarningBg
  val fg = if (isError) colors.statusError else colors.inkPrimary

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .background(bg)
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = message,
      style = CharmeraTheme.type.body,
      color = fg,
      modifier = Modifier.weight(1f),
    )
    IconButton(onClick = onDismiss) {
      Icon(
        imageVector = Icons.Outlined.Close,
        contentDescription = "Dismiss notice",
        tint = fg,
      )
    }
  }
}

private fun formatFileSize(bytes: Long): String {
  if (bytes < 1024L) return "$bytes B"
  val kb = bytes / 1024.0
  if (kb < 1024.0) return "%.1f KB".format(Locale.US, kb)
  val mb = kb / 1024.0
  return "%.2f MB".format(Locale.US, mb)
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun ConnectedGalleryPreview() {
  val nowMs = 1797937200000L // 2026-12-22
  val sampleItems = listOf(
    CameraMediaItem("1", "PICT0000.jpg", "DCIM/PICT0000.jpg", "content://preview/1", MediaType.Photo, 153_581, nowMs, isSynced = true, sourceKind = MediaSourceKind.SafCameraVolume),
    CameraMediaItem("2", "PICT0001.jpg", "DCIM/PICT0001.jpg", "content://preview/2", MediaType.Photo, 145_833, nowMs - 60_000, isSynced = false, sourceKind = MediaSourceKind.SafCameraVolume),
    CameraMediaItem("3", "MOVI0004.avi", "DCIM/MOVI0004.avi", "content://preview/3", MediaType.Video, 11_103_744, nowMs - 120_000, isSynced = false, sourceKind = MediaSourceKind.SafCameraVolume),
    CameraMediaItem("4", "PICT0003.jpg", "DCIM/PICT0003.jpg", "content://preview/4", MediaType.Photo, 191_229, nowMs - 86_400_000, isSynced = true, sourceKind = MediaSourceKind.SafCameraVolume),
  )
  CharmeraTheme {
    CameraGalleryScreen(
      uiState = CameraGalleryUiState(
        activeSource = MediaSourceKind.SafCameraVolume,
        connectedFolderLabel = "Charmera (/DCIM)",
        allItems = sampleItems,
      ),
      thumbnailLoader = null,
      onSelectCameraFolder = {},
      onRefresh = {},
      onDisconnect = {},
      onSelectFilter = {},
      onToggleSelection = {},
      onSelectAll = {},
      onClearSelection = {},
      onInspectItem = {},
      onSaveSingleItem = {},
      onSaveSelected = {},
      onSaveSelectedWithOffset = {},
      onDismissBanner = {},
    )
  }
}
