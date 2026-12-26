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

/** A blind-box release of the Charmera. Each one has its own set of [BlindBoxEdition] designs. */
enum class CharmeraSeries(val tokenKey: String, val displayName: String) {
  FLING_1987(tokenKey = "fling1987", displayName = "1987"),
  MILLENNIUM(tokenKey = "millennium", displayName = "Millennium"),
  ;

  val editions: List<BlindBoxEdition> by lazy { BlindBoxEdition.entries.filter { it.series == this } }
}

enum class BlindBoxEdition(
  val series: CharmeraSeries,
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
) {
  FLING_1987(
    series = CharmeraSeries.FLING_1987,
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
  ),
  RED_WORDMARK(
    series = CharmeraSeries.FLING_1987,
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
  ),
  BLACK_RAINBOW(
    series = CharmeraSeries.FLING_1987,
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
  ),
  RETRO_BLUE(
    series = CharmeraSeries.FLING_1987,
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
  ),
  CLASSIC_GRAY(
    series = CharmeraSeries.FLING_1987,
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
  ),
  CREAM_GEOMETRIC(
    series = CharmeraSeries.FLING_1987,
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
  ),
  SECRET_CLEAR(
    series = CharmeraSeries.FLING_1987,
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
  ),
  PLATINUM_STRIPE(
    series = CharmeraSeries.MILLENNIUM,
    tokenKey = "platinumStripe",
    displayName = "Platinum",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFFD3D8E0),
    headerContent = Color(0xFF14182B),
    surfaceCanvas = Color(0xFFF8F9FB),
    surfaceSpec = Color(0xFFE8EBF1),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF14182B),
    inkSecondary = Color(0xFF4E5468),
    borderHairline = Color(0x2414182B),
    accent = Color(0xFF2340B8),
    accentContent = Color(0xFFFFFFFF),
  ),
  PINK_SUNSET(
    series = CharmeraSeries.MILLENNIUM,
    tokenKey = "pinkSunset",
    displayName = "Bubblegum",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFFE6B3D1),
    headerContent = Color(0xFF2E1224),
    surfaceCanvas = Color(0xFFFFF8FB),
    surfaceSpec = Color(0xFFFCE6F0),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF2B101E),
    inkSecondary = Color(0xFF704459),
    borderHairline = Color(0x247A1F4D),
    accent = Color(0xFFC2256F),
    accentContent = Color(0xFFFFFFFF),
  ),
  ORANGE_PIXEL(
    series = CharmeraSeries.MILLENNIUM,
    tokenKey = "orangePixel",
    displayName = "Tangerine",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFFF0702E),
    headerContent = Color(0xFF1F1006),
    surfaceCanvas = Color(0xFFFFFAF6),
    surfaceSpec = Color(0xFFFCEADD),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF24140A),
    inkSecondary = Color(0xFF6A4A37),
    borderHairline = Color(0x24702F08),
    accent = Color(0xFFF0702E),
    accentContent = Color(0xFF1F1006),
  ),
  GREEN_RIBBED(
    series = CharmeraSeries.MILLENNIUM,
    tokenKey = "greenRibbed",
    displayName = "Lime",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFF98CF50),
    headerContent = Color(0xFF14200A),
    surfaceCanvas = Color(0xFFFBFDF5),
    surfaceSpec = Color(0xFFEDF5DC),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF16200D),
    inkSecondary = Color(0xFF4C5B39),
    borderHairline = Color(0x24314D0C),
    accent = Color(0xFF98CF50),
    accentContent = Color(0xFF14200A),
  ),
  BLUE_DOTS(
    series = CharmeraSeries.MILLENNIUM,
    tokenKey = "blueDots",
    displayName = "Ocean",
    isDark = true,
    followsSystem = false,
    headerBg = Color(0xFF1D4F8C),
    headerContent = Color(0xFFF2F7FD),
    surfaceCanvas = Color(0xFF08182C),
    surfaceSpec = Color(0xFF10294A),
    surfaceFloating = Color(0xFF193A63),
    inkPrimary = Color(0xFFF2F7FD),
    inkSecondary = Color(0xFFA8C0DC),
    borderHairline = Color(0x29FFFFFF),
    accent = Color(0xFF5CD0E6),
    accentContent = Color(0xFF08182C),
  ),
  BLACK_GOLD(
    series = CharmeraSeries.MILLENNIUM,
    tokenKey = "blackGold",
    displayName = "Gold",
    isDark = true,
    followsSystem = false,
    headerBg = Color(0xFF17130B),
    headerContent = Color(0xFFDDB950),
    surfaceCanvas = Color(0xFF0D0B07),
    surfaceSpec = Color(0xFF1E1A11),
    surfaceFloating = Color(0xFF2B2518),
    inkPrimary = Color(0xFFFAF4E4),
    inkSecondary = Color(0xFFB9AE94),
    borderHairline = Color(0x29FFE9B0),
    accent = Color(0xFFDDB950),
    accentContent = Color(0xFF17130B),
  ),
  SECRET_MIRROR(
    series = CharmeraSeries.MILLENNIUM,
    tokenKey = "secretMirror",
    displayName = "Mirror",
    isDark = false,
    followsSystem = false,
    headerBg = Color(0xFFAEB4BC),
    headerContent = Color(0xFF131A24),
    surfaceCanvas = Color(0xFFF5F7FA),
    surfaceSpec = Color(0xFFE2E7EE),
    surfaceFloating = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF131A24),
    inkSecondary = Color(0xFF4A5564),
    borderHairline = Color(0x29131A24),
    accent = Color(0xFF36475E),
    accentContent = Color(0xFFFFFFFF),
  ),
  ;

  /** The rare design of its series, found in 1 of 48 real boxes. */
  val isSecret: Boolean get() = this == SECRET_CLEAR || this == SECRET_MIRROR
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
  /** A sheet that sits against the bottom edge of the screen. */
  val PanelTop = RoundedCornerShape(topStart = CharmeraRadii.Panel, topEnd = CharmeraRadii.Panel)
  val Pill = RoundedCornerShape(CharmeraRadii.Pill)
  /** A handle docked flush against the right edge of the screen (fast-scroll thumb). */
  val PillStart = RoundedCornerShape(topStart = CharmeraRadii.Pill, bottomStart = CharmeraRadii.Pill)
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
  /** From this width on, the gallery shows six columns instead of three. */
  val WideGridMinWidth = 600.dp
  val IconMd = 20.dp
  val IconLg = 24.dp
  val DeviceBadge = 40.dp
  val TouchTargetMin = 48.dp
  val BottomBarClearance = 112.dp
}
