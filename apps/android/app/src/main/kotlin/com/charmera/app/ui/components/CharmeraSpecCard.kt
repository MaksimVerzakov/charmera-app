package com.charmera.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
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

data class SpecRow(
  val label: String,
  val value: String,
  val monoValue: Boolean = false,
)

@Composable
fun CharmeraSpecCard(
  rows: List<SpecRow>,
  modifier: Modifier = Modifier,
  title: String? = null,
) {
  val colors = CharmeraTheme.colors

  Column(
    modifier = modifier
      .fillMaxWidth()
      .clip(CharmeraShapes.Panel)
      .background(colors.surfaceSpec)
      .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
      .padding(CharmeraSpacing.Xl),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
  ) {
    if (!title.isNullOrBlank()) {
      Text(
        text = title,
        style = CharmeraTheme.type.title,
        color = colors.inkPrimary,
      )
    }

    rows.forEachIndexed { index, row ->
      if (index > 0 || !title.isNullOrBlank()) {
        HorizontalDivider(
          thickness = CharmeraBorders.Hairline,
          color = colors.borderHairline,
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
        verticalAlignment = Alignment.Top,
      ) {
        Text(
          text = row.label.uppercase(),
          style = CharmeraTheme.type.monoMeta,
          color = colors.inkSecondary,
          modifier = Modifier.weight(0.38f),
        )
        Text(
          text = row.value,
          style = if (row.monoValue) CharmeraTheme.type.monoMeta else CharmeraTheme.type.body,
          color = colors.inkPrimary,
          textAlign = TextAlign.End,
          modifier = Modifier.weight(0.62f),
        )
      }
    }
  }
}
