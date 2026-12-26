package com.charmera.app.ui.gallery

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.charmera.app.data.media.PhoneMediaGrouper
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.RelativeDateFormatter
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.media.spokenDescription
import com.charmera.app.ui.components.CharmeraEditionCard
import com.charmera.app.ui.components.CharmeraEmptyState
import com.charmera.app.ui.components.CharmeraFastScroller
import com.charmera.app.ui.components.CharmeraStorageCard
import com.charmera.app.ui.components.CharmeraSyncCard
import com.charmera.app.ui.components.GalleryTab
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraElevation
import com.charmera.app.ui.theme.CharmeraMotion
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.app.ui.viewer.MediaTilePositions
import com.charmera.core.gallery.BentoBlock
import com.charmera.core.gallery.BentoGridPlanner
import com.charmera.core.gallery.SmartCropFocalPoint
import com.charmera.core.model.MediaType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val DATE_LINGER_MS = 1_000L
private const val FAST_SCROLL_DECODE_DEFER_MS = 120L

/**
 * Main gallery screen always displaying photos or videos from the phone's Charmatic folders
 * as a continuous edge-to-edge Google Photos-style bento stream, three columns wide or six on a wide
 * screen, with a floating date pill and deterministic smart focal-point cropping.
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
  onCleanUpCharmera: () -> Unit,
  onItemClick: (PhoneMediaItem) -> Unit,
  selectedEdition: BlindBoxEdition,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  onOpenBlindBox: () -> Unit,
  onToggleSelection: (String) -> Unit = {},
  tilePositions: MediaTilePositions = remember { MediaTilePositions() },
  viewedItemId: String? = null,
  isViewerOpen: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  // Kept here so each mode comes back where it was left
  val listStates = GalleryTab.entries.associateWith { rememberLazyListState() }
  val anchors = GalleryTab.entries.associateWith {
    rememberSaveable(saver = GalleryAnchor.Saver) { GalleryAnchor() }
  }

  BoxWithConstraints(
    modifier = modifier
      .fillMaxSize()
      .background(colors.surfaceCanvas),
  ) {
    val columns = if (maxWidth >= CharmeraSizes.WideGridMinWidth) {
      BentoGridPlanner.WIDE_COLUMNS
    } else {
      BentoGridPlanner.NARROW_COLUMNS
    }
    val gridWidthPx = constraints.maxWidth
    // Both modes slide with the switch below, so nothing fades through anything else
    AnimatedContent(
      targetState = activeTab,
      transitionSpec = {
        val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
        slideInHorizontally(CharmeraMotion.spatial(IntOffset.VisibilityThreshold)) { width -> direction * width }
          .togetherWith(
            slideOutHorizontally(CharmeraMotion.spatial(IntOffset.VisibilityThreshold)) { width -> -direction * width },
          )
      },
      label = "galleryModeContent",
      modifier = Modifier.fillMaxSize(),
    ) { tab ->
      GalleryModeContent(
        uiState = uiState,
        syncState = syncState,
        tab = tab,
        isCurrentTab = tab == activeTab,
        listState = listStates.getValue(tab),
        anchor = anchors.getValue(tab),
        columns = columns,
        gridWidthPx = gridWidthPx,
        thumbnailLoader = thumbnailLoader,
        onConnectCamera = onConnectCamera,
        onCancelSync = onCancelSync,
        onSyncNow = onSyncNow,
        onCleanUpCharmera = onCleanUpCharmera,
        onItemClick = onItemClick,
        selectedEdition = selectedEdition,
        onSelectEdition = onSelectEdition,
        onOpenBlindBox = onOpenBlindBox,
        onToggleSelection = onToggleSelection,
        tilePositions = tilePositions,
        viewedItemId = viewedItemId,
        isViewerOpen = isViewerOpen,
      )
    }
  }
}

/**
 * The item at the top of the grid and the column count it was seen in. Turning the phone rearranges
 * every block, so the scroll position alone would land on other photos.
 */
