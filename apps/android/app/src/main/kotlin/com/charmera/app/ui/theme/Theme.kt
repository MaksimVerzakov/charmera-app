package com.charmera.app.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode

@Immutable
data class CharmeraPalette(
  val edition: BlindBoxEdition = BlindBoxEdition.FLING_1987,
  val isDark: Boolean = edition.isDark,
  val brandYellow: Color = CharmeraColors.BrandYellow,
  val brandGold: Color = CharmeraColors.BrandGold,
  val brandRed: Color = CharmeraColors.BrandRed,
  val headerBg: Color = edition.headerBg,
  val headerContent: Color = edition.headerContent,
  val surfaceCanvas: Color = edition.surfaceCanvas,
  val surfaceSpec: Color = edition.surfaceSpec,
  val surfaceFloating: Color = edition.surfaceFloating,
  val surfaceTicker: Color = CharmeraColors.SurfaceTicker,
  val inkPrimary: Color = edition.inkPrimary,
  val inkSecondary: Color = edition.inkSecondary,
  val inkInverse: Color = CharmeraColors.InkInverse,
  val inkInverseSecondary: Color = CharmeraColors.InkInverseSecondary,
  val borderHairline: Color = edition.borderHairline,
  val accent: Color = edition.accent,
  val accentContent: Color = edition.accentContent,
  val accentStripe: List<Color> = edition.stripe,
  val statusSuccess: Color = if (isDark) CharmeraColors.StatusSuccessDark else CharmeraColors.StatusSuccess,
  val statusSuccessBg: Color = if (isDark) CharmeraColors.StatusSuccessBgDark else CharmeraColors.StatusSuccessBg,
  val statusWarning: Color = if (isDark) CharmeraColors.StatusWarningDark else CharmeraColors.StatusWarning,
  val statusWarningBg: Color = if (isDark) CharmeraColors.StatusWarningBgDark else CharmeraColors.StatusWarningBg,
  val statusError: Color = if (isDark) CharmeraColors.StatusErrorDark else CharmeraColors.StatusError,
  val statusErrorBg: Color = if (isDark) CharmeraColors.StatusErrorBgDark else CharmeraColors.StatusErrorBg,
)

private val LocalCharmeraPalette = staticCompositionLocalOf { CharmeraPalette() }
private val LocalCharmeraTypography = staticCompositionLocalOf { createCharmeraTypographyTokens() }

private val CharmeraMaterialShapes = Shapes(
  extraSmall = CharmeraShapes.Xs,
  small = CharmeraShapes.Input,
  medium = CharmeraShapes.Card,
  large = CharmeraShapes.Panel,
  extraLarge = CharmeraShapes.Panel,
)

object CharmeraTheme {
  val colors: CharmeraPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalCharmeraPalette.current

  val type: CharmeraTypographyTokens
    @Composable
    @ReadOnlyComposable
    get() = LocalCharmeraTypography.current
}

private fun paletteFromSystemScheme(
  edition: BlindBoxEdition,
  scheme: ColorScheme,
  isDark: Boolean,
): CharmeraPalette = CharmeraPalette(
  edition = edition,
  isDark = isDark,
  headerBg = scheme.surfaceContainer,
  headerContent = scheme.onSurface,
  surfaceCanvas = scheme.background,
  surfaceSpec = scheme.surfaceContainerHigh,
  surfaceFloating = scheme.surfaceContainerHighest,
  inkPrimary = scheme.onSurface,
  inkSecondary = scheme.onSurfaceVariant,
  borderHairline = scheme.outlineVariant,
  accent = scheme.primary,
  accentContent = scheme.onPrimary,
  accentStripe = emptyList(),
)

private val ThemeColorAnimSpec = tween<Color>(durationMillis = 320, easing = FastOutSlowInEasing)

