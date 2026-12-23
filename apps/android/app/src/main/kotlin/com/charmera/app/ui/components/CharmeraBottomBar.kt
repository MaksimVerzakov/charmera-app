package com.charmera.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraElevation
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import kotlin.math.PI
import kotlin.math.sin

enum class GalleryTab(
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
) {
  Photos("Photos", Icons.Filled.PhotoCamera, Icons.Outlined.PhotoCamera),
  Videos("Videos", Icons.Filled.Videocam, Icons.Outlined.Videocam),
}

/**
 * Compact Google Camera-style icon-only Photo/Video mode switcher with a spring-animated
 * sliding pill thumb, volume-preserving mid-flight stretch, horizontal swipe support,
 * haptic feedback, and accessible TalkBack semantics.
 */
@Composable
fun CharmeraBottomBar(
  selectedTab: GalleryTab,
  onSelectTab: (GalleryTab) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = CharmeraTheme.colors
  val haptic = LocalHapticFeedback.current
  val density = LocalDensity.current
  val needsActiveBorder = colors.edition == BlindBoxEdition.CLASSIC_GRAY ||
    colors.edition == BlindBoxEdition.CREAM_GEOMETRIC ||
    colors.edition == BlindBoxEdition.SECRET_CLEAR

  val slotWidth = CharmeraSizes.TouchTargetMin + CharmeraSpacing.Md // 60dp
  val slotHeight = CharmeraSizes.TouchTargetMin // 48dp
  val slotGap = CharmeraSpacing.Xs // 4dp
  val stepPx = with(density) { (slotWidth + slotGap).toPx() }
  val swipeThresholdPx = with(density) { CharmeraSpacing.Xl.toPx() }

  val indicatorProgress by animateFloatAsState(
    targetValue = selectedTab.ordinal.toFloat(),
    animationSpec = spring(
      dampingRatio = 0.72f,
      stiffness = Spring.StiffnessMedium,
    ),
    label = "modeSwitchSlide",
  )

  val activeThumbColor by animateColorAsState(
    targetValue = colors.headerBg,
    animationSpec = tween(durationMillis = 220),
    label = "modeSwitchThumbColor",
  )

  fun triggerSelect(target: GalleryTab) {
    if (target != selectedTab) {
      haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
      onSelectTab(target)
    }
  }

  Box(
    modifier = modifier
      .fillMaxWidth()
      .background(
        Brush.verticalGradient(
          colors = listOf(
            colors.surfaceCanvas.copy(alpha = 0f),
            colors.surfaceCanvas.copy(alpha = 0.88f),
          ),
        ),
      )
      .navigationBarsPadding()
      .padding(horizontal = CharmeraSpacing.Xl, vertical = CharmeraSpacing.Md),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = CharmeraShapes.Pill,
      color = colors.surfaceCanvas,
      shadowElevation = CharmeraElevation.Floating,
      border = BorderStroke(CharmeraBorders.Hairline, colors.borderHairline),
    ) {
      var accumulatedDrag by remember { mutableFloatStateOf(0f) }

      Box(
        modifier = Modifier
          .padding(CharmeraSpacing.Xs)
          .pointerInput(selectedTab) {
            detectHorizontalDragGestures(
              onDragStart = { accumulatedDrag = 0f },
              onDragEnd = { accumulatedDrag = 0f },
              onDragCancel = { accumulatedDrag = 0f },
              onHorizontalDrag = { _, dragAmount ->
                accumulatedDrag += dragAmount
                if (accumulatedDrag > swipeThresholdPx && selectedTab == GalleryTab.Photos) {
                  accumulatedDrag = 0f
                  triggerSelect(GalleryTab.Videos)
                } else if (accumulatedDrag < -swipeThresholdPx && selectedTab == GalleryTab.Videos) {
                  accumulatedDrag = 0f
                  triggerSelect(GalleryTab.Photos)
                }
              },
            )
          },
      ) {
        // Spring-animated sliding pill thumb with subtle elastic stretch mid-flight
        val thumbBaseModifier = Modifier
          .size(width = slotWidth, height = slotHeight)
          .graphicsLayer {
            val clamped = indicatorProgress.coerceIn(0f, 1f)
            val midFlight = sin(clamped * PI).toFloat()
            translationX = indicatorProgress * stepPx
            scaleX = 1f + 0.14f * midFlight
            scaleY = 1f - 0.06f * midFlight
          }
          .clip(CharmeraShapes.Pill)
          .background(activeThumbColor)

        Box(
          modifier = if (needsActiveBorder) {
            thumbBaseModifier.border(CharmeraBorders.Hairline, colors.inkPrimary, CharmeraShapes.Pill)
          } else {
            thumbBaseModifier
          },
        )

        // Foreground icon-only mode slots
        Row(
          horizontalArrangement = Arrangement.spacedBy(slotGap),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          GalleryTab.entries.forEach { tab ->
            val isSelected = selectedTab == tab
            val contentColor by animateColorAsState(
              targetValue = if (isSelected) colors.headerContent else colors.inkSecondary,
              animationSpec = tween(durationMillis = 200),
              label = "modeSwitchIconTint",
            )
            val iconScale by animateFloatAsState(
              targetValue = if (isSelected) 1.06f else 0.94f,
              animationSpec = spring(
                dampingRatio = 0.65f,
                stiffness = Spring.StiffnessMediumLow,
              ),
              label = "modeSwitchIconScale",
            )
            val interactionSource = remember { MutableInteractionSource() }

            Box(
              modifier = Modifier
                .size(width = slotWidth, height = slotHeight)
                .clip(CharmeraShapes.Pill)
                .clickable(
                  interactionSource = interactionSource,
                  indication = null,
                  role = Role.Tab,
                  onClick = { triggerSelect(tab) },
                )
                .semantics {
                  contentDescription = tab.label
                  selected = isSelected
                },
              contentAlignment = Alignment.Center,
            ) {
              AnimatedContent(
                targetState = isSelected,
                transitionSpec = {
                  (fadeIn(animationSpec = tween(150)) + scaleIn(
                    initialScale = 0.84f,
                    animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                  )) togetherWith (fadeOut(animationSpec = tween(110)) + scaleOut(targetScale = 0.84f))
                },
                label = "modeSwitchIconCrossfade",
              ) { active ->
                Icon(
                  imageVector = if (active) tab.selectedIcon else tab.unselectedIcon,
                  contentDescription = null,
                  tint = contentColor,
                  modifier = Modifier
                    .size(CharmeraSizes.IconLg)
                    .graphicsLayer {
                      scaleX = iconScale
                      scaleY = iconScale
                    },
                )
              }
            }
          }
        }
      }
    }
  }
}
