package com.charmera.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

enum class GalleryTab(
  val label: String,
  val icon: ImageVector,
) {
  Photos("Photos", Icons.Outlined.PhotoLibrary),
  Videos("Videos", Icons.Outlined.Videocam),
}

/**
 * Floating two-element pill bottom navigation bar (Photos & Videos), inspired by Google Photos
 * and styled with Kodak Charmera light canvas tokens.
 */
@Composable
fun CharmeraBottomBar(
  selectedTab: GalleryTab,
  onSelectTab: (GalleryTab) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors

  Box(
    modifier = modifier
      .fillMaxWidth()
      .navigationBarsPadding()
      .padding(horizontal = CharmeraSpacing.Xl, vertical = CharmeraSpacing.Md),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = CharmeraShapes.Pill,
      color = colors.surfaceCanvas,
      shadowElevation = CharmeraSpacing.Sm,
      border = BorderStroke(CharmeraBorders.Hairline, colors.borderHairline),
    ) {
      Row(
        modifier = Modifier.padding(CharmeraSpacing.Xs),
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        GalleryTab.entries.forEach { tab ->
          val isSelected = selectedTab == tab
          val containerColor = if (isSelected) colors.headerBg else colors.surfaceCanvas
          val contentColor = if (isSelected) colors.headerContent else colors.inkSecondary

          Row(
            modifier = Modifier
              .defaultMinSize(minHeight = CharmeraSpacing.Xl * 2)
              .clip(CharmeraShapes.Pill)
              .background(containerColor)
              .clickable(
                role = Role.Tab,
                onClick = { onSelectTab(tab) },
              )
              .semantics { selected = isSelected }
              .padding(horizontal = CharmeraSpacing.Xl, vertical = CharmeraSpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
          ) {
            Icon(
              imageVector = tab.icon,
              contentDescription = null,
              tint = contentColor,
              modifier = Modifier.size(CharmeraSpacing.Lg + CharmeraSpacing.Xs),
            )
            Text(
              text = tab.label,
              style = CharmeraTheme.type.label,
              color = contentColor,
            )
          }
        }
      }
    }
  }
}