@Composable
fun CharmeraTheme(
  edition: BlindBoxEdition = BlindBoxEdition.FLING_1987,
  content: @Composable () -> Unit,
) {
  val context = LocalContext.current
  val isInspection = LocalInspectionMode.current
  val systemDark = isSystemInDarkTheme()

  val systemScheme: ColorScheme? = if (edition.followsSystem) {
    when {
      !isInspection && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }
      systemDark -> darkColorScheme()
      else -> lightColorScheme()
    }
  } else {
    null
  }

  val targetPalette = remember(edition, systemScheme, systemDark) {
    if (edition.followsSystem && systemScheme != null) {
      paletteFromSystemScheme(edition = edition, scheme = systemScheme, isDark = systemDark)
    } else {
      CharmeraPalette(edition = edition)
    }
  }

  val headerBg by animateColorAsState(targetPalette.headerBg, ThemeColorAnimSpec, label = "themeHeaderBg")
  val headerContent by animateColorAsState(targetPalette.headerContent, ThemeColorAnimSpec, label = "themeHeaderContent")
  val surfaceCanvas by animateColorAsState(targetPalette.surfaceCanvas, ThemeColorAnimSpec, label = "themeCanvas")
  val surfaceSpec by animateColorAsState(targetPalette.surfaceSpec, ThemeColorAnimSpec, label = "themeSpec")
  val surfaceFloating by animateColorAsState(targetPalette.surfaceFloating, ThemeColorAnimSpec, label = "themeFloating")
  val inkPrimary by animateColorAsState(targetPalette.inkPrimary, ThemeColorAnimSpec, label = "themeInkPrimary")
  val inkSecondary by animateColorAsState(targetPalette.inkSecondary, ThemeColorAnimSpec, label = "themeInkSecondary")
  val borderHairline by animateColorAsState(targetPalette.borderHairline, ThemeColorAnimSpec, label = "themeBorder")
  val accent by animateColorAsState(targetPalette.accent, ThemeColorAnimSpec, label = "themeAccent")
  val accentContent by animateColorAsState(targetPalette.accentContent, ThemeColorAnimSpec, label = "themeAccentContent")

  val palette = targetPalette.copy(
    headerBg = headerBg,
    headerContent = headerContent,
    surfaceCanvas = surfaceCanvas,
    surfaceSpec = surfaceSpec,
    surfaceFloating = surfaceFloating,
    inkPrimary = inkPrimary,
    inkSecondary = inkSecondary,
    borderHairline = borderHairline,
    accent = accent,
    accentContent = accentContent,
  )

  val typeTokens = remember { createCharmeraTypographyTokens() }
  val materialTypography = remember(typeTokens) { typeTokens.toMaterial3Typography() }

  val colorScheme = remember(palette, systemScheme) {
    if (edition.followsSystem && systemScheme != null) {
      systemScheme
    } else if (palette.isDark) {
      darkColorScheme(
        primary = palette.accent,
        onPrimary = palette.accentContent,
        primaryContainer = palette.surfaceSpec,
        onPrimaryContainer = palette.inkPrimary,
        secondary = palette.headerBg,
        onSecondary = palette.headerContent,
        secondaryContainer = palette.surfaceSpec,
        onSecondaryContainer = palette.inkPrimary,
        tertiary = palette.brandRed,
        onTertiary = palette.inkInverse,
        background = palette.surfaceCanvas,
        onBackground = palette.inkPrimary,
        surface = palette.surfaceCanvas,
        onSurface = palette.inkPrimary,
        surfaceVariant = palette.surfaceSpec,
        onSurfaceVariant = palette.inkSecondary,
        surfaceContainerLowest = palette.surfaceCanvas,
        surfaceContainerLow = palette.surfaceSpec,
        surfaceContainer = palette.surfaceSpec,
        surfaceContainerHigh = palette.surfaceFloating,
        surfaceContainerHighest = palette.surfaceFloating,
        outline = palette.borderHairline,
        outlineVariant = palette.borderHairline,
        error = palette.statusError,
        onError = palette.inkInverse,
        errorContainer = palette.statusErrorBg,
        onErrorContainer = palette.statusError,
        inverseSurface = palette.inkPrimary,
        inverseOnSurface = palette.surfaceCanvas,
      )
    } else {
      lightColorScheme(
        primary = palette.accent,
        onPrimary = palette.accentContent,
        primaryContainer = palette.surfaceSpec,
        onPrimaryContainer = palette.inkPrimary,
        secondary = palette.headerBg,
        onSecondary = palette.headerContent,
        secondaryContainer = palette.surfaceSpec,
        onSecondaryContainer = palette.inkPrimary,
        tertiary = palette.brandRed,
        onTertiary = palette.inkInverse,
        background = palette.surfaceCanvas,
        onBackground = palette.inkPrimary,
        surface = palette.surfaceCanvas,
        onSurface = palette.inkPrimary,
        surfaceVariant = palette.surfaceSpec,
        onSurfaceVariant = palette.inkSecondary,
        surfaceContainerLowest = palette.surfaceCanvas,
        surfaceContainerLow = palette.surfaceCanvas,
        surfaceContainer = palette.surfaceSpec,
        surfaceContainerHigh = palette.surfaceFloating,
        surfaceContainerHighest = palette.surfaceSpec,
        outline = palette.borderHairline,
        outlineVariant = palette.borderHairline,
        error = palette.statusError,
        onError = palette.inkInverse,
        errorContainer = palette.statusErrorBg,
        onErrorContainer = palette.statusError,
        inverseSurface = palette.surfaceTicker,
        inverseOnSurface = palette.inkInverse,
      )
    }
  }

  CompositionLocalProvider(
    LocalCharmeraPalette provides palette,
    LocalCharmeraTypography provides typeTokens,
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = materialTypography,
      shapes = CharmeraMaterialShapes,
      content = content,
    )
  }
}
