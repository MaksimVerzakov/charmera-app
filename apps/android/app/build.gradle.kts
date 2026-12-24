import java.io.File

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

/**
 * Resolves deterministic SemVer version metadata from (in priority order):
 * 1. Explicit Gradle properties (`-PcharmeraVersionName=1.0.0`, `-PcharmeraVersionCode=1000000`)
 * 2. Latest `vX.Y.Z` Git tag in the repository
 * 3. Safe local fallback (`0.8.0` -> `versionCode = 8000`)
 */
fun resolveSemVerFromGit(): Pair<String, Int> {
  val propName = providers.gradleProperty("charmeraVersionName").orNull?.trim()?.removePrefix("v")
  val propCode = providers.gradleProperty("charmeraVersionCode").orNull?.trim()?.toIntOrNull()

  val gitTag = runCatching {
    val execResult = providers.exec {
      workingDir = rootProject.projectDir
      commandLine("git", "describe", "--tags", "--abbrev=0", "--match", "v[0-9]*.[0-9]*.[0-9]*")
      isIgnoreExitValue = true
    }
    val output = execResult.standardOutput.asText.orNull?.trim().orEmpty()
    if (execResult.result.get().exitValue == 0 && output.startsWith("v")) output.removePrefix("v") else null
  }.getOrNull()

  val resolvedName = propName?.takeIf { it.isNotEmpty() } ?: gitTag ?: "0.8.0"
  val parts = resolvedName.substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
  val derivedCode = if (parts.size >= 3) {
    (parts[0] * 1_000_000) + (parts[1] * 1_000) + parts[2]
  } else {
    8_000
  }
  val resolvedCode = (propCode ?: derivedCode).coerceAtLeast(1)
  return resolvedName to resolvedCode
}

val (resolvedVersionName, resolvedVersionCode) = resolveSemVerFromGit()

val releaseKeystorePath = providers.environmentVariable("CHARMERA_KEYSTORE_PATH").orNull?.takeIf { it.isNotBlank() }
val releaseKeystorePassword = providers.environmentVariable("CHARMERA_KEYSTORE_PASSWORD").orNull?.takeIf { it.isNotBlank() }
val releaseKeyAlias = providers.environmentVariable("CHARMERA_KEY_ALIAS").orNull?.takeIf { it.isNotBlank() }
val releaseKeyPassword = providers.environmentVariable("CHARMERA_KEY_PASSWORD").orNull?.takeIf { it.isNotBlank() }
val hasReleaseSigningEnv = releaseKeystorePath != null &&
  File(releaseKeystorePath).exists() &&
  releaseKeystorePassword != null &&
  releaseKeyAlias != null &&
  releaseKeyPassword != null

android {
  namespace = "com.charmera.app"
  compileSdk {
    version = release(37) { minorApiLevel = 1 }
  }
  defaultConfig {
    // Permanent once the app exists in Play Console. The code keeps its own namespace above.
    applicationId = "com.xamvz.photosync"
    minSdk = 29
    targetSdk = 36
    versionCode = resolvedVersionCode
    versionName = resolvedVersionName
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    // Each e2e test starts like a new install
    testInstrumentationRunnerArguments["clearPackageData"] = "true"
  }

  signingConfigs {
    if (hasReleaseSigningEnv) {
      create("release") {
        storeFile = File(releaseKeystorePath!!)
        storePassword = releaseKeystorePassword
        keyAlias = releaseKeyAlias
        keyPassword = releaseKeyPassword
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro",
      )
      if (hasReleaseSigningEnv) {
        signingConfig = signingConfigs.getByName("release")
      }
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
    }
    execution = "ANDROIDX_TEST_ORCHESTRATOR"
    managedDevices {
      localDevices {
        // Gradle downloads and starts this emulator for ./gradlew e2ePhoneDebugAndroidTest
        create("e2ePhone") {
          device = "Pixel 6"
          apiLevel = 36
          systemImageSource = "google"
        }
      }
    }
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Shared Kotlin Multiplatform core
  implementation(project(":charmera-core"))
  implementation(libs.kotlinx.datetime)

  // Core Android
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose & Material 3
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  debugImplementation(libs.androidx.compose.ui.tooling)

  // Serialization
  implementation(libs.kotlinx.serialization.json)

  // Unit tests
  testImplementation(libs.junit)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.kotlinx.serialization.json)

  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
  androidTestImplementation(libs.androidx.test.uiautomator)
  androidTestUtil(libs.androidx.test.orchestrator)
}
