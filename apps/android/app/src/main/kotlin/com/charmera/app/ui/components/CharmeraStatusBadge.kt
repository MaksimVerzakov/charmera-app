package com.charmera.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

enum class StatusBadgeTone {
  Success,
  Warning,
  Error,
  Video,
  Neutral,
}

@Composable
fun CharmeraStatusBadge(
  label: String,
  tone: StatusBadgeTone,
  modifier: Modifier = Modifier,
  showDot: Boolean = false,
) {
  val colors = CharmeraTheme.colors
  val (bg, fg) = when (tone) {
    StatusBadgeTone.Success -> colors.statusSuccessBg to colors.statusSuccess
    StatusBadgeTone.Warning -> colors.statusWarningBg to colors.inkPrimary
    StatusBadgeTone.Error -> colors.statusErrorBg to colors.statusError
    StatusBadgeTone.Video -> colors.surfaceTicker to colors.inkInverse
    StatusBadgeTone.Neutral -> colors.surfaceSpec to colors.inkPrimary
  }
  val dotColor = if (tone == StatusBadgeTone.Video) colors.brandRed else fg

  Row(
    modifier = modifier
      .clip(CharmeraShapes.Pill)
      .background(bg)
      .padding(horizontal = CharmeraSpacing.Md, vertical = CharmeraSpacing.Xs),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
  ) {
    if (showDot) {
      Box(
        modifier = Modifier
          .size(CharmeraSpacing.Sm)
          .clip(CharmeraShapes.Full)
          .background(dotColor),
      )
    }
    Text(
      text = label.uppercase(),
      style = CharmeraTheme.type.monoMeta,
      color = fg,
    )
  }
}
