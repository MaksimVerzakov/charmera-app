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

/** How the last sync ended, above the gallery. [onSyncNow] adds a button for a sync that can be tried again. */
@Composable
fun CharmeraSyncResult(
  isComplete: Boolean,
  message: String,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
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
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        text = if (isComplete) "Sync complete" else "Sync incomplete",
        style = CharmeraTheme.type.headline,
        color = colors.inkPrimary,
        modifier = Modifier
          .weight(1f)
          .semantics { liveRegion = LiveRegionMode.Polite },
      )
      IconButton(onClick = onDismiss) {
        Icon(
          imageVector = Icons.Outlined.KeyboardArrowUp,
          contentDescription = "Hide sync result",
          tint = colors.inkPrimary,
        )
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
          imageVector = if (isComplete) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
          contentDescription = null,
          tint = if (isComplete) colors.statusSuccess else colors.statusError,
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