private class GalleryAnchor(var itemIndex: Int = 0, var columns: Int = 0) {
  companion object {
    val Saver = listSaver<GalleryAnchor, Int>(
      save = { listOf(it.itemIndex, it.columns) },
      restore = { (itemIndex, columns) -> GalleryAnchor(itemIndex, columns) },
    )
  }
}

@Composable
private fun GalleryModeContent(
  uiState: PhoneGalleryUiState,
  syncState: SyncUiState,
  tab: GalleryTab,
  isCurrentTab: Boolean,
  listState: LazyListState,
  anchor: GalleryAnchor,
  columns: Int,
  gridWidthPx: Int,
  thumbnailLoader: ThumbnailLoader?,
  onConnectCamera: () -> Unit,
  onCancelSync: () -> Unit,
  onSyncNow: () -> Unit,
  onCleanUpCharmera: () -> Unit,
  onItemClick: (PhoneMediaItem) -> Unit,
  selectedEdition: BlindBoxEdition,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  onOpenBlindBox: () -> Unit,
  onToggleSelection: (String) -> Unit,
  tilePositions: MediaTilePositions,
  viewedItemId: String?,
  isViewerOpen: Boolean,
) {
  val colors = CharmeraTheme.colors
  val tabItems = when (tab) {
    GalleryTab.Photos -> uiState.photos
    GalleryTab.Videos -> uiState.videos
  }
  val hasItems = tabItems.isNotEmpty()
  val isSyncingNow = syncState.isRunning || uiState.isMountingCamera

  when {
    uiState.isLoadingGallery && !hasItems -> {
      Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        CircularProgressIndicator(color = colors.accent)
      }
    }

    uiState.isGalleryEmpty -> {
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
          onOpenBlindBox = onOpenBlindBox,
        )
        CharmeraStorageCard(
          isDeviceConnected = uiState.isCameraMounted,
          cameraStorageStats = uiState.cameraStorageStats,
          cleanupState = uiState.cleanupState,
          canCleanUp = !isSyncingNow,
          onCleanUpCharmera = onCleanUpCharmera,
        )
        CharmeraSyncCard(
          syncState = syncState,
          isConnecting = uiState.isMountingCamera,
          isDeviceConnected = uiState.isCameraMounted,
          isUsbAttached = uiState.isUsbAttachedOnly,
          cameraProblem = uiState.cameraProblem,
          canSync = !uiState.cleanupState.isBusy,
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
          // Scrollable so that pull to sync works here too
          .verticalScroll(rememberScrollState())
          .padding(horizontal = CharmeraSpacing.Lg)
          .padding(bottom = CharmeraSpacing.Xxl * 3),
        contentAlignment = Alignment.Center,
      ) {
        CharmeraEmptyState(
          headline = if (tab == GalleryTab.Videos) "No videos yet" else "No photos yet",
          body = when {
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
      GalleryGridContent(
        tab = tab,
        tabItems = tabItems,
        isCurrentTab = isCurrentTab,
        listState = listState,
        anchor = anchor,
        columns = columns,
        gridWidthPx = gridWidthPx,
        thumbnailLoader = thumbnailLoader,
        isSelectionMode = uiState.isSelectionMode,
        selectedIds = uiState.selectedIds,
        tilePositions = tilePositions,
        viewedItemId = viewedItemId,
        isViewerOpen = isViewerOpen,
        onItemClick = onItemClick,
        onToggleSelection = onToggleSelection,
      )
    }
  }
}

@Composable
private fun GalleryGridContent(
  tab: GalleryTab,
  tabItems: List<PhoneMediaItem>,
  isCurrentTab: Boolean,
  listState: LazyListState,
  anchor: GalleryAnchor,
  columns: Int,
  gridWidthPx: Int,
  thumbnailLoader: ThumbnailLoader?,
  isSelectionMode: Boolean,
  selectedIds: Set<String>,
  tilePositions: MediaTilePositions,
  viewedItemId: String?,
  isViewerOpen: Boolean,
  onItemClick: (PhoneMediaItem) -> Unit,
  onToggleSelection: (String) -> Unit,
) {
  val tileGap = CharmeraSizes.GridGap
  val blocks = remember(tabItems.size, tab, columns) {
    BentoGridPlanner.partition(tabItems.size, seed = tab.ordinal, columns = columns)
  }
  val rowPx = with(LocalDensity.current) {
    val gapPx = tileGap.roundToPx()
    bentoCellSize(gridWidthPx, gapPx, columns) + gapPx
  }

  // Runs before the new columns are laid out, so the old photos stay on screen
  SideEffect {
    if (anchor.columns != columns) {
      val block = blockIndexForItem(blocks, anchor.itemIndex)
      if (anchor.columns != 0 && block >= 0) {
        val row = blocks[block].cells.first { it.itemIndex == anchor.itemIndex }.row
        listState.requestScrollToItem(block, row * rowPx)
      }
      anchor.columns = columns
    }
  }

  // Swiping in the viewer can reach an item whose tile is off screen. Bring the tile into view
  // while the viewer covers the gallery, so the picture has a place to return to.
  LaunchedEffect(viewedItemId, isViewerOpen, columns) {
    if (viewedItemId == null || !isViewerOpen || !isCurrentTab) return@LaunchedEffect
    val itemIndex = tabItems.indexOfFirst { it.id == viewedItemId }
    val blockIdx = blockIndexForItem(blocks, itemIndex)
    if (blockIdx < 0) return@LaunchedEffect
    val cell = blocks[blockIdx].cells.first { it.itemIndex == itemIndex }
    val layout = listState.layoutInfo
    val blockTop = layout.visibleItemsInfo.firstOrNull { it.index == blockIdx }?.offset
    // By tile, not by block: in landscape a block can be taller than the screen
    val isFullyVisible = blockTop != null && blockTop + cell.row * rowPx >= 0 &&
      blockTop + (cell.row + cell.rowSpan) * rowPx <= layout.viewportEndOffset - layout.afterContentPadding
    if (!isFullyVisible) listState.scrollToItem(blockIdx, cell.row * rowPx)
  }

  val isFastScrollingState = remember { mutableStateOf(false) }

  Box(
    modifier = Modifier.fillMaxSize(),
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
        key = { blockIdx, block -> "bento_${tab.name}_${blockIdx}_${block.pattern}" },
        contentType = { _, block -> block.cells.size },
      ) { _, block ->
        BentoBlockGrid(
          block = block,
          gap = tileGap,
          modifier = Modifier.fillMaxWidth(),
        ) { cell ->
          val item = tabItems[cell.itemIndex]
          val isSelected = isSelectionMode && item.id in selectedIds
          val isHero = cell.colSpan > 1 || cell.rowSpan > 1
          PhoneMediaTile(
            item = item,
            thumbnailLoader = thumbnailLoader,
            isHero = isHero,
            isSelectionMode = isSelectionMode,
            isSelected = isSelected,
            isInViewer = item.id == viewedItemId,
            isFastScrollingState = isFastScrollingState,
            tilePositions = tilePositions,
            onItemClick = onItemClick,
            onToggleSelection = onToggleSelection,
          )
        }
      }
    }

    GalleryScrollOverlays(
      listState = listState,
      blocks = blocks,
      tabItems = tabItems,
      rowPx = rowPx,
      isCurrentTab = isCurrentTab,
      anchor = anchor,
      isFastScrollingState = isFastScrollingState,
      modifier = Modifier.fillMaxSize(),
    )
  }
}

