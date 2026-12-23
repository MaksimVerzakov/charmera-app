package com.charmera.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraTheme

/**
 * Standard flat Kodak Charmera panel built on Material 3 [OutlinedCard]:
 * `surface.spec` (`#F4F4F4`), `radius.panel` (`24dp`), and `1dp` `border.hairline`.
 */
@Composable
fun CharmeraCard(
  modifier: Modifier = Modifier,
  content: @Composable ColumnScope.() -> Unit,
) {
  val colors = CharmeraTheme.colors
  OutlinedCard(
    modifier = modifier.fillMaxWidth(),
    shape = CharmeraShapes.Panel,
    colors = CardDefaults.outlinedCardColors(
      containerColor = colors.surfaceSpec,
      contentColor = colors.inkPrimary,
    ),
    border = BorderStroke(CharmeraBorders.Hairline, colors.borderHairline),
    content = content,
  )
}
