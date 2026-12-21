plugins {
  alias(libs.plugins.kotlin.multiplatform)
  alias(libs.plugins.kotlin.serialization)
}

kotlin {
  jvmToolchain(17)

  // Active target for Android v1.0 & fast JVM tests.
  // Add iosArm64(), iosSimulatorArm64(), and wasmJs() here when iOS/Web begin —
  // all code in commonMain is already compiler-verified multiplatform.
  jvm()

  sourceSets {
    commonMain.dependencies {
      implementation(libs.kotlinx.datetime)
      implementation(libs.kotlinx.serialization.json)
    }

    commonTest.dependencies {
      implementation(kotlin("test"))
    }
  }
}
