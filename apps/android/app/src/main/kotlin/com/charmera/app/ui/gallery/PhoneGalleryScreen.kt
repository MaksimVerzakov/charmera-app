package com.charmera.app.ui.gallery

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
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
import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraEmptyState
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.components.GalleryTab
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.model.MediaType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val GalleryDateHeaderFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault())

/**
 * Main gallery screen always displaying photos or videos from the phone's `DCIM/Charmera` folder.
 *
 * Connection states:
 * - Disconnected & empty: centered large block suggesting to connect Charmera.
 * - Disconnected & has media: compact top banner suggesting to connect Charmera above the grid.
 * - Connected & syncing: live progress card above the grid; items appear as sync commits them.
 */
@Composable
fun PhoneGalleryScreen(
  uiState: PhoneGalleryUiState,
  syncState: SyncUiState,
  activeTab: GalleryTab,
  thumbnailLoader: ThumbnailLoader?,
  onConnectCamera: () -> Unit,
  onCancelSync: () -> Unit,
  onDismissBanner: () -> Unit,
  onItemClick: (PhoneMediaItem) -> Unit,
  onToggleSelection: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val dateGroups = when (activeTab) {
    GalleryTab.Photos -> uiState.photoDateGroups
    GalleryTab.Videos -> uiState.videoDateGroups
  }
  val hasItems = dateGroups.isNotEmpty()
  val isSyncingNow = syncState.isRunning || uiState.isMountingCamera

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.surfaceCanvas),
  ) {
    if (uiState.errorMessage != null) {
      GalleryNoticeBanner(
        message = uiState.errorMessage,
        isError = true,
        onDismiss = onDismissBanner,
      )
    } else if (uiState.statusBannerMessage != null) {
      GalleryNoticeBanner(
        message = uiState.statusBannerMessage,
        isError = false,
        onDismiss = onDismissBanner,
      )
    }

    if (isSyncingNow) {
      ActiveSyncTopBanner(
        statusText = if (uiState.isMountingCamera) {
          "Connecting to Charmera..."
        } else {
          syncState.progressText ?: "Syncing from Charmera..."
        },
        progressFraction = if (uiState.isMountingCamera) null else syncState.progressFraction,
        canCancel = syncState.isRunning,
        onCancelSync = onCancelSync,
      )
    }

    when {
      uiState.isLoadingGallery && !hasItems -> {
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          CircularProgressIndicator(color = colors.inkPrimary)
        }
      }

      !hasItems -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = CharmeraSpacing.Lg)
            .padding(bottom = CharmeraSpacing.Xxl * 3),
          contentAlignment = Alignment.Center,
        ) {
          if (!uiState.isDeviceConnected) {
            val isVideos = activeTab == GalleryTab.Videos
            CharmeraEmptyState(
              headline = if (isVideos) "No videos yet" else "Connect your Charmera",
              body = if (isVideos) {
                "Connect your Charmera over USB-C to automatically sync videos to your phone gallery."
              } else {
                "Plug your Charmera into USB-C to automatically sync your photos and videos to your phone."
              },
              badgeText = null,
              primaryActionLabel = "Connect Charmera",
              onPrimaryAction = onConnectCamera,
            )
          } else {
            val isVideos = activeTab == GalleryTab.Videos
            CharmeraEmptyState(
              headline = if (isSyncingNow) {
                "Syncing your Charmera..."
              } else if (isVideos) {
                "No videos yet"
              } else {
                "No photos yet"
              },
              body = if (isSyncingNow) {
                "New photos and videos from your Charmera will appear here automatically."
              } else {
                "Your Charmera is connected. Shoot new moments and plug in anytime to sync them here."
              },
              badgeText = null,
            )
          }
        }
      }

      else -> {
        LazyVerticalGrid(
          columns = GridCells.Fixed(3),
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(
            start = CharmeraSpacing.Lg,
            end = CharmeraSpacing.Lg,
            top = CharmeraSpacing.Md,
            bottom = CharmeraSpacing.Xxl * 3 + CharmeraSpacing.Lg,
          ),
          horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
          verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
        ) {
          if (!uiState.isDeviceConnected && !isSyncingNow) {
            item(
              key = "connect_charmera_top_banner",
              span = { GridItemSpan(maxLineSpan) },
            ) {
              CompactConnectCharmeraCard(
                onConnectClick = onConnectCamera,
                modifier = Modifier.padding(bottom = CharmeraSpacing.Sm),
              )
            }
          }

          dateGroups.forEach { group ->
            item(
              key = "date_${group.date}",
              span = { GridItemSpan(maxLineSpan) },
            ) {
              PhoneDateHeader(
                date = group.date,
                count = group.items.size,
                isVideoTab = activeTab == GalleryTab.Videos,
              )
            }

            items(
              items = group.items,
              key = { it.id },
            ) { item ->
              val isSelected = item.id in uiState.selectedIds
              PhoneMediaTile(
                item = item,
                thumbnailLoader = thumbnailLoader,
                isSelectionMode = uiState.isSelectionMode,
                isSelected = isSelected,
                onClick = {
                  if (uiState.isSelectionMode) {
                    onToggleSelection(item.id)
                  } else {
                    onItemClick(item)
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

@Composable
private fun CompactConnectCharmeraCard(
  onConnectClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  Row(
    modifier = modifier
      .fillMaxWidth()
      .clip(CharmeraShapes.Panel)
      .background(colors.surfaceSpec)
      .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
  ) {
    Box(
      modifier = Modifier
        .size(CharmeraSpacing.Xl + CharmeraSpacing.Md)
        .clip(CharmeraShapes.Full)
        .background(colors.surfaceCanvas)
        .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Full),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Outlined.Usb,
        contentDescription = null,
        tint = colors.inkPrimary,
        modifier = Modifier.size(CharmeraSpacing.Lg + CharmeraSpacing.Xs),
      )
    }

    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
    ) {
      Text(
        text = "Connect Charmera",
        style = CharmeraTheme.type.label,
        color = colors.inkPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = "Plug in over USB-C to sync new shots",
        style = CharmeraTheme.type.body,
        color = colors.inkSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }

    CharmeraPillButton(
      text = "Connect",
      onClick = onConnectClick,
      variant = CharmeraButtonVariant.Primary,
    )
  }
}

@Composable
private fun ActiveSyncTopBanner(
  statusText: String,
  progressFraction: Float?,
  canCancel: Boolean,
  onCancelSync: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm)
      .clip(CharmeraShapes.Panel)
      .background(colors.surfaceSpec)
      .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = statusText,
        style = CharmeraTheme.type.monoMeta,
        color = colors.inkPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (canCancel) {
        IconButton(onClick = onCancelSync) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = "Cancel sync",
            tint = colors.inkSecondary,
          )
        }
      }
    }
    if (progressFraction != null) {
      LinearProgressIndicator(
        progress = { progressFraction.coerceIn(0f, 1f) },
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
private fun PhoneDateHeader(
  date: LocalDate,
  count: Int,
  isVideoTab: Boolean,
) {
  val colors = CharmeraTheme.colors
  val unit = if (isVideoTab) {
    if (count == 1) "VIDEO" else "VIDEOS"
  } else {
    if (count == 1) "PHOTO" else "PHOTOS"
  }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = CharmeraSpacing.Md, bottom = CharmeraSpacing.Sm),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Bottom,
  ) {
    Text(
      text = date.format(GalleryDateHeaderFormatter),
      style = CharmeraTheme.type.title,
      color = colors.inkPrimary,
    )
    Text(
      text = "$count $unit",
      style = CharmeraTheme.type.monoMeta,
      color = colors.inkSecondary,
    )
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneMediaTile(
  item: PhoneMediaItem,
  thumbnailLoader: ThumbnailLoader?,
  isSelectionMode: Boolean,
  isSelected: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  var thumbnail by remember(item.contentUriString) {
    mutableStateOf<ImageBitmap?>(thumbnailLoader?.getCached(item.contentUriString))
  }

  LaunchedEffect(item.contentUriString, item.type) {
    if (thumbnail == null && thumbnailLoader != null) {
      thumbnail = if (item.type == MediaType.Photo) {
        thumbnailLoader.loadThumbnail(item.contentUriString)
      } else {
        thumbnailLoader.loadVideoThumbnail(item.contentUriString, isAvi = item.isAvi)
      }
    }
  }

  val borderColor = if (isSelected) colors.brandYellow else colors.borderHairline
  val borderWidth = if (isSelected) CharmeraBorders.Emphasis else CharmeraBorders.Hairline

  Box(
    modifier = Modifier
      .fillMaxWidth()
      .aspectRatio(1f)
      .clip(CharmeraShapes.Card)
      .background(if (item.type == MediaType.Video) colors.surfaceTicker else colors.surfaceSpec)
      .border(borderWidth, borderColor, CharmeraShapes.Card)
      .combinedClickable(
        role = Role.Button,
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
    } else if (item.type == MediaType.Video) {
      Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Outlined.PlayCircleOutline,
          contentDescription = item.displayName,
          tint = colors.inkInverse,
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
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.padding(horizontal = CharmeraSpacing.Xs),
        )
      }
    }

    if (item.type == MediaType.Video) {
      val durationLabel = PhoneMediaGrouper.formatDuration(item.durationMs)
        ?: if (item.isAvi) "AVI" else null
      Row(
        modifier = Modifier
          .align(Alignment.TopEnd)
          .padding(CharmeraSpacing.Xs)
          .clip(CharmeraShapes.Pill)
          .background(colors.surfaceTicker)
          .padding(horizontal = CharmeraSpacing.Sm, vertical = CharmeraSpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
      ) {
        if (durationLabel != null) {
          Text(
            text = durationLabel,
            style = CharmeraTheme.type.monoMeta,
            color = colors.inkInverse,
          )
        }
        Icon(
          imageVector = Icons.Outlined.PlayCircleOutline,
          contentDescription = null,
          tint = colors.inkInverse,
          modifier = Modifier.size(CharmeraSpacing.Md),
        )
      }
    }

    if (isSelectionMode) {
      Box(
        modifier = Modifier
          .align(Alignment.TopStart)
          .padding(CharmeraSpacing.Xs)
          .clip(CharmeraShapes.Full)
          .background(if (isSelected) colors.surfaceCanvas else colors.surfaceTicker),
      ) {
        Icon(
          imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
          contentDescription = if (isSelected) "Selected" else "Not selected",
          tint = if (isSelected) colors.brandYellow else colors.inkInverse,
          modifier = Modifier.size(CharmeraSpacing.Xl),
        )
      }
    }
  }
}

@Composable
private fun GalleryNoticeBanner(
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
