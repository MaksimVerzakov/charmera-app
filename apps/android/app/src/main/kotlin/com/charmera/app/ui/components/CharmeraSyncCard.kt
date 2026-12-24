package com.charmera.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/**
 * One-row sync state: a wavy ring with the items left while syncing, a check once everything is saved,
 * and otherwise a button on the right that connects or syncs.
 */
@Composable
fun CharmeraSyncCard(
  syncState: SyncUiState,
  isConnecting: Boolean,
  isDeviceConnected: Boolean,
  isUsbAttached: Boolean,
  canSync: Boolean,
  onConnectCamera: () -> Unit,
  onCancelSync: () -> Unit,
  onSyncNow: () -> Unit,
  modifier: Modifier = Modifier,
  cameraProblem: String? = null,
) {
  val colors = CharmeraTheme.colors
  val isActive = syncState.isRunning || isConnecting
  val isDisconnected = !isActive && !isDeviceConnected
  val isComplete = !isActive && !isDisconnected && syncState.summary != null

  CharmeraCard(modifier = modifier) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md)
        // The same height with and without a button, so the card doesn't jump between states
        .defaultMinSize(minHeight = CharmeraSizes.TouchTargetMin),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      Box(
        modifier = Modifier.size(CharmeraSizes.DeviceBadge),
        contentAlignment = Alignment.Center,
      ) {
        if (isActive) {
          SyncProgressRing(fraction = syncState.progressFraction.takeIf { syncState.isRunning })
        }
        Icon(
          imageVector = when {
            isDisconnected -> Icons.Outlined.Usb
            isComplete -> Icons.Filled.CheckCircle
            else -> Icons.Outlined.Sync
          },
          contentDescription = null,
          tint = if (isComplete) colors.statusSuccess else colors.inkPrimary,
          modifier = Modifier.size(
            when {
              isActive -> CharmeraSpacing.Lg
              isComplete -> CharmeraSpacing.Xxl
              else -> CharmeraSizes.IconLg
            },
          ),
        )
      }

      Column(
        modifier = Modifier
          .weight(1f)
          .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
      ) {
        Text(
          text = if (isDisconnected) "Connect Charmera" else "Sync Charmera",
          style = CharmeraTheme.type.title,
          color = colors.inkPrimary,
        )
        val subtitle = when {
          syncState.isRunning -> syncState.progressText
          isConnecting -> "Connecting"
          isDisconnected && cameraProblem != null -> cameraProblem
          isDisconnected && syncState.problem != null -> "${syncState.problem} Reconnect to try again."
          isDisconnected && isUsbAttached -> "Allow USB access to sync."
          isDisconnected -> "Plug in over USB-C to sync."
          isComplete -> "Sync complete"
          else -> syncState.problem
        }
        if (subtitle != null) {
          Text(
            text = subtitle,
            style = CharmeraTheme.type.body,
            color = if (!isActive && (syncState.problem ?: cameraProblem) != null) colors.statusError else colors.inkSecondary,
          )
        }
      }

      when {
        syncState.isRunning -> IconButton(onClick = onCancelSync) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = "Cancel sync",
            tint = colors.inkSecondary,
          )
        }
        isConnecting || isComplete -> Unit
        isDeviceConnected -> CharmeraPillButton(text = "Sync now", onClick = onSyncNow, enabled = canSync)
        isUsbAttached -> CharmeraPillButton(text = "Connect", onClick = onConnectCamera)
      }
    }
  }
}

/** Without a [fraction] the wave keeps turning, because the number of items isn't known yet. */
@Composable
private fun SyncProgressRing(fraction: Float?) {
  val colors = CharmeraTheme.colors
  if (fraction == null) {
    CircularWavyProgressIndicator(
      modifier = Modifier.fillMaxSize(),
      color = colors.accent,
      trackColor = colors.borderHairline,
    )
  } else {
    val animatedFraction by animateFloatAsState(
      targetValue = fraction.coerceIn(0f, 1f),
      animationSpec = WavyProgressIndicatorDefaults.ProgressAnimationSpec,
      label = "syncProgress",
    )
    CircularWavyProgressIndicator(
      progress = { animatedFraction },
      modifier = Modifier.fillMaxSize(),
      color = colors.accent,
      trackColor = colors.borderHairline,
    )
  }
}
