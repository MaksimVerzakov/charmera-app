package com.charmera.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.charmera.app.ui.theme.CharmeraTheme

/** Moving wave for work in progress. Without a [fraction] the wave runs across the whole track. */
@Composable
fun CharmeraWavyProgress(
  fraction: Float?,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  if (fraction == null) {
    LinearWavyProgressIndicator(
      modifier = modifier.fillMaxWidth(),
      color = colors.accent,
      trackColor = colors.borderHairline,
    )
  } else {
    val animatedFraction by animateFloatAsState(
      targetValue = fraction.coerceIn(0f, 1f),
      animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
      label = "progress",
    )
    LinearWavyProgressIndicator(
      progress = { animatedFraction },
      modifier = modifier.fillMaxWidth(),
      color = colors.accent,
      trackColor = colors.borderHairline,
    )
  }
}
