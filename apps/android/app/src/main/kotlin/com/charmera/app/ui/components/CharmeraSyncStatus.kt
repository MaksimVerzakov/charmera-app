package com.charmera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

enum class SyncStatusKind { Complete, Incomplete, NotConnected }

/**
 * Sync status above the gallery: how the last sync ended, or that there is no camera to sync from. [onSyncNow]
 * adds a button for a sync that can be tried again.
 */
@Composable
fun CharmeraSyncStatus(
  kind: SyncStatusKind,
  message: String,
  modifier: Modifier = Modifier,
  onDismiss: (() -> Unit)? = null,
  onSyncNow: (() -> Unit)? = null,
) {
  val colors = CharmeraTheme.colors
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = CharmeraSpacing.Lg)
      .padding(top = CharmeraSpacing.Sm, bottom = CharmeraSpacing.Lg),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
  ) {
    Row(
      modifier = Modifier.defaultMinSize(minHeight = CharmeraSizes.TouchTargetMin),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = when (kind) {
          SyncStatusKind.Complete -> "Sync complete"
          SyncStatusKind.Incomplete -> "Sync incomplete"
          SyncStatusKind.NotConnected -> "Charmera not connected"
        },
        style = CharmeraTheme.type.headline,
        color = colors.inkPrimary,
        modifier = Modifier
          .weight(1f)
          .semantics { liveRegion = LiveRegionMode.Polite },
      )
      if (onDismiss != null) {
        IconButton(onClick = onDismiss) {
          Icon(
            imageVector = Icons.Outlined.KeyboardArrowUp,
            contentDescription = "Hide sync status",
            tint = colors.inkPrimary,
          )
        }
      }
    }
    CharmeraCard {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md)
          .defaultMinSize(minHeight = CharmeraSizes.TouchTargetMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
      ) {
        Icon(
          imageVector = when (kind) {
            SyncStatusKind.Complete -> Icons.Outlined.CheckCircle
            SyncStatusKind.Incomplete -> Icons.Outlined.ErrorOutline
            SyncStatusKind.NotConnected -> Icons.Outlined.Usb
          },
          contentDescription = null,
          tint = when (kind) {
            SyncStatusKind.Complete -> colors.statusSuccess
            SyncStatusKind.Incomplete -> colors.statusError
            SyncStatusKind.NotConnected -> colors.inkPrimary
          },
          modifier = Modifier.size(CharmeraSizes.IconLg),
        )
        Text(
          text = message,
          style = CharmeraTheme.type.body,
          color = colors.inkPrimary,
          modifier = Modifier.weight(1f),
        )
        if (onSyncNow != null) {
          CharmeraPillButton(text = "Sync now", onClick = onSyncNow)
        }
      }
    }
  }
}
