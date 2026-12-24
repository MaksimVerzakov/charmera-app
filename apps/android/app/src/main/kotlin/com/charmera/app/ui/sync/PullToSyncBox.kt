package com.charmera.app.ui.sync

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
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
import androidx.compose.material3.pulltorefresh.PullToRefreshState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import com.charmera.app.ui.components.CharmeraSyncStatus
import com.charmera.app.ui.components.SyncStatusKind
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.app.ui.gallery.isBusy
import com.charmera.app.ui.theme.CharmeraMotion
import com.charmera.app.ui.theme.CharmeraTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** A requested sync takes a moment to start. The indicator gives up waiting after this. */
private const val START_TIMEOUT_MS = 1_500L

/** Connecting hands over to syncing with a short gap, which shouldn't make the indicator blink. */
private const val HANDOVER_MS = 400L

/** Material 3 draws the pulling indicator larger than the running one. This keeps its size when one becomes the other. */
private const val PULL_INDICATOR_SCALE = 0.88f

/** What the status area above the gallery shows. */
private sealed interface StatusContent {
  data object Loader : StatusContent

  data class Message(
    val kind: SyncStatusKind,
    val text: String,
    val canRetry: Boolean = false,
  ) : StatusContent
}

/**
 * Opens the status area with one position, whether the finger or an animation moves it. The default state sends the
 * pull distance back to zero on release, which made the photos jump up before the area opened for the sync.
 */
@OptIn(ExperimentalMaterial3Api::class)
private class StatusAreaState : PullToRefreshState {
  private val openness = Animatable(0f)
  private var isHeldOpen by mutableStateOf(false)

  /** From 0, closed, to 1, fully open. */
  val openFraction: Float
    get() = openness.value

  /** How far the finger has pulled. Zero as soon as it lets go. */
  override var distanceFraction by mutableFloatStateOf(0f)
    private set

  override val isAnimating: Boolean
    get() = openness.isRunning

  override suspend fun snapTo(targetValue: Float) {
    distanceFraction = targetValue
    openness.snapTo(if (isHeldOpen) 1f else targetValue.coerceIn(0f, 1f))
  }

  override suspend fun animateToThreshold() = settle()

  override suspend fun animateToHidden() = settle()

  /** Keeps the area open for a running sync or a message, or lets it close. */
  suspend fun holdOpen(isHeld: Boolean) {
    isHeldOpen = isHeld
    settle()
  }

  private suspend fun settle() {
    distanceFraction = 0f
    openness.animateTo(if (isHeldOpen) 1f else 0f, CharmeraMotion.spatial())
  }
}

