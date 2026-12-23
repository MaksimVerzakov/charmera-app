package com.charmera.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.charmera.app.R

val BarlowFontFamily: FontFamily = FontFamily(
  Font(R.font.barlow_regular, FontWeight.Normal),
  Font(R.font.barlow_medium, FontWeight.Medium),
  Font(R.font.barlow_bold, FontWeight.Bold),
)

/**
 * Pure-JVM readable token specs mirroring `packages/design-tokens/tokens.json`.
 */
data class TypeScaleSpec(
  val family: String,
  val weight: Int,
  val sizeSp: Int,
  val lineHeightSp: Int,
  val letterSpacingEm: Double,
)

object CharmeraTypeSpecs {
  val Display = TypeScaleSpec("primary", 700, 32, 36, -0.02)
  val Headline = TypeScaleSpec("primary", 700, 24, 28, -0.02)
  val Title = TypeScaleSpec("primary", 700, 18, 24, -0.01)
  val Body = TypeScaleSpec("primary", 500, 15, 22, 0.0)
  val Label = TypeScaleSpec("primary", 700, 13, 16, 0.02)
  val MonoMeta = TypeScaleSpec("mono", 500, 11, 15, 0.04)
}

@Immutable
data class CharmeraTypographyTokens(
  val display: TextStyle,
  val headline: TextStyle,
  val title: TextStyle,
  val body: TextStyle,
  val label: TextStyle,
  val monoMeta: TextStyle,
)

private fun TypeScaleSpec.toTextStyle(fontFamily: FontFamily): TextStyle = TextStyle(
  fontFamily = fontFamily,
  fontWeight = FontWeight(weight),
  fontSize = sizeSp.sp,
  lineHeight = lineHeightSp.sp,
  letterSpacing = letterSpacingEm.em,
  fontFeatureSettings = if (family == "mono") "tnum" else null,
)

fun createCharmeraTypographyTokens(
  primaryFamily: FontFamily = BarlowFontFamily,
  monoFamily: FontFamily = FontFamily.Monospace,
): CharmeraTypographyTokens = CharmeraTypographyTokens(
  display = CharmeraTypeSpecs.Display.toTextStyle(primaryFamily),
  headline = CharmeraTypeSpecs.Headline.toTextStyle(primaryFamily),
  title = CharmeraTypeSpecs.Title.toTextStyle(primaryFamily),
  body = CharmeraTypeSpecs.Body.toTextStyle(primaryFamily),
  label = CharmeraTypeSpecs.Label.toTextStyle(primaryFamily),
  monoMeta = CharmeraTypeSpecs.MonoMeta.toTextStyle(monoFamily),
)

fun CharmeraTypographyTokens.toMaterial3Typography(): Typography = Typography(
  displayLarge = display,
  displayMedium = display,
  displaySmall = display,
  headlineLarge = headline,
  headlineMedium = headline,
  headlineSmall = title,
  titleLarge = headline,
  titleMedium = title,
  titleSmall = label,
  bodyLarge = body,
  bodyMedium = body,
  bodySmall = monoMeta,
  labelLarge = label,
  labelMedium = label,
  labelSmall = monoMeta,
)
