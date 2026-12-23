package com.charmera.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraColors
import com.charmera.app.ui.theme.CharmeraRadii
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTypeSpecs
import com.charmera.app.ui.theme.TypeScaleSpec
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Enforces DESIGN.md & AGENTS.md §5 (modeled after EP2350-FX-Tool Suites 18–19b):
 * 1. Kotlin theme tokens match `packages/design-tokens/tokens.json` 1:1.
 * 2. Zero raw hex Color(0x...), hardcoded RoundedCornerShape(...), or raw .sp literals outside `ui/theme/`.
 * 3. Every public reusable @Composable in `ui/components/` is documented in `DESIGN.md`.
 */
class DesignSystemGuardrailTest {

  private fun findRepoRoot(): File {
    var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
    repeat(6) {
      if (File(dir, "packages/design-tokens/tokens.json").exists()) {
        return dir
      }
      dir = dir.parentFile ?: return@repeat
    }
    error("Could not locate monorepo root containing packages/design-tokens/tokens.json from ${System.getProperty("user.dir")}")
  }

  private fun parseHexColorToArgb(hex: String): Int {
    val clean = hex.removePrefix("#")
    return when (clean.length) {
      6 -> (0xFF000000L or clean.toLong(16)).toInt()
      8 -> clean.toLong(16).toInt()
      else -> error("Invalid hex color: $hex")
    }
  }

  private fun assertTokenColor(label: String, expectedHex: String, actual: Color) {
    assertEquals(
      "Color token mismatch for $label (expected $expectedHex)",
      parseHexColorToArgb(expectedHex),
      actual.toArgb(),
    )
  }

  private fun loadTokens(): JsonObject {
    val tokensFile = File(findRepoRoot(), "packages/design-tokens/tokens.json")
    return Json.parseToJsonElement(tokensFile.readText()).jsonObject
  }

  @Test
  fun colorsMatchDesignTokensJson() {
    val color = loadTokens()["color"]!!.jsonObject
    val brand = color["brand"]!!.jsonObject
    val surface = color["surface"]!!.jsonObject
    val ink = color["ink"]!!.jsonObject
    val border = color["border"]!!.jsonObject
    val status = color["status"]!!.jsonObject

    assertTokenColor("brand.yellow", brand["yellow"]!!.jsonPrimitive.content, CharmeraColors.BrandYellow)
    assertTokenColor("brand.gold", brand["gold"]!!.jsonPrimitive.content, CharmeraColors.BrandGold)
    assertTokenColor("brand.red", brand["red"]!!.jsonPrimitive.content, CharmeraColors.BrandRed)

    assertTokenColor("surface.canvas", surface["canvas"]!!.jsonPrimitive.content, CharmeraColors.SurfaceCanvas)
    assertTokenColor("surface.spec", surface["spec"]!!.jsonPrimitive.content, CharmeraColors.SurfaceSpec)
    assertTokenColor("surface.ticker", surface["ticker"]!!.jsonPrimitive.content, CharmeraColors.SurfaceTicker)

    assertTokenColor("ink.primary", ink["primary"]!!.jsonPrimitive.content, CharmeraColors.InkPrimary)
    assertTokenColor("ink.secondary", ink["secondary"]!!.jsonPrimitive.content, CharmeraColors.InkSecondary)
    assertTokenColor("ink.inverse", ink["inverse"]!!.jsonPrimitive.content, CharmeraColors.InkInverse)
    assertTokenColor("ink.inverseSecondary", ink["inverseSecondary"]!!.jsonPrimitive.content, CharmeraColors.InkInverseSecondary)

    assertTokenColor("border.hairline", border["hairline"]!!.jsonPrimitive.content, CharmeraColors.BorderHairline)

    assertTokenColor("status.success", status["success"]!!.jsonPrimitive.content, CharmeraColors.StatusSuccess)
    assertTokenColor("status.successBg", status["successBg"]!!.jsonPrimitive.content, CharmeraColors.StatusSuccessBg)
    assertTokenColor("status.warning", status["warning"]!!.jsonPrimitive.content, CharmeraColors.StatusWarning)
    assertTokenColor("status.warningBg", status["warningBg"]!!.jsonPrimitive.content, CharmeraColors.StatusWarningBg)
    assertTokenColor("status.error", status["error"]!!.jsonPrimitive.content, CharmeraColors.StatusError)
    assertTokenColor("status.errorBg", status["errorBg"]!!.jsonPrimitive.content, CharmeraColors.StatusErrorBg)
  }