/**
 * Isolated scroll-position observer for the floating date pill, right-edge fast-scroll scrubber,
 * and rotation anchor so reading `firstVisibleItemIndex`, `isScrollInProgress`, and day-boundary
 * changes never recomposes the gallery grid or its visible tiles.
 */
@Composable
private fun GalleryScrollOverlays(
  listState: LazyListState,
  blocks: List<BentoBlock>,
  tabItems: List<PhoneMediaItem>,
  rowPx: Int,
  isCurrentTab: Boolean,
  anchor: GalleryAnchor,
  isFastScrollingState: MutableState<Boolean>,
  modifier: Modifier = Modifier,
) {
  val topItemIndex by remember(blocks, rowPx) {
    derivedStateOf {
      val row = (listState.firstVisibleItemScrollOffset + rowPx / 2) / rowPx
      val cells = blocks.getOrNull(listState.firstVisibleItemIndex)?.cells.orEmpty()
      (cells.firstOrNull { row < it.row + it.rowSpan } ?: cells.lastOrNull())?.itemIndex ?: 0
    }
  }

  LaunchedEffect(blocks, rowPx) {
    snapshotFlow { topItemIndex }.collect { anchor.itemIndex = it }
  }

  val hasMoreThanOneScreen by remember(listState) {
    derivedStateOf { listState.canScrollForward || listState.canScrollBackward }
  }

  val activeDateLabel by remember(tabItems, blocks) {
    derivedStateOf {
      val epochMs = tabItems.getOrNull(topItemIndex)?.capturedEpochMs ?: return@derivedStateOf null
      RelativeDateFormatter.formatEpochMs(epochMs)
    }
  }

  val isFastScrolling = isFastScrollingState.value

  // The top-center date shows only while scrolling normally, hiding while the fast-scroll thumb's
  // own attached date bubble is active so two date pills never appear simultaneously.
  var showFloatingDate by remember { mutableStateOf(false) }
  LaunchedEffect(listState.isScrollInProgress, hasMoreThanOneScreen, isFastScrolling) {
    if (isFastScrolling) {
      showFloatingDate = false
    } else if (listState.isScrollInProgress && hasMoreThanOneScreen) {
      showFloatingDate = true
    } else if (showFloatingDate) {
      delay(DATE_LINGER_MS)
      showFloatingDate = false
    }
  }

  Box(modifier = modifier) {
    FloatingDatePillOverlay(
      visible = showFloatingDate && !isFastScrolling && isCurrentTab && activeDateLabel != null,
      label = activeDateLabel.orEmpty(),
      modifier = Modifier
        .align(Alignment.TopCenter)
        .padding(top = CharmeraSpacing.Md),
    )

    CharmeraFastScroller(
      listState = listState,
      blocks = blocks,
      rowPx = rowPx,
      itemCount = tabItems.size,
      timelineKey = tabItems,
      epochMsForItemIndex = { itemIndex -> tabItems.getOrNull(itemIndex)?.capturedEpochMs },
      isActiveTab = isCurrentTab,
      onDraggingChanged = { isFastScrollingState.value = it },
      modifier = Modifier.fillMaxSize(),
    )
  }
}

