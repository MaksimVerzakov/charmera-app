package com.charmera.app.ui.sync

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import com.charmera.app.ui.components.CharmeraSyncResult
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.app.ui.gallery.isBusy
import com.charmera.app.ui.theme.CharmeraMotion
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** A requested sync takes a moment to start. The indicator gives up waiting after this. */
private const val START_TIMEOUT_MS = 1_500L

/** Connecting hands over to syncing with a short gap, which shouldn't make the indicator blink. */
private const val HANDOVER_MS = 400L

/** Room that opens above the gallery for the indicator, so it never lies on top of photos. */
private val IndicatorHeight = CharmeraSizes.TouchTargetMin + CharmeraSpacing.Xl

/**
 * Main screen sync: pull down to start, a Material 3 loading indicator while it runs without any status text,
 * and then the result in the same place. Only one of the two shows at a time, and swiping up hides either. A
 * hidden sync keeps running, and pulling down shows it again. An empty gallery shows all of this in its own sync card instead.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PullToSyncBox(
  galleryState: PhoneGalleryUiState,
  syncState: SyncUiState,
  onSyncNow: () -> Unit,
  onConnectCamera: () -> Unit,
  onDismissSyncResult: () -> Unit,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val colors = CharmeraTheme.colors
  val isActive = syncState.isRunning || galleryState.isMountingCamera
  var wasActive by remember { mutableStateOf(isActive) }
  var isRequested by remember { mutableStateOf(false) }

  LaunchedEffect(isActive) {
    if (!isActive) delay(HANDOVER_MS)
    wasActive = isActive
  }
  LaunchedEffect(isRequested, isActive) {
    if (isRequested && !isActive) delay(START_TIMEOUT_MS)
    isRequested = false
  }

  val canPull = !galleryState.isSelectionMode && !galleryState.cleanupState.isBusy
  // Swiped away for the rest of this sync
  var isProgressHidden by remember { mutableStateOf(false) }
  val isBusy = isActive || wasActive || isRequested
  LaunchedEffect(isBusy) {
    if (!isBusy) isProgressHidden = false
  }

  val requestSync = {
    isProgressHidden = false
    if (isActive) {
      // Already syncing, so pulling only brings the indicator back
    } else if (galleryState.isCameraMounted) {
      isRequested = true
      onSyncNow()
    } else {
      onConnectCamera()
    }
  }

  val isRefreshing = isBusy && !isProgressHidden && !galleryState.isGalleryEmpty
  val pullState = rememberPullToRefreshState()

  PullToRefreshBox(
    isRefreshing = isRefreshing,
    onRefresh = requestSync,
    modifier = modifier
      .fillMaxSize()
      .semantics {
        if (canPull && !isActive) {
          customActions = listOf(
            CustomAccessibilityAction("Sync now") {
              requestSync()
              true
            },
          )
        }
      },
    state = pullState,
    enabled = canPull,
    // Drawn above the gallery instead of on top of it
    indicator = {},
  ) {
    val hasResult = syncState.showResult &&
      (syncState.summary != null || syncState.problem != null) &&
      galleryState.allMedia.isNotEmpty()
    // The last result stays readable while it animates away
    var shownState by remember { mutableStateOf(syncState) }
    if (hasResult) shownState = syncState

    val isPulled by remember { derivedStateOf { pullState.distanceFraction > 0f } }
    val resultVisibility = remember { MutableTransitionState(false) }
    resultVisibility.targetState = hasResult && !isBusy && !isPulled
    val isResultGone = resultVisibility.isIdle && !resultVisibility.currentState

    val hideStatus by rememberUpdatedState {
      if (isBusy) isProgressHidden = true
      if (hasResult) onDismissSyncResult()
    }

    Column(
      modifier = Modifier
        .fillMaxSize()
        .onSwipeUp { hideStatus() },
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clipToBounds()
          .layout { measurable, constraints ->
            val fullHeight = IndicatorHeight.roundToPx()
            val placeable = measurable.measure(constraints.copy(minHeight = fullHeight, maxHeight = fullHeight))
            val height = if (isResultGone) (fullHeight * pullState.distanceFraction.coerceIn(0f, 1f)).roundToInt() else 0
            layout(placeable.width, height) { placeable.place(0, height - fullHeight) }
          },
        contentAlignment = Alignment.Center,
      ) {
        if (isResultGone) {
          if (isRefreshing) {
            LoadingIndicator(color = colors.accent)
          } else if (isPulled) {
            LoadingIndicator(progress = { pullState.distanceFraction.coerceIn(0f, 1f) }, color = colors.accent)
          }
        }
      }
      AnimatedVisibility(
        visibleState = resultVisibility,
        enter = expandVertically(CharmeraMotion.spatial(IntSize.VisibilityThreshold)) + fadeIn(CharmeraMotion.fade()),
        exit = shrinkVertically(CharmeraMotion.spatial(IntSize.VisibilityThreshold)) + fadeOut(CharmeraMotion.fade()),
      ) {
        val problem = shownState.problem
        val canRetry = galleryState.isCameraMounted
        CharmeraSyncResult(
          isComplete = problem == null,
          message = when {
            problem == null -> shownState.summary.orEmpty()
            canRetry -> problem
            else -> "$problem Reconnect Charmera to try again."
          },
          onDismiss = onDismissSyncResult,
          onSyncNow = requestSync.takeIf { problem != null && canRetry && canPull },
        )
      }
      Box(modifier = Modifier.weight(1f)) {
        content()
      }
    }
  }
}

/**
 * Reports a swipe up without taking it from the gallery. Watching touches instead of scrolling means it also works
 * when all photos fit on the screen, or while the top bar takes the scroll.
 */
private fun Modifier.onSwipeUp(onSwipeUp: () -> Unit): Modifier = pointerInput(Unit) {
  awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    var isPressed = true
    while (isPressed) {
      val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
      val moved = change.position - down.position
      if (abs(moved.x) > viewConfiguration.touchSlop && abs(moved.x) > abs(moved.y)) break
      if (-moved.y > viewConfiguration.touchSlop) {
        onSwipeUp()
        break
      }
      isPressed = change.pressed
    }
  }
}
