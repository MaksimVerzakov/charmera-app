package com.charmera.app

import com.charmera.app.data.assets.Charmera3dAssetSpec
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSeries
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the integrity, WebP format, manifest synchronization, and APK size budget of the
 * pre-rendered 3D Charmera turntable frames and preview thumbnails for all Blind-Box editions.
 */
class Charmera3dAssetsTest {

  private fun findAssetsDir(): File {
    var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
    repeat(6) {
      val candidate = File(dir, "apps/android/app/src/main/assets")
      if (candidate.exists()) return candidate
      val moduleCandidate = File(dir, "src/main/assets")
      if (moduleCandidate.exists()) return moduleCandidate
      dir = dir.parentFile ?: return@repeat
    }
    error("Could not locate Android assets directory from ${System.getProperty("user.dir")}")
  }

  private fun assertValidWebp(file: File) {
    assertTrue("Missing expected WebP asset: ${file.path}", file.isFile)
    val bytes = file.readBytes()
    assertTrue("WebP asset is unexpectedly tiny (${bytes.size} bytes): ${file.path}", bytes.size >= 512)
    val riff = String(bytes, 0, 4, Charsets.US_ASCII)
    val webp = String(bytes, 8, 4, Charsets.US_ASCII)
    assertEquals("Invalid RIFF header in ${file.path}", "RIFF", riff)
    assertEquals("Invalid WEBP FourCC in ${file.path}", "WEBP", webp)
  }

  @Test
  fun manifestMatchesSpecAndAllEditions() {
    val assetsDir = findAssetsDir()
    val manifestFile = File(assetsDir, Charmera3dAssetSpec.MANIFEST_ASSET_PATH)
    assertTrue("Missing 3D turntable manifest at ${manifestFile.path}", manifestFile.isFile)

    val manifest = Json.parseToJsonElement(manifestFile.readText()).jsonObject
    assertEquals(Charmera3dAssetSpec.MANIFEST_VERSION, manifest["version"]!!.jsonPrimitive.int)
    assertEquals(Charmera3dAssetSpec.FRAME_COUNT, manifest["frameCount"]!!.jsonPrimitive.int)
    assertEquals(Charmera3dAssetSpec.DEFAULT_FRAME_INDEX, manifest["defaultFrameIndex"]!!.jsonPrimitive.int)
    assertEquals(Charmera3dAssetSpec.MIN_YAW_DEG.toDouble(), manifest["minYawDeg"]!!.jsonPrimitive.double, 0.001)
    assertEquals(Charmera3dAssetSpec.MAX_YAW_DEG.toDouble(), manifest["maxYawDeg"]!!.jsonPrimitive.double, 0.001)
    assertEquals(Charmera3dAssetSpec.THUMB_YAW_DEG.toDouble(), manifest["thumbYawDeg"]!!.jsonPrimitive.double, 0.001)
    assertEquals(Charmera3dAssetSpec.HERO_WIDTH_PX, manifest["heroWidthPx"]!!.jsonPrimitive.int)
    assertEquals(Charmera3dAssetSpec.HERO_HEIGHT_PX, manifest["heroHeightPx"]!!.jsonPrimitive.int)
    assertEquals(Charmera3dAssetSpec.THUMB_WIDTH_PX, manifest["thumbWidthPx"]!!.jsonPrimitive.int)
    assertEquals(Charmera3dAssetSpec.THUMB_HEIGHT_PX, manifest["thumbHeightPx"]!!.jsonPrimitive.int)

    val manifestEditions = manifest["editions"]!!.jsonArray.map { it.jsonPrimitive.content }
    assertEquals(BlindBoxEdition.entries.map { it.tokenKey }, manifestEditions)
  }

  @Test
  fun everyEditionHasItsFramesAndThumbnailWithinSizeBudget() {
    val assetsDir = findAssetsDir()
    var totalBytes = 0L

    for (edition in BlindBoxEdition.entries) {
      val frames = when (edition.series) {
        CharmeraSeries.FLING_1987 -> 0 until Charmera3dAssetSpec.FRAME_COUNT
        CharmeraSeries.MILLENNIUM -> Charmera3dAssetSpec.DEFAULT_FRAME_INDEX..Charmera3dAssetSpec.DEFAULT_FRAME_INDEX
      }
      for (idx in frames) {
        val frameFile = File(assetsDir, Charmera3dAssetSpec.frameAssetPath(edition, idx))
        assertValidWebp(frameFile)
        totalBytes += frameFile.length()
      }
      val thumbFile = File(assetsDir, Charmera3dAssetSpec.thumbnailAssetPath(edition))
      assertValidWebp(thumbFile)
      totalBytes += thumbFile.length()

      val frontFile = File(assetsDir, Charmera3dAssetSpec.frontAssetPath(edition))
      assertValidWebp(frontFile)
      totalBytes += frontFile.length()
    }

    val maxBudgetBytes = 2_500_000L // Keep total 3D WebP pack comfortably under 2.5 MB
    assertTrue(
      "3D turntable WebP asset bundle ($totalBytes bytes) exceeded budget ($maxBudgetBytes bytes)",
      totalBytes <= maxBudgetBytes,
    )
  }

  @Test
  fun yawToFrameIndexClampsAndCentersDeterministically() {
    assertEquals(0, Charmera3dAssetSpec.frameIndexForYaw(-32f))
    assertEquals(0, Charmera3dAssetSpec.frameIndexForYaw(-90f))
    assertEquals(Charmera3dAssetSpec.DEFAULT_FRAME_INDEX, Charmera3dAssetSpec.frameIndexForYaw(0f))
    assertEquals(Charmera3dAssetSpec.FRAME_COUNT - 1, Charmera3dAssetSpec.frameIndexForYaw(32f))
    assertEquals(Charmera3dAssetSpec.FRAME_COUNT - 1, Charmera3dAssetSpec.frameIndexForYaw(120f))

    assertEquals(-32f, Charmera3dAssetSpec.yawForFrameIndex(0), 0.001f)
    assertEquals(0f, Charmera3dAssetSpec.yawForFrameIndex(Charmera3dAssetSpec.DEFAULT_FRAME_INDEX), 0.001f)
    assertEquals(32f, Charmera3dAssetSpec.yawForFrameIndex(Charmera3dAssetSpec.FRAME_COUNT - 1), 0.001f)
  }
}
