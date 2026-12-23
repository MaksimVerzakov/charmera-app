package com.charmera.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Single Kotlin mirror of `packages/design-tokens/tokens.json`.
 * Verified 1:1 by `DesignSystemGuardrailTest`.
 */
object CharmeraColors {
  // Brand
  val BrandYellow = Color(0xFFFFB700)
  val BrandGold = Color(0xFFF0C417)
  val BrandRed = Color(0xFFE30613)

  // Surface
  val SurfaceCanvas = Color(0xFFFFFFFF)
  val SurfaceSpec = Color(0xFFF4F4F4)
  val SurfaceTicker = Color(0xFF000000)

  // Ink
  val InkPrimary = Color(0xFF1A1A1A)
  val InkSecondary = Color(0xFF5B5F73)
  val InkInverse = Color(0xFFFFFFFF)
  val InkInverseSecondary = Color(0xFFB8BCCB)

  // Border
  val BorderHairline = Color(0x1F1A1A1A)

  // Status
  val StatusSuccess = Color(0xFF007E33)
  val StatusSuccessBg = Color(0xFFE0F4E8)
  val StatusWarning = Color(0xFFFFB74A)
  val StatusWarningBg = Color(0xFFFFF6E9)
  val StatusError = Color(0xFFC62828)
  val StatusErrorBg = Color(0xFFFEE7E7)
}

enum class BlindBoxEdition(
  val tokenKey: String,
  val displayName: String,
  val headerBg: Color,
  val headerContent: Color,
) {
  FLING_1987(
    tokenKey = "fling1987",
    displayName = "1987 Yellow Fling",
    headerBg = Color(0xFFFFB700),
    headerContent = Color(0xFF1A1A1A),
  ),
  RED_WORDMARK(
    tokenKey = "redWordmark",
    displayName = "Red Wordmark",
    headerBg = Color(0xFFE30613),
    headerContent = Color(0xFFFFFFFF),
  ),
  BLACK_RAINBOW(
    tokenKey = "blackRainbow",
    displayName = "Black Rainbow",
    headerBg = Color(0xFF1A1A1A),
    headerContent = Color(0xFFFFFFFF),
  ),
  RETRO_BLUE(
    tokenKey = "retroBlue",
    displayName = "Retro Blue",
    headerBg = Color(0xFF1E64C8),
    headerContent = Color(0xFFFFFFFF),
  ),
  CLASSIC_GRAY(
    tokenKey = "classicGray",
    displayName = "Classic Gray",
    headerBg = Color(0xFFD9D9D9),
    headerContent = Color(0xFF1A1A1A),
  ),
  CREAM_GEOMETRIC(
    tokenKey = "creamGeometric",
    displayName = "Cream Geometric",
    headerBg = Color(0xFFF5EFE0),
    headerContent = Color(0xFF1A1A1A),
  ),
  SECRET_CLEAR(
    tokenKey = "secretClear",
    displayName = "Secret Clear",
    headerBg = Color(0xFFE8EDF2),
    headerContent = Color(0xFF1A1A1A),
  ),
}

object CharmeraSpacing {
  val Xs = 4.dp
  val Sm = 8.dp
  val Md = 12.dp
  val Lg = 16.dp
  val Xl = 24.dp
  val Xxl = 32.dp
}

object CharmeraRadii {
  val Xs = 4.dp
  val Sm = 6.dp
  val Input = 8.dp
  val Card = 12.dp
  val Panel = 24.dp
  val Pill = 60.dp
  val Full = 999.dp
}

object CharmeraShapes {
  val Xs = RoundedCornerShape(CharmeraRadii.Xs)
  val Sm = RoundedCornerShape(CharmeraRadii.Sm)
  val Input = RoundedCornerShape(CharmeraRadii.Input)
  val Card = RoundedCornerShape(CharmeraRadii.Card)
  val Panel = RoundedCornerShape(CharmeraRadii.Panel)
  val Pill = RoundedCornerShape(CharmeraRadii.Pill)
  val Full = RoundedCornerShape(CharmeraRadii.Full)
}

object CharmeraBorders {
  val Hairline = 1.dp
  val Emphasis = 2.dp
}

object CharmeraElevation {
  val None = 0.dp
  val Floating = 8.dp
}

object CharmeraSizes {
  val GridGap = 2.dp
  val IconMd = 20.dp
  val IconLg = 24.dp
  val DeviceBadge = 40.dp
  val TouchTargetMin = 48.dp
  val BottomBarClearance = 112.dp
}
