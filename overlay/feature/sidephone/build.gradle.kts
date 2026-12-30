plugins {
  id("signal-library")
  alias(libs.plugins.compose.compiler)
}

android {
  namespace = "org.sidephone.ui"

  buildFeatures { compose = true }

  testOptions { unitTests { isIncludeAndroidResources = true } }
}

dependencies {
  platform(libs.androidx.compose.bom).let { bom ->
    api(bom)
    testImplementation(bom)
  }
  api(libs.androidx.compose.material3)
  implementation(libs.androidx.activity.compose)
  // Same lifecycle version as the rest of the project, which Gradle checks against a list of known files.
  implementation(libs.androidx.lifecycle.runtime.compose)

  testImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
}