/**
 * Main screen sync: pull down to start, a Material 3 loading indicator while it runs without any status text,
 * and then the result in the same place. Pulling down without a camera shows that here too. The area keeps its
 * size when the content changes, and only one thing shows at a time. Swiping up hides it. A hidden sync keeps
 * running, and pulling down shows it again. An empty gallery shows all of this in its own sync card instead.
 *
 * [content] gets the action for connecting a camera, which reports a missing one in the same place.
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
  content: @Composable (onConnectCamera: () -> Unit) -> Unit,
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

  // Set by asking to sync without a camera, until one is plugged in
  var isMissingCamera by remember { mutableStateOf(false) }
  LaunchedEffect(galleryState.isDeviceConnected) {
    if (galleryState.isDeviceConnected) isMissingCamera = false
  }
  var isCameraProblemHidden by remember(galleryState.cameraProblem) { mutableStateOf(false) }
  val cameraProblem = galleryState.cameraProblem.takeUnless { isCameraProblemHidden }
  val connectCamera = {
    isMissingCamera = !galleryState.isDeviceConnected
    onConnectCamera()
  }

  val requestSync = {
    isProgressHidden = false
    if (isActive) {
      // Already syncing, so pulling only brings the indicator back
    } else if (galleryState.isCameraMounted) {
      isRequested = true
      onSyncNow()
    } else {
      connectCamera()
    }
  }

  val isRefreshing = isBusy && !isProgressHidden && !galleryState.isGalleryEmpty
  val pullState = remember { StatusAreaState() }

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
    val hasResult = syncState.showResult && (syncState.summary != null || syncState.problem != null)
    val hasOldSuccess = hasResult && syncState.problem == null && galleryState.cameraProblem != null
    LaunchedEffect(hasOldSuccess) {
      // It would come back after the unreadable camera is unplugged, as if that one had synced
      if (hasOldSuccess) onDismissSyncResult()
    }
    val message = when {
      isBusy || galleryState.allMedia.isEmpty() -> null
      isMissingCamera -> StatusContent.Message(SyncStatusKind.NotConnected, "Plug in over USB-C to sync.")
      cameraProblem != null -> StatusContent.Message(SyncStatusKind.Incomplete, cameraProblem, canRetry = true)
      !hasResult -> null
      syncState.problem == null -> StatusContent.Message(SyncStatusKind.Complete, syncState.summary.orEmpty())
      galleryState.isCameraMounted ->
        StatusContent.Message(SyncStatusKind.Incomplete, syncState.problem, canRetry = true)
      else ->
        StatusContent.Message(SyncStatusKind.Incomplete, "${syncState.problem} Reconnect Charmera to try again.")
    }

    val isPulling by remember { derivedStateOf { pullState.distanceFraction > 0f } }

    val target = when {
      isRefreshing || isPulling -> StatusContent.Loader
      else -> message
    }
    val isHeldOpen = isRefreshing || message != null

    LaunchedEffect(isHeldOpen) { pullState.holdOpen(isHeldOpen) }
    val isClosed by remember { derivedStateOf { pullState.openFraction == 0f } }

    // One thing leaves before the next appears. The last one stays while the area closes.
    var shown by remember { mutableStateOf<StatusContent?>(null) }
    val contentAlpha = remember { Animatable(1f) }
    LaunchedEffect(target, isClosed) {
      if (target == null) {
        if (isClosed) shown = null
      } else {
        if (shown != null && shown != target) contentAlpha.animateTo(0f, CharmeraMotion.fade())
        shown = target
        contentAlpha.animateTo(1f, CharmeraMotion.fade())
      }
    }

    val hideStatus by rememberUpdatedState {
      if (isBusy) isProgressHidden = true
      isMissingCamera = false
      isCameraProblemHidden = true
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
            val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            val height = (placeable.height * pullState.openFraction).roundToInt()
            layout(placeable.width, height) { placeable.place(0, height - placeable.height) }
          }
          .animateContentSize(CharmeraMotion.spatial()),
      ) {
        // An invisible message, so the indicator always has the room that a result needs
        CharmeraSyncStatus(
          kind = SyncStatusKind.Complete,
          message = "",
          modifier = Modifier
            .alpha(0f)
            .clearAndSetSemantics {},
        )
        when (val status = shown) {
          null -> Unit
          StatusContent.Loader -> Box(
            modifier = Modifier
              .matchParentSize()
              .graphicsLayer { alpha = contentAlpha.value },
            contentAlignment = Alignment.Center,
          ) {
            if (isRefreshing) {
              LoadingIndicator(color = colors.accent)
            } else {
              LoadingIndicator(
                progress = { pullState.openFraction },
                modifier = Modifier.scale(PULL_INDICATOR_SCALE),
                color = colors.accent,
              )
            }
          }
          is StatusContent.Message -> CharmeraSyncStatus(
            kind = status.kind,
            message = status.text,
            onDismiss = { hideStatus() },
            onSyncNow = requestSync.takeIf { status.canRetry && canPull },
            modifier = Modifier.graphicsLayer { alpha = contentAlpha.value },
          )
        }
      }
      Box(modifier = Modifier.weight(1f)) {
        content(connectCamera)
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
