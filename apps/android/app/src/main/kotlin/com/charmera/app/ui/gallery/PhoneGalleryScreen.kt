package com.charmera.app.ui.gallery

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.RelativeDateFormatter
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.spokenDescription
import com.charmera.app.ui.components.CharmeraCard
import com.charmera.app.ui.components.CharmeraConnectionCard
import com.charmera.app.ui.components.CharmeraEditionCard
import com.charmera.app.ui.components.CharmeraEmptyState
import com.charmera.app.ui.components.GalleryTab
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraElevation
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.gallery.BentoBlock
import com.charmera.core.gallery.BentoGridPlanner
import com.charmera.core.gallery.SmartCropFocalPoint
import com.charmera.core.model.MediaType
import kotlinx.coroutines.delay

/**
 * Main gallery screen always displaying photos or videos from the phone's Charmera folders
 * as a continuous edge-to-edge Google Photos-style 3x3 bento stream with a floating date pill
 * and deterministic smart focal-point cropping.
 */
@Composable
fun PhoneGalleryScreen(
  uiState: PhoneGalleryUiState,
  syncState: SyncUiState,
  activeTab: GalleryTab,
  thumbnailLoader: ThumbnailLoader?,
  onConnectCamera: () -> Unit,
  onCancelSync: () -> Unit,
  onSyncNow: () -> Unit,
  onDismissSyncProblem: () -> Unit,
  onItemClick: (PhoneMediaItem) -> Unit,
  selectedEdition: BlindBoxEdition,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  onToggleSelection: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val tabItems = when (activeTab) {
    GalleryTab.Photos -> uiState.photos
    GalleryTab.Videos -> uiState.videos
  }
  val hasItems = tabItems.isNotEmpty()
  val isSyncingNow = syncState.isRunning || uiState.isMountingCamera
  val isGalleryEmpty = uiState.allMedia.isEmpty() && !uiState.isLoadingGallery

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.surfaceCanvas),
  ) {
    // The empty gallery's connection card shows sync progress itself
    if (uiState.isMountingCamera || (syncState.isRunning && !isGalleryEmpty)) {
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
    } else if (!syncState.isRunning && syncState.problem != null) {
      SyncProblemBanner(
        problem = syncState.problem,
        canRetry = uiState.isCameraMounted,
        onRetry = onSyncNow,
        onDismiss = onDismissSyncProblem,
      )
    }

    when {
      uiState.isLoadingGallery && !hasItems -> {
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          CircularProgressIndicator(color = colors.accent)
        }
      }

      isGalleryEmpty -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(CharmeraSpacing.Lg),
          verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Lg),
        ) {
          CharmeraEditionCard(
            selectedEdition = selectedEdition,
            onSelectEdition = onSelectEdition,
          )
          CharmeraConnectionCard(
            // The banner above already shows a sync problem
            syncState = syncState.copy(problem = null),
            isDeviceConnected = uiState.isCameraMounted,
            isUsbAttached = uiState.isUsbAttachedOnly,
            cameraStorageStats = uiState.cameraStorageStats,
            onConnectCamera = onConnectCamera,
            onCancelSync = onCancelSync,
            onSyncNow = onSyncNow,
          )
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
          CharmeraEmptyState(
            headline = when {
              isSyncingNow -> "Syncing..."
              activeTab == GalleryTab.Videos -> "No videos yet"
              else -> "No photos yet"
            },
            body = when {
              isSyncingNow -> "Importing from Charmera."
              uiState.isDeviceConnected -> "Shoot and plug in anytime to sync."
              else -> "Plug in over USB-C to sync."
            },
            primaryActionLabel = when {
              isSyncingNow -> null
              uiState.isCameraMounted -> "Sync now"
              else -> "Connect"
            },
            onPrimaryAction = if (uiState.isCameraMounted) onSyncNow else onConnectCamera,
          )
        }
      }

      else -> {
        val tileGap = CharmeraSizes.GridGap
        val blocks = remember(tabItems.size, activeTab) {
          BentoGridPlanner.partition(tabItems.size, seed = activeTab.ordinal)
        }
        val listState = rememberLazyListState()
        val isPreview = LocalInspectionMode.current

        val activeDateLabel by remember(tabItems, blocks) {
          derivedStateOf {
            val visibleBlockIdx = listState.firstVisibleItemIndex
              .coerceIn(0, (blocks.size - 1).coerceAtLeast(0))
            val firstItemIdx = blocks.getOrNull(visibleBlockIdx)?.cells?.firstOrNull()?.itemIndex ?: 0
            val epochMs = tabItems.getOrNull(firstItemIdx)?.capturedEpochMs ?: return@derivedStateOf null
            RelativeDateFormatter.formatEpochMs(epochMs)
          }
        }

        // The date shows when the gallery opens and while scrolling, then fades so photos stay unobstructed
        var showFloatingDate by remember { mutableStateOf(true) }
        LaunchedEffect(listState.isScrollInProgress, activeDateLabel, isPreview) {
          if (isPreview) {
            showFloatingDate = true
          } else if (listState.isScrollInProgress) {
            showFloatingDate = true
          } else if (showFloatingDate) {
            delay(1_600L)
            showFloatingDate = false
          }
        }

        Box(
          modifier = Modifier
            .weight(1f)
            .fillMaxWidth(),
        ) {
          LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
              top = tileGap,
              bottom = CharmeraSizes.BottomBarClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(tileGap),
          ) {
            itemsIndexed(
              items = blocks,
              key = { blockIdx, block -> "bento_${activeTab.name}_${blockIdx}_${block.variant.name}" },
            ) { _, block ->
              BentoBlockGrid(
                block = block,
                gap = tileGap,
                modifier = Modifier.fillMaxWidth(),
              ) { cell ->
                val item = tabItems[cell.itemIndex]
                val isSelected = item.id in uiState.selectedIds
                val isHero = cell.colSpan > 1 || cell.rowSpan > 1
                PhoneMediaTile(
                  item = item,
                  thumbnailLoader = thumbnailLoader,
                  isHero = isHero,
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

          FloatingDatePillOverlay(
            visible = showFloatingDate && activeDateLabel != null,
            label = activeDateLabel.orEmpty(),
            modifier = Modifier
              .align(Alignment.TopCenter)
              .padding(top = CharmeraSpacing.Md),
          )
        }
      }
    }
  }
}

