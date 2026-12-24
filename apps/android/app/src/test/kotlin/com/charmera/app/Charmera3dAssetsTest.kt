package com.charmera.app

import com.charmera.app.data.assets.Charmera3dAssetSpec
import com.charmera.app.ui.theme.BlindBoxEdition
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the integrity, WebP format, and APK size budget of the pre-rendered 3D Charmera pictures
 * for all Blind-Box editions.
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
  fun everyEditionHasItsPicturesWithinSizeBudget() {
    val assetsDir = findAssetsDir()
    var totalBytes = 0L

    for (edition in BlindBoxEdition.entries) {
      val heroFile = File(assetsDir, Charmera3dAssetSpec.heroAssetPath(edition))
      assertValidWebp(heroFile)
      totalBytes += heroFile.length()

      val thumbFile = File(assetsDir, Charmera3dAssetSpec.thumbnailAssetPath(edition))
      assertValidWebp(thumbFile)
      totalBytes += thumbFile.length()

      val frontFile = File(assetsDir, Charmera3dAssetSpec.frontAssetPath(edition))
      assertValidWebp(frontFile)
      totalBytes += frontFile.length()
    }

    val maxBudgetBytes = 750_000L // Keep total 3D WebP pack comfortably under 0.75 MB
    assertTrue(
      "3D WebP asset bundle ($totalBytes bytes) exceeded budget ($maxBudgetBytes bytes)",
      totalBytes <= maxBudgetBytes,
    )
  }
}