  @Test
  fun blindBoxEditionsMatchDesignTokensJson() {
    val editionsJson = loadTokens()["color"]!!.jsonObject["editions"]!!.jsonObject
    assertEquals(editionsJson.size, BlindBoxEdition.entries.size)

    for (edition in BlindBoxEdition.entries) {
      val jsonObj = editionsJson[edition.tokenKey]?.jsonObject
        ?: error("BlindBoxEdition.${edition.name} key '${edition.tokenKey}' missing from tokens.json")
      assertEquals(jsonObj["name"]!!.jsonPrimitive.content, edition.displayName)
      assertEquals(jsonObj["isDark"]!!.jsonPrimitive.boolean, edition.isDark)
      assertEquals(jsonObj["followsSystem"]!!.jsonPrimitive.boolean, edition.followsSystem)
      assertTokenColor("editions.${edition.tokenKey}.headerBg", jsonObj["headerBg"]!!.jsonPrimitive.content, edition.headerBg)
      assertTokenColor("editions.${edition.tokenKey}.headerContent", jsonObj["headerContent"]!!.jsonPrimitive.content, edition.headerContent)
      assertTokenColor("editions.${edition.tokenKey}.surfaceCanvas", jsonObj["surfaceCanvas"]!!.jsonPrimitive.content, edition.surfaceCanvas)
      assertTokenColor("editions.${edition.tokenKey}.surfaceSpec", jsonObj["surfaceSpec"]!!.jsonPrimitive.content, edition.surfaceSpec)
      assertTokenColor("editions.${edition.tokenKey}.surfaceFloating", jsonObj["surfaceFloating"]!!.jsonPrimitive.content, edition.surfaceFloating)
      assertTokenColor("editions.${edition.tokenKey}.inkPrimary", jsonObj["inkPrimary"]!!.jsonPrimitive.content, edition.inkPrimary)
      assertTokenColor("editions.${edition.tokenKey}.inkSecondary", jsonObj["inkSecondary"]!!.jsonPrimitive.content, edition.inkSecondary)
      assertTokenColor("editions.${edition.tokenKey}.borderHairline", jsonObj["borderHairline"]!!.jsonPrimitive.content, edition.borderHairline)
      assertTokenColor("editions.${edition.tokenKey}.accent", jsonObj["accent"]!!.jsonPrimitive.content, edition.accent)
      assertTokenColor("editions.${edition.tokenKey}.accentContent", jsonObj["accentContent"]!!.jsonPrimitive.content, edition.accentContent)

      val expectedStripe = jsonObj["stripe"]!!.jsonArray.map { it.jsonPrimitive.content }
      assertEquals("editions.${edition.tokenKey}.stripe size", expectedStripe.size, edition.stripe.size)
      expectedStripe.forEachIndexed { idx, hex ->
        assertTokenColor("editions.${edition.tokenKey}.stripe[$idx]", hex, edition.stripe[idx])
      }
    }
  }

  @Test
  fun allSevenBlindBoxEditionsMeetWcagAaContrast() {
    assertEquals(7, BlindBoxEdition.entries.size)
    for (edition in BlindBoxEdition.entries) {
      val pairs = listOf(
        Triple("header", edition.headerBg, edition.headerContent),
        Triple("inkPrimary on surfaceCanvas", edition.surfaceCanvas, edition.inkPrimary),
        Triple("inkSecondary on surfaceCanvas", edition.surfaceCanvas, edition.inkSecondary),
        Triple("inkPrimary on surfaceSpec", edition.surfaceSpec, edition.inkPrimary),
        Triple("inkSecondary on surfaceSpec", edition.surfaceSpec, edition.inkSecondary),
        Triple("accent", edition.accent, edition.accentContent),
      )
      for ((role, bg, fg) in pairs) {
        val ratio = wcagContrastRatio(bg, fg)
        assertTrue(
          "BlindBoxEdition.${edition.name} (${edition.displayName}) $role contrast ratio %.2f:1 is below WCAG AA 4.5:1".format(ratio),
          ratio >= 4.5,
        )
      }
    }
  }