@Composable
private fun FloatingDatePillOverlay(
  visible: Boolean,
  label: String,
  modifier: Modifier = Modifier,
) {
  AnimatedVisibility(
    visible = visible,
    enter = fadeIn(),
    exit = fadeOut(),
    modifier = modifier,
  ) {
    FloatingDatePill(label = label)
  }
}

@Composable
private fun FloatingDatePill(
  label: String,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  Surface(
    modifier = modifier,
    shape = CharmeraShapes.Pill,
    color = colors.surfaceFloating,
    shadowElevation = CharmeraElevation.Floating,
    border = BorderStroke(CharmeraBorders.Hairline, colors.borderHairline),
  ) {
    Text(
      text = label,
      style = CharmeraTheme.type.label,
      color = colors.inkPrimary,
      modifier = Modifier.padding(
        horizontal = CharmeraSpacing.Md,
        vertical = CharmeraSpacing.Sm,
      ),
    )
  }
}

/**
 * Pixel-exact 3-column bento block layout measuring each `BentoCell` (`1x1`, `2x2`, `2x3`, `3x2`)
 * across the full viewport width with a crisp 2dp micro-gap.
 */
@Composable
private fun BentoBlockGrid(
  block: BentoBlock,
  gap: Dp,
  modifier: Modifier = Modifier,
  cellContent: @Composable (com.charmera.core.gallery.BentoCell) -> Unit,
) {
  Layout(
    content = {
      for (cell in block.cells) {
        cellContent(cell)
      }
    },
    modifier = modifier,
  ) { measurables, constraints ->
    val gapPx = gap.roundToPx()
    val totalWidth = constraints.maxWidth
    val cellSize = ((totalWidth - gapPx * 2) / 3).coerceAtLeast(1)
    // Distribute any 1-2px remainder cleanly to the last column so right edge stays flush
    val extraRightPx = (totalWidth - (cellSize * 3 + gapPx * 2)).coerceAtLeast(0)

    val placeables = measurables.mapIndexed { idx, measurable ->
      val cell = block.cells[idx]
      val touchesRightEdge = (cell.col + cell.colSpan) == 3
      val w = cellSize * cell.colSpan + gapPx * (cell.colSpan - 1) + if (touchesRightEdge) extraRightPx else 0
      val h = cellSize * cell.rowSpan + gapPx * (cell.rowSpan - 1)
      measurable.measure(Constraints.fixed(w.coerceAtLeast(1), h.coerceAtLeast(1)))
    }

    val totalHeight = (cellSize * block.rowCount + gapPx * (block.rowCount - 1)).coerceAtLeast(1)
    layout(totalWidth, totalHeight) {
      placeables.forEachIndexed { idx, placeable ->
        val cell = block.cells[idx]
        val x = cell.col * (cellSize + gapPx)
        val y = cell.row * (cellSize + gapPx)
        placeable.placeRelative(x, y)
      }
    }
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
  CharmeraCard(
    modifier = Modifier.padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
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
          color = colors.accent,
          trackColor = colors.borderHairline,
        )
      } else {
        LinearProgressIndicator(
          modifier = Modifier.fillMaxWidth(),
          color = colors.accent,
          trackColor = colors.borderHairline,
        )
      }
    }
  }
}

