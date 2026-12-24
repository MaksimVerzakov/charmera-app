package com.charmera.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * Motion used across the app. Anything that moves or resizes uses a spring, so it can be interrupted
 * halfway without a jump. Compose shortens all of it to nothing when animations are turned off in
 * Android's accessibility settings.
 */
object CharmeraMotion {
  /** Movement across the screen: a photo growing out of the grid, or the gallery changing mode. */
  fun <T> spatial(visibilityThreshold: T? = null): FiniteAnimationSpec<T> = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 500f,
    visibilityThreshold = visibilityThreshold,
  )

  /** Small things that only fade: badges, bars and loaded thumbnails. */
  fun <T> fade(): FiniteAnimationSpec<T> = tween(durationMillis = 180)

  /** Follows the finger during Android's back gesture, as recommended for predictive back. */
  val BackGesture = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

  /** How far a screen shrinks during the back gesture. */
  const val BACK_GESTURE_SHRINK = 0.1f
}