  @Test
  fun coreSemanticTokenPairsMeetWcagAaContrast() {
    val pairs = listOf(
      Triple("ink.primary on surface.canvas", CharmeraColors.SurfaceCanvas, CharmeraColors.InkPrimary),
      Triple("ink.primary on surface.spec", CharmeraColors.SurfaceSpec, CharmeraColors.InkPrimary),
      Triple("ink.secondary on surface.canvas", CharmeraColors.SurfaceCanvas, CharmeraColors.InkSecondary),
      Triple("ink.secondary on surface.spec", CharmeraColors.SurfaceSpec, CharmeraColors.InkSecondary),
      Triple("ink.inverse on surface.ticker", CharmeraColors.SurfaceTicker, CharmeraColors.InkInverse),
      Triple("ink.inverseSecondary on surface.ticker", CharmeraColors.SurfaceTicker, CharmeraColors.InkInverseSecondary),
      Triple("status.error on surface.canvas", CharmeraColors.SurfaceCanvas, CharmeraColors.StatusError),
      Triple("status.error on surface.spec", CharmeraColors.SurfaceSpec, CharmeraColors.StatusError),
      Triple("status.error on status.errorBg", CharmeraColors.StatusErrorBg, CharmeraColors.StatusError),
      Triple("status.success on surface.canvas", CharmeraColors.SurfaceCanvas, CharmeraColors.StatusSuccess),
      Triple("status.success on surface.spec", CharmeraColors.SurfaceSpec, CharmeraColors.StatusSuccess),
      Triple("status.success on status.successBg", CharmeraColors.StatusSuccessBg, CharmeraColors.StatusSuccess),
    )
    for ((label, bg, fg) in pairs) {
      val ratio = wcagContrastRatio(bg, fg)
      assertTrue(
        "$label contrast ratio %.2f:1 is below WCAG AA 4.5:1".format(ratio),
        ratio >= 4.5,
      )
    }
  }

