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

  // Status (light)
  val StatusSuccess = Color(0xFF007E33)
  val StatusSuccessBg = Color(0xFFE0F4E8)
  val StatusWarning = Color(0xFFFFB74A)
  val StatusWarningBg = Color(0xFFFFF6E9)
  val StatusError = Color(0xFFC62828)
  val StatusErrorBg = Color(0xFFFEE7E7)

  // Status (dark-theme surfaces: Midnight & Transparent Dark)
  val StatusSuccessDark = Color(0xFF4ADE80)
  val StatusSuccessBgDark = Color(0xFF132E1F)
  val StatusWarningDark = Color(0xFFFFB74A)
  val StatusWarningBgDark = Color(0xFF332510)
  val StatusErrorDark = Color(0xFFFF6B6B)
  val StatusErrorBgDark = Color(0xFF361618)
}

enum class BlindBoxEdition(
  val tokenKey: String,
  val displayName: String,
  val isDark: Boolean,
  val followsSystem: Boolean,
  val headerBg: Color,
  val headerContent: Color,
  val surfaceCanvas: Color,
  val surfaceSpec: Color,
  val surfaceFloating: Color,
  val inkPrimary: Color,
  val inkSecondary: Color,
  val borderHairline: Color,
  val accent: Color,
  val accentContent: Color,
  val stripe: List<Color>,
) {
  FLING_1987(
    tokenKey = "fling1987",
    displayName = "Amber",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFFFFB700),
    headerContent = Color(0xFF1A1A1A),
    surfaceCanvas = Color(0xFFFFFDF7),
    surfaceSpec = Color(0xFFF8F1DE),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF1A1A1A),
    inkSecondary = Color(0xFF5E5544),
    borderHairline = Color(0x241A1508),
    accent = Color(0xFFFFB700),
    accentContent = Color(0xFF1A1A1A),
    stripe = listOf(Color(0xFFE30613), Color(0xFFF36F21), Color(0xFFB52B65), Color(0xFF1F2D6B)),
  ),
  RED_WORDMARK(
    tokenKey = "redWordmark",
    displayName = "Crimson",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFFE30613),
    headerContent = Color(0xFFFFFFFF),
    surfaceCanvas = Color(0xFFFFF9F9),
    surfaceSpec = Color(0xFFFBEBEC),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF1E1213),
    inkSecondary = Color(0xFF6B4B4D),
    borderHairline = Color(0x246E1015),
    accent = Color(0xFFE30613),
    accentContent = Color(0xFFFFFFFF),
    stripe = listOf(Color(0xFF1A1A1A), Color(0xFFFFB700), Color(0xFF1A1A1A)),
  ),
  BLACK_RAINBOW(
    tokenKey = "blackRainbow",
    displayName = "Midnight",
    isDark = true,
    followsSystem = false,
    headerBg = Color(0xFF121216),
    headerContent = Color(0xFFF5F6FA),
    surfaceCanvas = Color(0xFF0E0E12),
    surfaceSpec = Color(0xFF1B1C24),
    surfaceFloating = Color(0xFF252733),
    inkPrimary = Color(0xFFF5F6FA),
    inkSecondary = Color(0xFFA6AABF),
    borderHairline = Color(0x29FFFFFF),
    accent = Color(0xFFFFB700),
    accentContent = Color(0xFF121216),
    stripe = listOf(
      Color(0xFFE30613),
      Color(0xFFFFB700),
      Color(0xFF22C55E),
      Color(0xFF06B6D4),
      Color(0xFF8B5CF6),
    ),
  ),
  RETRO_BLUE(
    tokenKey = "retroBlue",
    displayName = "Cobalt",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFF1E64C8),
    headerContent = Color(0xFFFFFFFF),
    surfaceCanvas = Color(0xFFF6F9FF),
    surfaceSpec = Color(0xFFE6EFFC),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF111D33),
    inkSecondary = Color(0xFF46597A),
    borderHairline = Color(0x241E4080),
    accent = Color(0xFF1E64C8),
    accentContent = Color(0xFFFFFFFF),
    stripe = listOf(Color(0xFF133C7A), Color(0xFF00B8C5), Color(0xFFFFB700)),
  ),
  CLASSIC_GRAY(
    tokenKey = "classicGray",
    displayName = "Silver",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFFD9D9D9),
    headerContent = Color(0xFF1A1A1A),
    surfaceCanvas = Color(0xFFF7F7F8),
    surfaceSpec = Color(0xFFEAECEF),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF1A1B1E),
    inkSecondary = Color(0xFF545763),
    borderHairline = Color(0x261A1B1E),
    accent = Color(0xFFC9185B),
    accentContent = Color(0xFFFFFFFF),
    stripe = listOf(Color(0xFFE91E63), Color(0xFFFF6D00), Color(0xFFFFB700), Color(0xFF1A1A1A)),
  ),
  CREAM_GEOMETRIC(
    tokenKey = "creamGeometric",
    displayName = "Warm Cream",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFFF5EFE0),
    headerContent = Color(0xFF1A1A1A),
    surfaceCanvas = Color(0xFFFBF8F1),
    surfaceSpec = Color(0xFFEFE7D6),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF1E1B16),
    inkSecondary = Color(0xFF5E5648),
    borderHairline = Color(0x262A2316),
    accent = Color(0xFF1E64C8),
    accentContent = Color(0xFFFFFFFF),
    stripe = listOf(Color(0xFFE30613), Color(0xFF1E64C8), Color(0xFFFFB700)),
  ),
  SECRET_CLEAR(
    tokenKey = "secretClear",
    displayName = "Frosted",
    isDark = false,
    followsSystem = true,
    headerBg = Color(0xFFF3EDF7),
    headerContent = Color(0xFF1D1B20),
    surfaceCanvas = Color(0xFFFEF7FF),
    surfaceSpec = Color(0xFFECE6F0),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF1D1B20),
    inkSecondary = Color(0xFF49454F),
    borderHairline = Color(0x2949454F),
    accent = Color(0xFF6750A4),
    accentContent = Color(0xFFFFFFFF),
    stripe = emptyList(),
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
  val RetroStripeHeight = 3.dp
  val IconMd = 20.dp
  val IconLg = 24.dp
  val DeviceBadge = 40.dp
  val TouchTargetMin = 48.dp
  val BottomBarClearance = 112.dp
}
