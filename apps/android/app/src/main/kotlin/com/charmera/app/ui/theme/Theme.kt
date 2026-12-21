package com.charmera.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class CharmeraPalette(
  val edition: BlindBoxEdition = BlindBoxEdition.FLING_1987,
  val brandYellow: Color = CharmeraColors.BrandYellow,
  val brandGold: Color = CharmeraColors.BrandGold,
  val brandRed: Color = CharmeraColors.BrandRed,
  val headerBg: Color = edition.headerBg,
  val headerContent: Color = edition.headerContent,
  val surfaceCanvas: Color = CharmeraColors.SurfaceCanvas,
  val surfaceSpec: Color = CharmeraColors.SurfaceSpec,
  val surfaceTicker: Color = CharmeraColors.SurfaceTicker,
  val inkPrimary: Color = CharmeraColors.InkPrimary,
  val inkSecondary: Color = CharmeraColors.InkSecondary,
  val inkInverse: Color = CharmeraColors.InkInverse,
  val borderHairline: Color = CharmeraColors.BorderHairline,
  val statusSuccess: Color = CharmeraColors.StatusSuccess,
  val statusSuccessBg: Color = CharmeraColors.StatusSuccessBg,
  val statusWarning: Color = CharmeraColors.StatusWarning,
  val statusWarningBg: Color = CharmeraColors.StatusWarningBg,
  val statusError: Color = CharmeraColors.StatusError,
  val statusErrorBg: Color = CharmeraColors.StatusErrorBg,
)

private val LocalCharmeraPalette = staticCompositionLocalOf { CharmeraPalette() }
private val LocalCharmeraTypography = staticCompositionLocalOf { createCharmeraTypographyTokens() }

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

@Composable
fun CharmeraTheme(
  edition: BlindBoxEdition = BlindBoxEdition.FLING_1987,
  content: @Composable () -> Unit,
) {
  val palette = remember(edition) { CharmeraPalette(edition = edition) }
  val typeTokens = remember { createCharmeraTypographyTokens() }
  val materialTypography = remember(typeTokens) { typeTokens.toMaterial3Typography() }

  val colorScheme = remember(palette) {
    lightColorScheme(
      primary = palette.inkPrimary,
      onPrimary = palette.inkInverse,
      secondary = palette.brandYellow,
      onSecondary = palette.inkPrimary,
      tertiary = palette.brandRed,
      onTertiary = palette.inkInverse,
      background = palette.surfaceCanvas,
      onBackground = palette.inkPrimary,
      surface = palette.surfaceCanvas,
      onSurface = palette.inkPrimary,
      surfaceVariant = palette.surfaceSpec,
      onSurfaceVariant = palette.inkSecondary,
      outline = palette.borderHairline,
      error = palette.statusError,
      onError = palette.inkInverse,
    )
  }

  CompositionLocalProvider(
    LocalCharmeraPalette provides palette,
    LocalCharmeraTypography provides typeTokens,
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = materialTypography,
      content = content,
    )
  }
}
