package com.charmera.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharmeraTopBar(
  title: String,
  modifier: Modifier = Modifier,
  badgeText: String? = null,
  navigationIcon: (@Composable () -> Unit)? = null,
  actions: @Composable RowScope.() -> Unit = {},
) {
  val colors = CharmeraTheme.colors

  Column(modifier = modifier.fillMaxWidth()) {
    TopAppBar(
      colors = TopAppBarDefaults.topAppBarColors(
        containerColor = colors.headerBg,
        scrolledContainerColor = colors.headerBg,
        titleContentColor = colors.headerContent,
        navigationIconContentColor = colors.headerContent,
        actionIconContentColor = colors.headerContent,
      ),
      navigationIcon = {
        navigationIcon?.invoke()
      },
      title = {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
        ) {
          Text(
            text = title,
            style = if (navigationIcon != null) CharmeraTheme.type.title else CharmeraTheme.type.headline,
            color = colors.headerContent,
          )
          if (!badgeText.isNullOrBlank()) {
            Box(
              modifier = Modifier
                .clip(CharmeraShapes.Pill)
                .border(
                  width = CharmeraBorders.Hairline,
                  color = colors.headerContent,
                  shape = CharmeraShapes.Pill,
                )
                .padding(horizontal = CharmeraSpacing.Sm, vertical = CharmeraSpacing.Xs),
            ) {
              Text(
                text = badgeText,
                style = CharmeraTheme.type.monoMeta,
                color = colors.headerContent,
              )
            }
          }
        }
      },
      actions = {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Xs),
          modifier = Modifier.padding(end = CharmeraSpacing.Sm),
          content = actions,
        )
      },
    )

    // Authentic 1987 Charmera shell stripe (omitted on Transparent/System edition)
    AnimatedContent(
      targetState = colors.accentStripe,
      transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) },
      label = "topBarRetroStripe",
    ) { stripeColors ->
      if (stripeColors.isNotEmpty()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(CharmeraSizes.RetroStripeHeight),
        ) {
          stripeColors.forEach { bandColor ->
            Box(
              modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(bandColor),
            )
          }
        }
      }
    }
  }
}
