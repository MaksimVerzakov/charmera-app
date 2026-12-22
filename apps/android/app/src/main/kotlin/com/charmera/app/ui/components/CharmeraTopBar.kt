package com.charmera.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

@Composable
fun CharmeraTopBar(
  title: String,
  modifier: Modifier = Modifier,
  badgeText: String? = "1987",
  actions: @Composable RowScope.() -> Unit = {},
) {
  val colors = CharmeraTheme.colors

  Row(
    modifier = modifier
      .fillMaxWidth()
      .background(colors.headerBg)
      .statusBarsPadding()
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Md),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      Text(
        text = title,
        style = CharmeraTheme.type.headline,
        color = colors.headerContent,
      )
      if (!badgeText.isNullOrBlank()) {
        Box(
          modifier = Modifier
            .clip(CharmeraShapes.Pill)
            .border(
              width = CharmeraBorders.Hairline,
              color = colors.headerContent,
              shape = CharmeraShapes.Pill,
            )
            .padding(horizontal = CharmeraSpacing.Sm, vertical = CharmeraSpacing.Xs),
        ) {
          Text(
            text = badgeText,
            style = CharmeraTheme.type.monoMeta,
            color = colors.headerContent,
          )
        }
      }
    }
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
      content = actions,
    )
  }
}
