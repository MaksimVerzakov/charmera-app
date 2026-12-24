package com.charmera.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import com.charmera.app.ui.theme.CharmeraElevation
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/** Google Photos-style bottom sheet with what can be done to the selected photos or videos. */
@Composable
fun CharmeraSelectionBar(
  onShare: () -> Unit,
  onDelete: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = CharmeraShapes.PanelTop,
    color = CharmeraTheme.colors.surfaceFloating,
    contentColor = CharmeraTheme.colors.inkPrimary,
    shadowElevation = CharmeraElevation.Floating,
  ) {
    Row(
      modifier = Modifier
        .navigationBarsPadding()
        .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm),
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      SelectionAction(Icons.Outlined.Share, "Share", onShare)
      SelectionAction(Icons.Outlined.DeleteOutline, "Delete", onDelete)
    }
  }
}

@Composable
private fun RowScope.SelectionAction(icon: ImageVector, label: String, onClick: () -> Unit) {
  Column(
    modifier = Modifier
      .weight(1f)
      .clip(CharmeraShapes.Card)
      .clickable(role = Role.Button, onClick = onClick)
      .padding(vertical = CharmeraSpacing.Md),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
  ) {
    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(CharmeraSizes.IconLg))
    Text(text = label, style = CharmeraTheme.type.label)
  }
}
