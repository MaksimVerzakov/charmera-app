package com.charmera.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.charmera.app.ui.theme.CharmeraSeries
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraTheme

/** Material 3 segmented control that switches between the 1987 and Millennium cameras. */
@Composable
fun CharmeraSeriesSwitch(
  selectedSeries: CharmeraSeries,
  onSelectSeries: (CharmeraSeries) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val series = CharmeraSeries.entries

  SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
    series.forEachIndexed { index, item ->
      SegmentedButton(
        selected = item == selectedSeries,
        onClick = { if (item != selectedSeries) onSelectSeries(item) },
        shape = SegmentedButtonDefaults.itemShape(index, series.size, baseShape = CharmeraShapes.Pill),
        modifier = Modifier.heightIn(min = CharmeraSizes.TouchTargetMin),
        colors = SegmentedButtonDefaults.colors(
          activeContainerColor = colors.accent,
          activeContentColor = colors.accentContent,
          activeBorderColor = colors.borderHairline,
          inactiveContainerColor = colors.surfaceFloating,
          inactiveContentColor = colors.inkPrimary,
          inactiveBorderColor = colors.borderHairline,
        ),
        icon = {},
        label = { Text(text = item.displayName, style = CharmeraTheme.type.label) },
      )
    }
  }
}
