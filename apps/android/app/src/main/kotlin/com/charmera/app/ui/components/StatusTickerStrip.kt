package com.charmera.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

enum class TickerTone {
  Connected,
  Syncing,
  Disconnected,
  Warning,
}

@Composable
fun StatusTickerStrip(
  message: String,
  tone: TickerTone,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val dotColor = when (tone) {
    TickerTone.Connected -> colors.statusSuccess
    TickerTone.Syncing -> colors.brandYellow
    TickerTone.Disconnected -> colors.brandRed
    TickerTone.Warning -> colors.statusWarning
  }

  Row(
    modifier = modifier
      .fillMaxWidth()
      .background(colors.surfaceTicker)
      .statusBarsPadding()
      .padding(horizontal = CharmeraSpacing.Lg, vertical = CharmeraSpacing.Sm)
      .semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
  ) {
    Box(
      modifier = Modifier
        .size(CharmeraSpacing.Sm)
        .clip(CharmeraShapes.Full)
        .background(dotColor),
    )
    Text(
      text = message.uppercase(),
      style = CharmeraTheme.type.monoMeta,
      color = colors.inkInverse,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
