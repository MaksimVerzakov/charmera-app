package com.charmera.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

@Composable
fun CharmeraEmptyState(
  headline: String,
  body: String,
  modifier: Modifier = Modifier,
  badgeText: String? = null,
  primaryActionLabel: String? = null,
  onPrimaryAction: (() -> Unit)? = null,
  secondaryActionLabel: String? = null,
  onSecondaryAction: (() -> Unit)? = null,
) {
  val colors = CharmeraTheme.colors

  Column(
    modifier = modifier
      .fillMaxWidth()
      .clip(CharmeraShapes.Panel)
      .background(colors.surfaceSpec)
      .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
      .padding(CharmeraSpacing.Xl),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
  ) {
    if (!badgeText.isNullOrBlank()) {
      CharmeraStatusBadge(
        label = badgeText,
        tone = StatusBadgeTone.Warning,
      )
    }
    Text(
      text = headline,
      style = CharmeraTheme.type.headline,
      color = colors.inkPrimary,
      textAlign = TextAlign.Center,
    )
    Text(
      text = body,
      style = CharmeraTheme.type.body,
      color = colors.inkSecondary,
      textAlign = TextAlign.Center,
    )
    if (primaryActionLabel != null && onPrimaryAction != null) {
      CharmeraPillButton(
        text = primaryActionLabel,
        onClick = onPrimaryAction,
        variant = CharmeraButtonVariant.Primary,
        modifier = Modifier.fillMaxWidth(),
      )
    }
    if (secondaryActionLabel != null && onSecondaryAction != null) {
      CharmeraPillButton(
        text = secondaryActionLabel,
        onClick = onSecondaryAction,
        variant = CharmeraButtonVariant.Outlined,
        modifier = Modifier.fillMaxWidth(),
      )
    }
  }
}
