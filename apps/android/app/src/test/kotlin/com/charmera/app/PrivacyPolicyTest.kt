package com.charmera.app

import com.charmera.app.ui.settings.PrivacyPolicyText
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class PrivacyPolicyTest {

  private fun findPolicy(): File {
    var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
    repeat(6) {
      val policy = File(dir, "docs/PRIVACY_POLICY.md")
      if (policy.exists()) return policy
      dir = dir.parentFile ?: return@repeat
    }
    error("Could not locate docs/PRIVACY_POLICY.md")
  }

  @Test
  fun inAppPolicyMatchesPublishedPolicy() {
    val published = findPolicy().readLines()
      .map { it.trim() }
      .filter { it.isNotEmpty() && !it.startsWith("# ") && !it.startsWith("<!--") }

    val inApp = listOf(PrivacyPolicyText.EFFECTIVE) +
      PrivacyPolicyText.sections.flatMap { listOf("## ${it.title}") + it.paragraphs }

    assertEquals(published, inApp)
  }
}
