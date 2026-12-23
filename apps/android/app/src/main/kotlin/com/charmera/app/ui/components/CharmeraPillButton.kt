package com.charmera.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraElevation
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

enum class CharmeraButtonVariant {
  Primary,
  Outlined,
  Accent,
}

@Composable
fun CharmeraPillButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  variant: CharmeraButtonVariant = CharmeraButtonVariant.Primary,
  enabled: Boolean = true,
) {
  val colors = CharmeraTheme.colors

  val containerColor = when (variant) {
    CharmeraButtonVariant.Primary -> colors.accent
    CharmeraButtonVariant.Outlined -> colors.surfaceCanvas
    CharmeraButtonVariant.Accent -> colors.accent
  }
  val contentColor = when (variant) {
    CharmeraButtonVariant.Primary -> colors.accentContent
    CharmeraButtonVariant.Outlined -> colors.inkPrimary
    CharmeraButtonVariant.Accent -> colors.accentContent
  }
  val border = when (variant) {
    CharmeraButtonVariant.Outlined -> BorderStroke(
      CharmeraBorders.Hairline,
      if (enabled) colors.inkPrimary else colors.borderHairline,
    )
    else -> null
  }

  Button(
    onClick = onClick,
    modifier = modifier.defaultMinSize(minHeight = CharmeraSizes.TouchTargetMin),
    enabled = enabled,
    shape = CharmeraShapes.Pill,
    colors = ButtonDefaults.buttonColors(
      containerColor = containerColor,
      contentColor = contentColor,
      disabledContainerColor = colors.surfaceSpec,
      disabledContentColor = colors.inkSecondary,
    ),
    border = border,
    elevation = ButtonDefaults.buttonElevation(
      defaultElevation = CharmeraElevation.None,
      pressedElevation = CharmeraElevation.None,
    ),
    contentPadding = PaddingValues(
      horizontal = CharmeraSpacing.Xl,
      vertical = CharmeraSpacing.Md,
    ),
  ) {
    Text(
      text = text,
      style = CharmeraTheme.type.label,
    )
  }
}
