package com.charmera.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Enforces SECURITY.md §1, §2 & §3:
 * - Camera volume is strictly read-only during sync.
 * - Offline-first / zero telemetry: never declare INTERNET ([MergedManifestTest] covers what libraries add).
 * - Least-privilege storage: never declare broad MANAGE_EXTERNAL_STORAGE.
 */
class SecurityGuardrailTest {

  private fun findRepoRoot(): File {
    var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
    repeat(6) {
      if (File(dir, "apps/android/app/src/main/AndroidManifest.xml").exists()) return dir
      dir = dir.parentFile ?: return@repeat
    }
    error("Could not locate monorepo root")
  }

  @Test
  fun manifestEnforcesOfflineFirstAndLeastPrivilege() {
    val manifest = File(findRepoRoot(), "apps/android/app/src/main/AndroidManifest.xml").readText()
    assertTrue("Manifest should declare an <application> block", manifest.contains("<application"))
    assertFalse("SECURITY.md §2 violation: android.permission.INTERNET is forbidden", manifest.contains("android.permission.INTERNET"))
    assertFalse("SECURITY.md §3 violation: MANAGE_EXTERNAL_STORAGE is forbidden", manifest.contains("MANAGE_EXTERNAL_STORAGE"))
  }

  @Test
  fun sharedCoreCommonMainHasZeroJvmOrAndroidImports() {
    val commonMain = File(findRepoRoot(), "packages/charmera-core/src/commonMain")
    assertTrue("Expected packages/charmera-core/src/commonMain to exist", commonMain.exists())

    val violations = mutableListOf<String>()
    commonMain.walkTopDown()
      .filter { it.isFile && it.extension == "kt" }
      .forEach { file ->
        file.readLines().forEachIndexed { idx, line ->
          val trimmed = line.trim()
          if (trimmed.startsWith("import java.") || trimmed.startsWith("import android.")) {
            violations += "${file.name}:${idx + 1}: $trimmed"
          }
        }
      }

    assertTrue(
      "packages/charmera-core commonMain must remain 100% platform-agnostic:\n${violations.joinToString("\n")}",
      violations.isEmpty(),
    )
  }

  @Test
  fun oneWaySyncEngineNeverDeletesCameraOrPhoneMedia() {
    val engine = File(
      findRepoRoot(),
      "apps/android/app/src/main/kotlin/com/charmera/app/data/sync/OneWaySyncEngine.kt",
    ).readText()

    assertFalse("SECURITY.md §1 violation: OneWaySyncEngine must never call contentResolver.delete", engine.contains("contentResolver.delete"))
    assertFalse("SECURITY.md §1 violation: OneWaySyncEngine must never call .delete(", engine.contains(".delete("))
  }

  @Test
  fun releaseBuildEnablesR8AndNeverHardcodesSigningSecrets() {
    val buildGradle = File(findRepoRoot(), "apps/android/app/build.gradle.kts").readText()
    assertTrue("Release build must enable R8 minification", buildGradle.contains("isMinifyEnabled = true"))
    assertTrue("Release build must enable resource shrinking", buildGradle.contains("isShrinkResources = true"))
    assertTrue(
      "Release signing must read keystore path from env var",
      buildGradle.contains("environmentVariable(\"CHARMERA_KEYSTORE_PATH\")") ||
        buildGradle.contains("System.getenv(\"CHARMERA_KEYSTORE_PATH\")"),
    )
    assertFalse("Never hardcode .jks or .keystore literal paths in build.gradle.kts", buildGradle.contains(".jks\"") || buildGradle.contains(".keystore\""))
  }

  @Test
  fun usbMassStorageDriverProtectsMbrAndSyncRemainsReadOnly() {
    val blockDevice = File(
      findRepoRoot(),
      "apps/android/app/src/main/kotlin/com/charmera/app/data/usb/UsbMassStorageBlockDevice.kt",
    ).readText()
    val blockInterface = File(
      findRepoRoot(),
      "packages/charmera-core/src/commonMain/kotlin/com/charmera/core/fat32/ReadOnlyBlockDevice.kt",
    ).readText()
    val syncEngine = File(
      findRepoRoot(),
      "apps/android/app/src/main/kotlin/com/charmera/app/data/sync/OneWaySyncEngine.kt",
    ).readText()
    val exFatReader = File(
      findRepoRoot(),
      "packages/charmera-core/src/commonMain/kotlin/com/charmera/core/exfat/ExFatFileSystem.kt",
    ).readText()

    assertFalse("SECURITY.md §1 violation: the exFAT reader must never write", exFatReader.contains("WritableBlockDevice") || exFatReader.contains("writeBlocks"))
    assertFalse("SECURITY.md §1 violation: SCSI WRITE(16) 0x8A forbidden", blockDevice.contains("0x8A") || blockDevice.contains("0x8a"))
    assertFalse("SECURITY.md §1 violation: SCSI FORMAT UNIT 0x04 forbidden", blockDevice.contains("SCSI_OP_FORMAT_UNIT"))
    assertTrue("SECURITY.md §1: USB block device must reject LBA 0 (MBR) writes", blockDevice.contains("if (startLba <= 0L)"))
    assertFalse("SECURITY.md §1 violation: ReadOnlyBlockDevice must never expose write()", blockInterface.contains("fun write"))
    assertFalse("SECURITY.md §1 violation: OneWaySyncEngine must never call deleteFile", syncEngine.contains("deleteFile"))
    assertFalse("SECURITY.md §1 violation: OneWaySyncEngine must never call executeSyncedCleanup", syncEngine.contains("executeSyncedCleanup"))
  }
}
