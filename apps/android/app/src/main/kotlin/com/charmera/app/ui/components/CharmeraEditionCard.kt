package com.charmera.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/**
 * "Select your Charmera" card with the 1987 / Millennium switch and the live 3D camera, shared by
 * Settings and the empty gallery. `Blind box` leaves the choice to chance instead. Switching picks a camera of that series right away, so the 3D
 * camera, the strip and the app theme always show the same design.
 */
@Composable
fun CharmeraEditionCard(
  selectedEdition: BlindBoxEdition,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  onOpenBlindBox: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  // Where switching back returns to: the camera that was picked before the switch
  var previousEdition by rememberSaveable { mutableStateOf<BlindBoxEdition?>(null) }

  CharmeraCard(modifier = modifier) {
    Column(
      // The title row is as tall as its button, which takes up the rest of the space above and below
      modifier = Modifier
        .fillMaxWidth()
        .padding(top = CharmeraSpacing.Md, bottom = CharmeraSpacing.Xl),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = CharmeraSizes.TouchTargetMin)
          .padding(start = CharmeraSpacing.Xl, end = CharmeraSpacing.Md),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Select your Charmera",
          style = CharmeraTheme.type.title,
          color = colors.inkPrimary,
          modifier = Modifier.weight(1f),
        )
        TextButton(
          onClick = onOpenBlindBox,
          modifier = Modifier.heightIn(min = CharmeraSizes.TouchTargetMin),
          contentPadding = PaddingValues(horizontal = CharmeraSpacing.Md),
        ) {
          Icon(
            imageVector = Icons.Outlined.CardGiftcard,
            contentDescription = null,
            tint = colors.inkPrimary,
            modifier = Modifier.size(CharmeraSizes.IconMd),
          )
          Text(
            text = "Blind box",
            style = CharmeraTheme.type.label,
            color = colors.inkPrimary,
            modifier = Modifier.padding(start = CharmeraSpacing.Sm),
          )
        }
      }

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
        modifier = Modifier.padding(top = CharmeraSpacing.Md),
      )
    }
  }
}