@Composable
private fun SyncProblemBanner(
  problem: String,
  canRetry: Boolean,
  onRetry: () -> Unit,
  onDismiss: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  CharmeraCard(
    modifier = Modifier.padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = CharmeraSpacing.Lg, end = CharmeraSpacing.Xs)
        .padding(vertical = CharmeraSpacing.Xs),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = if (canRetry) problem else "$problem Reconnect Charmera to try again.",
        style = CharmeraTheme.type.body,
        color = colors.inkPrimary,
        modifier = Modifier
          .weight(1f)
          .semantics { liveRegion = LiveRegionMode.Polite },
      )
      if (canRetry) {
        TextButton(onClick = onRetry) {
          Text(
            text = "Try again",
            style = CharmeraTheme.type.label,
            color = colors.inkPrimary,
          )
        }
      }
      IconButton(onClick = onDismiss) {
        Icon(
          imageVector = Icons.Outlined.Close,
          contentDescription = "Dismiss",
          tint = colors.inkSecondary,
        )
      }
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneMediaTile(
  item: PhoneMediaItem,
  thumbnailLoader: ThumbnailLoader?,
  isHero: Boolean,
  isSelectionMode: Boolean,
  isSelected: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  var thumbnail by remember(item.contentUriString) {
    mutableStateOf<ImageBitmap?>(thumbnailLoader?.getCached(item.contentUriString))
  }
  var focalPoint by remember(item.contentUriString) {
    mutableStateOf(thumbnailLoader?.getCachedFocalPoint(item.contentUriString) ?: SmartCropFocalPoint.Center)
  }

  LaunchedEffect(item.contentUriString, item.type, isHero) {
    if (thumbnailLoader != null && item.contentUriString.isNotBlank()) {
      if (thumbnail == null) {
        val targetPx = if (isHero) 720 else 360
        thumbnail = if (item.type == MediaType.Photo) {
          thumbnailLoader.loadThumbnail(item.contentUriString, targetPx = targetPx)
        } else {
          thumbnailLoader.loadVideoThumbnail(item.contentUriString, targetPx = targetPx, isAvi = item.isAvi)
        }
      }
      thumbnailLoader.getCachedFocalPoint(item.contentUriString)?.let { cached ->
        focalPoint = cached
      }
    }
  }

  val description = remember(item) { item.spokenDescription() }
  val focalAlignment = remember(focalPoint) {
    BiasAlignment(
      horizontalBias = focalPoint.horizontalBias,
      verticalBias = focalPoint.verticalBias,
    )
  }

  val selectionInset by animateDpAsState(
    targetValue = if (isSelected) CharmeraSpacing.Md else 0.dp,
    label = "selectionInset",
  )
  val mediaShape = if (isSelected) CharmeraShapes.Card else CharmeraShapes.Xs
  val cellBackdrop = if (isSelected) {
    colors.surfaceSpec
  } else if (item.type == MediaType.Video) {
    colors.surfaceTicker
  } else {
    colors.surfaceSpec
  }
  val innerSurface = if (item.type == MediaType.Video) {
    colors.surfaceTicker
  } else if (isSelected) {
    colors.surfaceCanvas
  } else {
    colors.surfaceSpec
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .clip(CharmeraShapes.Xs)
      .background(cellBackdrop)
      .semantics {
        contentDescription = description
        if (isSelectionMode) selected = isSelected
      }
      .combinedClickable(
        role = Role.Button,
        onClick = onClick,
        onLongClick = onLongClick,
      ),
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(selectionInset)
        .clip(mediaShape)
        .background(innerSurface),
    ) {
      if (thumbnail != null) {
        Image(
          bitmap = thumbnail!!,
          contentDescription = null,
          contentScale = ContentScale.Crop,
          alignment = focalAlignment,
          modifier = Modifier.fillMaxSize(),
        )
      } else if (item.type == MediaType.Video) {
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Outlined.PlayCircleOutline,
            contentDescription = null,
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
            modifier = Modifier
              .padding(horizontal = CharmeraSpacing.Xs)
              .clearAndSetSemantics {},
          )
        }
      }

      if (item.type == MediaType.Video) {
        val durationLabel = PhoneMediaGrouper.formatDuration(item.durationMs)
        Row(
          modifier = Modifier
            .align(Alignment.BottomEnd)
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
    }

    if (isSelectionMode) {
        Box(
          modifier = Modifier
            .align(Alignment.TopStart)
            .padding(CharmeraSpacing.Sm)
            .clip(CharmeraShapes.Full)
            .background(
              if (isSelected) {
                colors.accent
              } else {
                colors.surfaceTicker.copy(alpha = 0.35f)
              },
            ),
        ) {
          Icon(
            imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (isSelected) colors.accentContent else colors.inkInverse,
            modifier = Modifier.size(CharmeraSpacing.Xl),
          )
        }
    }
  }
}
