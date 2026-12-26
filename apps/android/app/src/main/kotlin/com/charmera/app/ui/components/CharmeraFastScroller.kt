package com.charmera.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraElevation
import com.charmera.app.ui.theme.CharmeraMotion
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.gallery.BentoBlock
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private const val THUMB_LINGER_MS = 1_500L
private const val MIN_SCROLLABLE_SCREENS = 1.5f

/**
 * Pure row-accurate mapping between a variable-height bento gallery (`LazyListState`) and a
 * normalized `[0f, 1f]` fast-scroll thumb position.
 */
internal class FastScrollMapping(
  private val blocks: List<BentoBlock>,
) {
  private val prefixRows = IntArray(blocks.size + 1).also { sums ->
    var acc = 0
    for (i in blocks.indices) {
      sums[i] = acc
      acc += blocks[i].rowCount
    }
    sums[blocks.size] = acc
  }

  val totalRows: Int get() = prefixRows[blocks.size]

  fun scrollableRows(viewportHeightPx: Int, rowPx: Int): Float {
    if (totalRows <= 0 || rowPx <= 0 || viewportHeightPx <= 0) return 0f
    val visibleRows = viewportHeightPx.toFloat() / rowPx.toFloat()
    return (totalRows.toFloat() - visibleRows).coerceAtLeast(0f)
  }

  fun fractionForPosition(
    firstVisibleBlockIndex: Int,
    firstVisibleBlockScrollOffsetPx: Int,
    viewportHeightPx: Int,
    rowPx: Int,
    canScrollForward: Boolean,
    canScrollBackward: Boolean,
  ): Float {
    if (!canScrollForward && canScrollBackward) return 1f
    if (!canScrollBackward) return 0f
    val maxScrollRows = scrollableRows(viewportHeightPx, rowPx)
    if (maxScrollRows <= 0f || blocks.isEmpty()) return 0f
    val clampedIdx = firstVisibleBlockIndex.coerceIn(0, blocks.lastIndex)
    val currentRow = prefixRows[clampedIdx].toFloat() +
      (firstVisibleBlockScrollOffsetPx.coerceAtLeast(0).toFloat() / rowPx.coerceAtLeast(1))
    return (currentRow / maxScrollRows).coerceIn(0f, 1f)
  }

  data class ScrollTarget(
    val blockIndex: Int,
    val offsetPx: Int,
    val itemIndex: Int,
  )

  fun targetForFraction(
    fraction: Float,
    viewportHeightPx: Int,
    rowPx: Int,
  ): ScrollTarget? {
    if (blocks.isEmpty() || totalRows <= 0 || rowPx <= 0) return null
    val clamped = fraction.coerceIn(0f, 1f)
    val maxScrollRows = scrollableRows(viewportHeightPx, rowPx)
    val targetRowFloat = (clamped * maxScrollRows).coerceIn(0f, (totalRows - 1).coerceAtLeast(0).toFloat())
    val targetRow = targetRowFloat.toInt().coerceIn(0, totalRows - 1)
    val blockIdx = blockIndexForRow(targetRow)
    val rowInBlock = targetRow - prefixRows[blockIdx]
    val subRowPx = ((targetRowFloat - targetRow) * rowPx).roundToInt().coerceAtLeast(0)
    val cells = blocks[blockIdx].cells
    val itemIndex = if (clamped >= 0.999f) {
      blocks.last().cells.lastOrNull()?.itemIndex ?: 0
    } else {
      (cells.firstOrNull { rowInBlock < it.row + it.rowSpan } ?: cells.lastOrNull())?.itemIndex ?: 0
    }
    return ScrollTarget(
      blockIndex = blockIdx,
      offsetPx = rowInBlock * rowPx + subRowPx,
      itemIndex = itemIndex,
    )
  }

  private fun blockIndexForRow(row: Int): Int {
    var low = 0
    var high = blocks.lastIndex
    while (low <= high) {
      val mid = (low + high) ushr 1
      val start = prefixRows[mid]
      val end = prefixRows[mid + 1]
      when {
        row < start -> high = mid - 1
        row >= end -> low = mid + 1
        else -> return mid
      }
    }
    return blocks.lastIndex
  }
}

/**
 * Google Photos-style right-edge fast-scroll thumb with an attached floating date bubble and subtle
 * haptic ticks while scrubbing across large galleries. Hidden while idle so photos remain
 * unobstructed, and only intercepts vertical drags directly on the thumb handle.
 */
