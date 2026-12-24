package com.charmera.app.ui.sync

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import com.charmera.app.ui.components.CharmeraSyncResult
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.app.ui.gallery.isBusy
import com.charmera.app.ui.theme.CharmeraMotion
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import kotlinx.coroutines.delay

/** A requested sync takes a moment to start. The indicator gives up waiting after this. */
private const val START_TIMEOUT_MS = 1_500L

/** Connecting hands over to syncing with a short gap, which shouldn't make the indicator blink. */
private const val HANDOVER_MS = 400L

/**
 * Main screen sync: pull down to start, a Material 3 loading indicator while it runs without any status text,
 * and the result above the gallery at the end. An empty gallery shows all of this in its own sync card instead.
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
  val requestSync = {
    if (galleryState.isCameraMounted) {
      isRequested = true
      onSyncNow()
    } else {
      onConnectCamera()
    }
  }

  val isRefreshing = !galleryState.isGalleryEmpty && (isActive || wasActive || isRequested)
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
    indicator = {
      PullToRefreshDefaults.LoadingIndicator(
        state = pullState,
        isRefreshing = isRefreshing,
        modifier = Modifier.align(Alignment.TopCenter),
        containerColor = colors.accent,
        color = colors.accentContent,
        // Rests below the floating date
        maxDistance = PullToRefreshDefaults.IndicatorMaxDistance + CharmeraSpacing.Xl,
      )
    },
  ) {
    val hasResult = syncState.showResult &&
      (syncState.summary != null || syncState.problem != null) &&
      galleryState.allMedia.isNotEmpty()
    // The last result stays readable while it animates away
    var shownState by remember { mutableStateOf(syncState) }
    if (hasResult) shownState = syncState

    // A complete sync needs no answer, so scrolling the photos clears it. A problem waits for the user.
    val clearsOnScroll by rememberUpdatedState(hasResult && syncState.problem == null)
    val dismiss by rememberUpdatedState(onDismissSyncResult)
    val scrollConnection = remember {
      object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
          if (clearsOnScroll && source == NestedScrollSource.UserInput && consumed.y < 0f) dismiss()
          return Offset.Zero
        }
      }
    }

    Column(
      modifier = Modifier
        .fillMaxSize()
        .nestedScroll(scrollConnection),
    ) {
      AnimatedVisibility(
        visible = hasResult,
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
