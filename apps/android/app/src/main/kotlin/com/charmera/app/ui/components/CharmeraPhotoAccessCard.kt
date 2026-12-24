package com.charmera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/** Offers photo access again after it was refused or limited to selected photos. */
@Composable
fun CharmeraPhotoAccessCard(
  onAllow: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  CharmeraCard(modifier = modifier) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      Box(
        modifier = Modifier.size(CharmeraSizes.DeviceBadge),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Outlined.PhotoLibrary,
          contentDescription = null,
          tint = colors.inkPrimary,
          modifier = Modifier.size(CharmeraSizes.IconLg),
        )
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "Photo access",
          style = CharmeraTheme.type.title,
          color = colors.inkPrimary,
        )
        Text(
          text = "Avoids duplicates after a reinstall.",
          style = CharmeraTheme.type.body,
          color = colors.inkSecondary,
        )
      }
      CharmeraPillButton(text = "Allow", onClick = onAllow)
    }
  }
}