  private fun wcagContrastRatio(bg: Color, fg: Color): Double {
    val l1 = relativeLuminance(bg)
    val l2 = relativeLuminance(fg)
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)
  }

  private fun relativeLuminance(color: Color): Double {
    fun linearize(channel: Float): Double {
      val c = channel.toDouble()
      return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linearize(color.red) +
      0.7152 * linearize(color.green) +
      0.0722 * linearize(color.blue)
  }

  @Test
  fun typographySpacingRadiiAndBordersMatchDesignTokensJson() {
    val tokens = loadTokens()
    val scale = tokens["typography"]!!.jsonObject["scale"]!!.jsonObject

    fun assertTypeSpec(key: String, actual: TypeScaleSpec) {
      val expected = scale[key]!!.jsonObject
      assertEquals("typography.$key.family", expected["family"]!!.jsonPrimitive.content, actual.family)
      assertEquals("typography.$key.weight", expected["weight"]!!.jsonPrimitive.int, actual.weight)
      assertEquals("typography.$key.sizeSp", expected["sizeSp"]!!.jsonPrimitive.int, actual.sizeSp)
      assertEquals("typography.$key.lineHeightSp", expected["lineHeightSp"]!!.jsonPrimitive.int, actual.lineHeightSp)
      assertEquals("typography.$key.letterSpacingEm", expected["letterSpacingEm"]!!.jsonPrimitive.double, actual.letterSpacingEm, 0.0001)
    }

    assertTypeSpec("display", CharmeraTypeSpecs.Display)
    assertTypeSpec("headline", CharmeraTypeSpecs.Headline)
    assertTypeSpec("title", CharmeraTypeSpecs.Title)
    assertTypeSpec("body", CharmeraTypeSpecs.Body)
    assertTypeSpec("label", CharmeraTypeSpecs.Label)
    assertTypeSpec("monoMeta", CharmeraTypeSpecs.MonoMeta)

    val spacing = tokens["spacingDp"]!!.jsonObject
    assertEquals(spacing["xs"]!!.jsonPrimitive.int.toFloat(), CharmeraSpacing.Xs.value, 0.001f)
    assertEquals(spacing["sm"]!!.jsonPrimitive.int.toFloat(), CharmeraSpacing.Sm.value, 0.001f)
    assertEquals(spacing["md"]!!.jsonPrimitive.int.toFloat(), CharmeraSpacing.Md.value, 0.001f)
    assertEquals(spacing["lg"]!!.jsonPrimitive.int.toFloat(), CharmeraSpacing.Lg.value, 0.001f)
    assertEquals(spacing["xl"]!!.jsonPrimitive.int.toFloat(), CharmeraSpacing.Xl.value, 0.001f)
    assertEquals(spacing["xxl"]!!.jsonPrimitive.int.toFloat(), CharmeraSpacing.Xxl.value, 0.001f)

    val radii = tokens["radiusDp"]!!.jsonObject
    assertEquals(radii["xs"]!!.jsonPrimitive.int.toFloat(), CharmeraRadii.Xs.value, 0.001f)
    assertEquals(radii["sm"]!!.jsonPrimitive.int.toFloat(), CharmeraRadii.Sm.value, 0.001f)
    assertEquals(radii["input"]!!.jsonPrimitive.int.toFloat(), CharmeraRadii.Input.value, 0.001f)
    assertEquals(radii["card"]!!.jsonPrimitive.int.toFloat(), CharmeraRadii.Card.value, 0.001f)
    assertEquals(radii["panel"]!!.jsonPrimitive.int.toFloat(), CharmeraRadii.Panel.value, 0.001f)
    assertEquals(radii["pill"]!!.jsonPrimitive.int.toFloat(), CharmeraRadii.Pill.value, 0.001f)
    assertEquals(radii["full"]!!.jsonPrimitive.int.toFloat(), CharmeraRadii.Full.value, 0.001f)

    val borders = tokens["borderWidthDp"]!!.jsonObject
    assertEquals(borders["hairline"]!!.jsonPrimitive.int.toFloat(), CharmeraBorders.Hairline.value, 0.001f)
    assertEquals(borders["emphasis"]!!.jsonPrimitive.int.toFloat(), CharmeraBorders.Emphasis.value, 0.001f)
  }

  @Test
  fun forbidRawColorsHardcodedRadiiAndRawSpOutsideThemePackage() {
    val srcDir = File(findRepoRoot(), "apps/android/app/src/main/kotlin")
    val violations = mutableListOf<String>()

    val rawColorRegex = Regex("""Color\s*\(\s*0x[0-9A-Fa-f]+""")
    val rawShapeRegex = Regex("""RoundedCornerShape\s*\(""")
    val rawSpRegex = Regex("""\b\d+(\.\d+)?\.sp\b""")

    srcDir.walkTopDown()
      .filter { it.isFile && it.extension == "kt" }
      .filterNot { it.invariantSeparatorsPath.contains("/ui/theme/") }
      .forEach { file ->
        val relPath = file.relativeTo(srcDir).invariantSeparatorsPath
        file.readLines().forEachIndexed { idx, line ->
          val trimmed = line.trim()
          if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
          if (rawColorRegex.containsMatchIn(trimmed)) {
            violations += "$relPath:${idx + 1}: raw Color(0x...) literal forbidden outside ui/theme/"
          }
          if (rawShapeRegex.containsMatchIn(trimmed)) {
            violations += "$relPath:${idx + 1}: hardcoded RoundedCornerShape(...) forbidden; use CharmeraShapes.*"
          }
          if (rawSpRegex.containsMatchIn(trimmed)) {
            violations += "$relPath:${idx + 1}: raw .sp font size forbidden; use CharmeraTheme.type.*"
          }
        }
      }

    assertTrue(
      "Design-system violations found:\n${violations.joinToString("\n")}",
      violations.isEmpty(),
    )
  }

  @Test
  fun everyReusableComponentIsDocumentedInDesignMd() {
    val repoRoot = findRepoRoot()
    val designMd = File(repoRoot, "DESIGN.md").readText()
    val componentsDir = File(repoRoot, "apps/android/app/src/main/kotlin/com/charmera/app/ui/components")
    assertTrue("Expected ui/components directory to exist", componentsDir.exists())

    val composableDecl = Regex("""@Composable\s+fun\s+([A-Z][A-Za-z0-9_]*)\s*\(""")
    val undocumented = mutableListOf<String>()
    var foundCount = 0

    componentsDir.walkTopDown()
      .filter { it.isFile && it.extension == "kt" }
      .forEach { file ->
        val text = file.readText()
        composableDecl.findAll(text).forEach { match ->
          val componentName = match.groupValues[1]
          foundCount++
          if (!designMd.contains("`$componentName`")) {
            undocumented += "$componentName (in ${file.name}) is missing from DESIGN.md"
          }
        }
      }

    assertTrue("Expected at least 6 registered UI components, found $foundCount", foundCount >= 6)
    assertTrue(
      "Undocumented reusable UI components:\n${undocumented.joinToString("\n")}",
      undocumented.isEmpty(),
    )
  }
}
