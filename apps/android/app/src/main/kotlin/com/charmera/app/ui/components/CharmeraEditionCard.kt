package com.charmera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/**
 * "Select your Charmera" card with the 1987 / Millennium switch and the live 3D camera, shared by
 * Settings and the empty gallery. Switching picks a camera of that series right away, so the 3D
 * camera, the strip and the app theme always show the same design.
 */
@Composable
fun CharmeraEditionCard(
  selectedEdition: BlindBoxEdition,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  // Where switching back returns to: the camera that was picked before the switch
  var previousEdition by rememberSaveable { mutableStateOf<BlindBoxEdition?>(null) }

  CharmeraCard(modifier = modifier) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = CharmeraSpacing.Xl),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      Text(
        text = "Select your Charmera",
        style = CharmeraTheme.type.title,
        color = colors.inkPrimary,
        modifier = Modifier.padding(horizontal = CharmeraSpacing.Xl),
      )

      CharmeraSeriesSwitch(
        selectedSeries = selectedEdition.series,
        onSelectSeries = { series ->
          val target = previousEdition?.takeIf { it.series == series } ?: series.editions.first()
          previousEdition = selectedEdition
          onSelectEdition(target)
        },
        modifier = Modifier.padding(horizontal = CharmeraSpacing.Xl),
      )

      Charmera3dTurntablePicker(
        selectedEdition = selectedEdition,
        onSelectEdition = onSelectEdition,
      )
    }
  }
}
