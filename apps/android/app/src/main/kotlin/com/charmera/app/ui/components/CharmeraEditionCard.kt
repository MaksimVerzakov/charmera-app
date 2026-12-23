package com.charmera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

/** "Select your Charmera" card with the live 3D camera, shared by Settings and the empty gallery. */
@Composable
fun CharmeraEditionCard(
  selectedEdition: BlindBoxEdition,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors

  CharmeraCard(modifier = modifier) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = CharmeraSpacing.Xl),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
    ) {
      Text(
        text = "Select your Charmera",
        style = CharmeraTheme.type.title,
        color = colors.inkPrimary,
        modifier = Modifier.padding(horizontal = CharmeraSpacing.Xl),
      )

      Charmera3dTurntablePicker(
        selectedEdition = selectedEdition,
        onSelectEdition = onSelectEdition,
      )
    }
  }
}