/** Binary search over monotonically ordered bento blocks to locate [itemIndex] in O(log B). */
internal fun blockIndexForItem(blocks: List<BentoBlock>, itemIndex: Int): Int {
  if (itemIndex < 0 || blocks.isEmpty()) return -1
  var low = 0
  var high = blocks.lastIndex
  while (low <= high) {
    val mid = (low + high) ushr 1
    val cells = blocks[mid].cells
    if (cells.isEmpty()) return -1
    val first = cells.first().itemIndex
    val last = cells.last().itemIndex
    when {
      itemIndex < first -> high = mid - 1
      itemIndex > last -> low = mid + 1
      else -> return mid
    }
  }
  return -1
}

@Composable
private fun FloatingDatePillOverlay(
  visible: Boolean,
  label: String,
  modifier: Modifier = Modifier,
) {
  AnimatedVisibility(
    visible = visible,
    enter = fadeIn(CharmeraMotion.fade()) +
      slideInVertically(CharmeraMotion.spatial(IntOffset.VisibilityThreshold)) { -it / 2 },
    exit = fadeOut(CharmeraMotion.fade()),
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
 * Pixel-exact bento block layout measuring each `BentoCell` (`1x1`, `2x2`, `2x3`, `3x2`)
 * across the full viewport width with a crisp 2dp micro-gap.
 */
@Composable
private fun BentoBlockGrid(
  block: BentoBlock,
  gap: Dp,
  modifier: Modifier = Modifier,
  cellContent: @Composable (com.charmera.core.gallery.BentoCell) -> Unit,
) {
  val measurePolicy = remember(block, gap) {
    MeasurePolicy { measurables, constraints ->
      val gapPx = gap.roundToPx()
      val totalWidth = constraints.maxWidth
      val cellSize = bentoCellSize(totalWidth, gapPx, block.columns)
      // Give any remainder of a few pixels to the last column so right edge stays flush
      val extraRightPx = (totalWidth - (cellSize * block.columns + gapPx * (block.columns - 1))).coerceAtLeast(0)

      val placeables = measurables.mapIndexed { idx, measurable ->
        val cell = block.cells[idx]
        val touchesRightEdge = (cell.col + cell.colSpan) == block.columns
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
  Layout(
    content = {
      for (cell in block.cells) {
        cellContent(cell)
      }
    },
    modifier = modifier,
    measurePolicy = measurePolicy,
  )
}

private fun bentoCellSize(totalWidth: Int, gapPx: Int, columns: Int): Int =
  ((totalWidth - gapPx * (columns - 1)) / columns).coerceAtLeast(1)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneMediaTile(
  item: PhoneMediaItem,
  thumbnailLoader: ThumbnailLoader?,
  isHero: Boolean,
  isSelectionMode: Boolean,
  isSelected: Boolean,
  isInViewer: Boolean,
  isFastScrollingState: State<Boolean>,
  tilePositions: MediaTilePositions,
  onItemClick: (PhoneMediaItem) -> Unit,
  onToggleSelection: (String) -> Unit,
) {
  val colors = CharmeraTheme.colors
  val revision = thumbnailLoader?.revisionOf(item.contentUriString) ?: 0
  var thumbnail by remember(item.contentUriString, revision) {
    mutableStateOf<ImageBitmap?>(thumbnailLoader?.getCached(item.contentUriString))
  }
  var focalPoint by remember(item.contentUriString, revision) {
    mutableStateOf(thumbnailLoader?.getCachedFocalPoint(item.contentUriString) ?: SmartCropFocalPoint.Center)
  }

  LaunchedEffect(item.contentUriString, revision, item.type, isHero) {
    if (thumbnailLoader != null && item.contentUriString.isNotBlank()) {
      // While actively scrubbing the fast-scroll thumb across hundreds of photos, briefly defer
      // uncached disk decodes so transient tiles cancel before touching ContentResolver, while
      // still waking immediately on release or pausing on a target screen.
      if (thumbnail == null && isFastScrollingState.value) {
        withTimeoutOrNull(FAST_SCROLL_DECODE_DEFER_MS) {
          snapshotFlow { isFastScrollingState.value }.first { !it }
        }
      }
      // A tile that grew when the phone turned keeps its small picture until the sharper one is ready
      val targetPx = if (isHero) 720 else 360
      val loaded = if (item.type == MediaType.Photo) {
        thumbnailLoader.loadThumbnail(item.contentUriString, targetPx = targetPx)
      } else {
        thumbnailLoader.loadVideoThumbnail(item.contentUriString, targetPx = targetPx, isAvi = item.isAvi)
      }
      if (loaded != null) thumbnail = loaded
      thumbnailLoader.getCachedFocalPoint(item.contentUriString)?.let { cached ->
        focalPoint = cached
      }
    }
  }

  DisposableEffect(tilePositions, item.id) {
    onDispose { tilePositions.remove(item.id) }
  }

  // Pictures that were not in memory fade in, instead of popping up one by one.
  // Cache hits skip creating an Animatable entirely to keep fast-fling composition lean.
  val hasThumbnail = thumbnail != null
  val needsFadeIn = remember(item.contentUriString, revision) { !hasThumbnail }
  val thumbnailAlpha = if (needsFadeIn) {
    val anim = remember(item.contentUriString, revision) { Animatable(0f) }
    if (hasThumbnail && anim.value < 1f) {
      LaunchedEffect(item.contentUriString, revision) {
        anim.animateTo(1f, CharmeraMotion.fade())
      }
    }
    anim
  } else {
    null
  }

  val description = remember(item.type, item.capturedEpochMs) { item.spokenDescription() }
  val focalAlignment = remember(focalPoint) {
    BiasAlignment(
      horizontalBias = focalPoint.horizontalBias,
      verticalBias = focalPoint.verticalBias,
    )
  }

  // Avoid allocating selection transition & inset animations on every tile while browsing normally
  val startedInSelection = remember { isSelectionMode || isSelected }
  var hasEnteredSelection by remember { mutableStateOf(startedInSelection) }
  if (isSelectionMode || isSelected) hasEnteredSelection = true
  val selectionInset = if (hasEnteredSelection) {
    // Starts unselected, so the tile that starts the selection animates too
    val selectedState = remember { MutableTransitionState(startedInSelection && isSelected) }
    selectedState.targetState = isSelected
    val animatedInset by rememberTransition(selectedState, label = "selection")
      .animateDp(label = "selectionInset") { selected -> if (selected) CharmeraSpacing.Md else 0.dp }
    animatedInset
  } else {
    0.dp
  }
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
      .onPlaced { tilePositions.update(item.id, it) }
      // The viewer draws the picture while it is away from the grid
      .graphicsLayer { alpha = if (isInViewer) 0f else 1f }
      .clip(CharmeraShapes.Xs)
      .background(cellBackdrop)
      .semantics {
        contentDescription = description
        if (isSelectionMode) selected = isSelected
      }
      .combinedClickable(
        role = Role.Button,
        onClick = {
          if (isSelectionMode) onToggleSelection(item.id) else onItemClick(item)
        },
        onLongClick = { onToggleSelection(item.id) },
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
          modifier = Modifier
            .fillMaxSize()
            .then(
              if (thumbnailAlpha != null) {
                Modifier.graphicsLayer { alpha = thumbnailAlpha.value }
              } else {
                Modifier
              },
            ),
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
        val badgeAlpha by animateFloatAsState(
          targetValue = if (isInViewer) 0f else 1f,
          animationSpec = CharmeraMotion.fade(),
          label = "tileBadge",
        )
        val durationLabel = remember(item.durationMs) { PhoneMediaGrouper.formatDuration(item.durationMs) }
        Row(
          modifier = Modifier
            .align(Alignment.BottomEnd)
            .graphicsLayer { alpha = badgeAlpha }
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

    if (hasEnteredSelection) {
      val markVisibility = remember { MutableTransitionState(startedInSelection) }
      markVisibility.targetState = isSelectionMode
      AnimatedVisibility(
        visibleState = markVisibility,
        enter = fadeIn(CharmeraMotion.fade()) + scaleIn(CharmeraMotion.spatial(), initialScale = 0.6f),
        exit = fadeOut(CharmeraMotion.fade()) + scaleOut(CharmeraMotion.spatial(), targetScale = 0.6f),
        modifier = Modifier.align(Alignment.TopStart),
      ) {
        val markColor by animateColorAsState(
          targetValue = if (isSelected) colors.accent else colors.surfaceTicker.copy(alpha = 0.35f),
          animationSpec = CharmeraMotion.fade(),
          label = "selectionMark",
        )
        Box(
          modifier = Modifier
            .padding(CharmeraSpacing.Sm)
            .clip(CharmeraShapes.Full)
            .background(markColor),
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
}
