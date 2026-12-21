package com.charmera.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Enforces SECURITY.md §2 & §3:
 * - Offline-first / zero telemetry: never declare INTERNET or ACCESS_NETWORK_STATE.
 * - Least-privilege storage: never declare broad MANAGE_EXTERNAL_STORAGE.
 */
class SecurityGuardrailTest {

  private fun findManifest(): File {
    var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
    repeat(6) {
      val candidate = File(dir, "apps/android/app/src/main/AndroidManifest.xml")
      if (candidate.exists()) return candidate
      dir = dir.parentFile ?: return@repeat
    }
    error("Could not locate AndroidManifest.xml")
  }

  @Test
  fun manifestEnforcesOfflineFirstAndLeastPrivilege() {
    val manifest = findManifest().readText()
    assertTrue("Manifest should declare an <application> block", manifest.contains("<application"))
    assertFalse("SECURITY.md §2 violation: android.permission.INTERNET is forbidden", manifest.contains("android.permission.INTERNET"))
    assertFalse("SECURITY.md §2 violation: ACCESS_NETWORK_STATE is forbidden", manifest.contains("ACCESS_NETWORK_STATE"))
    assertFalse("SECURITY.md §3 violation: MANAGE_EXTERNAL_STORAGE is forbidden", manifest.contains("MANAGE_EXTERNAL_STORAGE"))
  }
}