@Composable
fun CharmeraFastScroller(
  listState: LazyListState,
  blocks: List<BentoBlock>,
  rowPx: Int,
  dateLabelForItemIndex: (Int) -> String?,
  isActiveTab: Boolean,
  onDraggingChanged: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val density = LocalDensity.current
  val haptic = LocalHapticFeedback.current
  val currentDateLabelForIndex by rememberUpdatedState(dateLabelForItemIndex)
  val currentOnDraggingChanged by rememberUpdatedState(onDraggingChanged)

  val mapping = remember(blocks) { FastScrollMapping(blocks) }
  var isDragging by remember { mutableStateOf(false) }
  var dragFraction by remember { mutableFloatStateOf(0f) }
  var dragDateLabel by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(isActiveTab) {
    if (!isActiveTab && isDragging) {
      isDragging = false
      currentOnDraggingChanged(false)
    }
  }

  BoxWithConstraints(
    modifier = modifier
      .fillMaxSize()
      .padding(top = CharmeraSpacing.Md, bottom = CharmeraSizes.BottomBarClearance),
  ) {
    val trackHeightPx = constraints.maxHeight
    val contentViewportHeightPxState = remember(listState, trackHeightPx) {
      derivedStateOf {
        val info = listState.layoutInfo
        val visible = info.viewportEndOffset - info.viewportStartOffset -
          info.beforeContentPadding - info.afterContentPadding
        if (visible > 0) visible else trackHeightPx
      }
    }

    val isEligible by remember(mapping, rowPx, contentViewportHeightPxState) {
      derivedStateOf {
        val hasScrollableRoom = listState.canScrollForward || listState.canScrollBackward
        val minRows = if (rowPx > 0) {
          (contentViewportHeightPxState.value.toFloat() / rowPx) * MIN_SCROLLABLE_SCREENS
        } else {
          0f
        }
        hasScrollableRoom && mapping.totalRows > minRows
      }
    }

    val listFractionState = remember(mapping, rowPx, contentViewportHeightPxState) {
      derivedStateOf {
        mapping.fractionForPosition(
          firstVisibleBlockIndex = listState.firstVisibleItemIndex,
          firstVisibleBlockScrollOffsetPx = listState.firstVisibleItemScrollOffset,
          viewportHeightPx = contentViewportHeightPxState.value,
          rowPx = rowPx,
          canScrollForward = listState.canScrollForward,
          canScrollBackward = listState.canScrollBackward,
        )
      }
    }

    var isThumbVisible by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress, isDragging, isEligible, isActiveTab) {
      if (!isActiveTab || !isEligible) {
        isThumbVisible = false
      } else if (listState.isScrollInProgress || isDragging) {
        isThumbVisible = true
      } else if (isThumbVisible) {
        delay(THUMB_LINGER_MS)
        isThumbVisible = false
      }
    }

    val thumbHeight = CharmeraSizes.TouchTargetMin + CharmeraSpacing.Sm // 56dp
    val thumbHeightPx = with(density) { thumbHeight.roundToPx() }
    val maxThumbOffsetPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0)
    // Kept as a State object read only inside `.offset { ... }` and pointer handlers so
    // scrolling never triggers recomposition of the fast scroller.
    val thumbOffsetYPxState = remember(maxThumbOffsetPx, listFractionState) {
      derivedStateOf {
        val fraction = if (isDragging) dragFraction else listFractionState.value
        (fraction * maxThumbOffsetPx).roundToInt().coerceIn(0, maxThumbOffsetPx)
      }
    }

    val thumbFill by animateColorAsState(
      targetValue = if (isDragging) colors.accent else colors.surfaceFloating,
      animationSpec = CharmeraMotion.fade(),
      label = "fastScrollThumbFill",
    )
    val thumbInk by animateColorAsState(
      targetValue = if (isDragging) colors.accentContent else colors.inkPrimary,
      animationSpec = CharmeraMotion.fade(),
      label = "fastScrollThumbInk",
    )
    val thumbWidth by animateDpAsState(
      targetValue = if (isDragging) CharmeraSizes.TouchTargetMin else CharmeraSizes.DeviceBadge,
      animationSpec = CharmeraMotion.spatial(),
      label = "fastScrollThumbWidth",
    )

    val currentMapping by rememberUpdatedState(mapping)
    val currentRowPx by rememberUpdatedState(rowPx)
    val currentMaxThumbOffsetPx by rememberUpdatedState(maxThumbOffsetPx)
    val currentListState by rememberUpdatedState(listState)
    val currentThumbOffsetYPxState by rememberUpdatedState(thumbOffsetYPxState)
    val currentViewportHeightPxState by rememberUpdatedState(contentViewportHeightPxState)

    AnimatedVisibility(
      visible = isThumbVisible && isActiveTab && isEligible,
      enter = fadeIn(CharmeraMotion.fade()),
      exit = fadeOut(CharmeraMotion.fade()),
      modifier = Modifier
        .align(Alignment.TopEnd)
        .offset { IntOffset(x = 0, y = thumbOffsetYPxState.value) },
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
        modifier = Modifier.padding(end = CharmeraSpacing.Xs),
      ) {
        // Floating date bubble attached to the thumb while dragging
        AnimatedVisibility(
          visible = isDragging && !dragDateLabel.isNullOrBlank(),
          enter = fadeIn(CharmeraMotion.fade()) + scaleIn(CharmeraMotion.spatial(), initialScale = 0.88f),
          exit = fadeOut(CharmeraMotion.fade()) + scaleOut(CharmeraMotion.spatial(), targetScale = 0.88f),
        ) {
          Surface(
            shape = CharmeraShapes.Pill,
            color = colors.surfaceFloating,
            shadowElevation = CharmeraElevation.Floating,
            border = BorderStroke(CharmeraBorders.Hairline, colors.borderHairline),
          ) {
            Text(
              text = dragDateLabel.orEmpty(),
              style = CharmeraTheme.type.label,
              color = colors.inkPrimary,
              modifier = Modifier.padding(
                horizontal = CharmeraSpacing.Md,
                vertical = CharmeraSpacing.Sm,
              ),
            )
          }
        }

        // Minimum 48dp touch target on the right edge; converts touch coordinates to stationary
        // root coordinates via LayoutCoordinates so moving the thumb never creates drag feedback.
        var thumbCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Box(
          contentAlignment = Alignment.CenterEnd,
          modifier = Modifier
            .width(CharmeraSizes.TouchTargetMin)
            .height(thumbHeight)
            .onPlaced { thumbCoords = it }
            .semantics {
              contentDescription = "Fast scroll gallery"
              if (isDragging) {
                dragDateLabel?.let { stateDescription = it }
              }
            }
            .pointerInput(Unit) {
              awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val maxOffset = currentMaxThumbOffsetPx
                if (maxOffset <= 0) return@awaitEachGesture
                val startCoords = thumbCoords?.takeIf { it.isAttached } ?: return@awaitEachGesture
                down.consume()

                val startRootY = startCoords.localToRoot(down.position).y
                val startThumbY = currentThumbOffsetYPxState.value.toFloat()
                val initialFraction = (startThumbY / maxOffset.toFloat()).coerceIn(0f, 1f)
                dragFraction = initialFraction
                isDragging = true
                currentOnDraggingChanged(true)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                currentMapping.targetForFraction(
                  fraction = initialFraction,
                  viewportHeightPx = currentViewportHeightPxState.value,
                  rowPx = currentRowPx,
                )?.let { target ->
                  dragDateLabel = currentDateLabelForIndex(target.itemIndex)
                }

                try {
                  val pointerId = down.id
                  var lastBlockIndex = -1
                  var lastOffsetPx = -1
                  while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                    if (!change.pressed) {
                      change.consume()
                      break
                    }
                    if (change.positionChanged()) {
                      change.consume()
                      val liveMaxOffset = currentMaxThumbOffsetPx
                      if (liveMaxOffset <= 0) continue
                      val currentCoords = thumbCoords?.takeIf { it.isAttached } ?: continue
                      val currentRootY = currentCoords.localToRoot(change.position).y
                      val nextThumbY = (startThumbY + (currentRootY - startRootY))
                        .coerceIn(0f, liveMaxOffset.toFloat())
                      val nextFraction = (nextThumbY / liveMaxOffset.toFloat()).coerceIn(0f, 1f)
                      dragFraction = nextFraction
                      val target = currentMapping.targetForFraction(
                        fraction = nextFraction,
                        viewportHeightPx = currentViewportHeightPxState.value,
                        rowPx = currentRowPx,
                      )
                      if (target != null) {
                        val nextDate = currentDateLabelForIndex(target.itemIndex)
                        if (nextDate != null && nextDate != dragDateLabel) {
                          dragDateLabel = nextDate
                          haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        if (target.blockIndex != lastBlockIndex || target.offsetPx != lastOffsetPx) {
                          lastBlockIndex = target.blockIndex
                          lastOffsetPx = target.offsetPx
                          currentListState.requestScrollToItem(target.blockIndex, target.offsetPx)
                        }
                      }
                    }
                  }
                } finally {
                  isDragging = false
                  currentOnDraggingChanged(false)
                }
              }
            },
        ) {
          Surface(
            shape = CharmeraShapes.Pill,
            color = thumbFill,
            shadowElevation = CharmeraElevation.Floating,
            border = BorderStroke(CharmeraBorders.Hairline, colors.borderHairline),
            modifier = Modifier
              .width(thumbWidth)
              .height(CharmeraSizes.TouchTargetMin),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Outlined.UnfoldMore,
                contentDescription = null,
                tint = thumbInk,
                modifier = Modifier.size(CharmeraSizes.IconMd),
              )
            }
          }
        }
      }
    }
  }
}
