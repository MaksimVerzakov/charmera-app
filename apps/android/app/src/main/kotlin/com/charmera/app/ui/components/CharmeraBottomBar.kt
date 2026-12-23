package com.charmera.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraElevation
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

enum class GalleryTab(
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
) {
  Photos("Photos", Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary),
  Videos("Videos", Icons.Filled.Videocam, Icons.Outlined.Videocam),
}

/**
 * Floating two-element pill bottom navigation bar (Photos & Videos), inspired by Google Photos
 * and styled with Kodak Charmera light canvas tokens. Uses filled/outlined M3 icon states and
 * adds a hairline outline on very light Blind-Box editions so the active pill always stays clear.
 */
@Composable
fun CharmeraBottomBar(
  selectedTab: GalleryTab,
  onSelectTab: (GalleryTab) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val needsActiveBorder = colors.edition == BlindBoxEdition.CLASSIC_GRAY ||
    colors.edition == BlindBoxEdition.CREAM_GEOMETRIC ||
    colors.edition == BlindBoxEdition.SECRET_CLEAR

  Box(
    modifier = modifier
      .fillMaxWidth()
      .background(
        Brush.verticalGradient(
          colors = listOf(
            colors.surfaceCanvas.copy(alpha = 0f),
            colors.surfaceCanvas.copy(alpha = 0.88f),
          ),
        ),
      )
      .navigationBarsPadding()
      .padding(horizontal = CharmeraSpacing.Xl, vertical = CharmeraSpacing.Md),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = CharmeraShapes.Pill,
      color = colors.surfaceCanvas,
      shadowElevation = CharmeraElevation.Floating,
      border = BorderStroke(CharmeraBorders.Hairline, colors.borderHairline),
    ) {
      Row(
        modifier = Modifier.padding(CharmeraSpacing.Xs),
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        GalleryTab.entries.forEach { tab ->
          val isSelected = selectedTab == tab
          val containerColor by animateColorAsState(
            targetValue = if (isSelected) colors.headerBg else colors.surfaceCanvas,
            label = "bottomTabContainer",
          )
          val contentColor by animateColorAsState(
            targetValue = if (isSelected) colors.headerContent else colors.inkSecondary,
            label = "bottomTabContent",
          )

          val baseModifier = Modifier
            .defaultMinSize(minHeight = CharmeraSizes.TouchTargetMin)
            .clip(CharmeraShapes.Pill)
            .background(containerColor)
          val framedModifier = if (isSelected && needsActiveBorder) {
            baseModifier.border(CharmeraBorders.Hairline, colors.inkPrimary, CharmeraShapes.Pill)
          } else {
            baseModifier
          }

          Row(
            modifier = framedModifier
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
              imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
              contentDescription = null,
              tint = contentColor,
              modifier = Modifier.size(CharmeraSizes.IconMd),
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
