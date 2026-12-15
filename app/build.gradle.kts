import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    // LOCKED IN: Permanent public package ID for Onyx v1.0.0+ releases
    applicationId = "io.github.groversam.onyx"
    minSdk = 24
    targetSdk = 36
    versionCode = 5
    versionName = "1.3.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    val osApiKeyName = listOf("OPENSUBTITLES", "API", "KEY").joinToString("_")
    val osBaseUrlName = listOf("OPENSUBTITLES", "BASE", "URL").joinToString("_")

    val openSubtitlesApiKey = run {
      val fromEnv = System.getenv(osApiKeyName)?.trim().orEmpty()
      val fromProp = (project.findProperty(osApiKeyName) as? String)?.trim().orEmpty()
      if (fromEnv.isNotEmpty()) {
        fromEnv
      } else if (fromProp.isNotEmpty()) {
        fromProp
      } else {
        val fromLocalProps = rootProject.file("local.properties").takeIf { it.isFile }?.let { propsFile ->
          Properties().apply {
            propsFile.inputStream().use { load(it) }
          }.getProperty(osApiKeyName)?.trim().orEmpty()
        }.orEmpty()
        if (fromLocalProps.isNotEmpty()) {
          fromLocalProps
        } else {
          rootProject.file(".env").takeIf { it.isFile }?.let { envFile ->
            Properties().apply {
              envFile.inputStream().use { load(it) }
            }.getProperty(osApiKeyName)?.trim()
              ?.removeSurrounding("\"")
              ?.removeSurrounding("'")
              .orEmpty()
          }.orEmpty()
        }
      }
    }
    val escapedOpenSubtitlesApiKey = openSubtitlesApiKey
      .replace("\r", "")
      .replace("\n", "")
      .trim()
      .filter { it >= ' ' && it != '\u007F' }
      .replace("\\", "\\\\")
      .replace("\"", "\\\"")
    buildConfigField("String", osApiKeyName, "\"$escapedOpenSubtitlesApiKey\"")

    val openSubtitlesBaseUrl = run {
      val fromEnv = System.getenv(osBaseUrlName)?.trim().orEmpty()
      if (fromEnv.isNotEmpty()) {
        fromEnv
      } else {
        val fromLocalProps = rootProject.file("local.properties").takeIf { it.isFile }?.let { propsFile ->
          Properties().apply {
            propsFile.inputStream().use { load(it) }
          }.getProperty(osBaseUrlName)?.trim().orEmpty()
        }.orEmpty()
        if (fromLocalProps.isNotEmpty()) {
          fromLocalProps
        } else {
          rootProject.file(".env").takeIf { it.isFile }?.let { envFile ->
            Properties().apply {
              envFile.inputStream().use { load(it) }
            }.getProperty(osBaseUrlName)?.trim()
              ?.removeSurrounding("\"")
              ?.removeSurrounding("'")
              .orEmpty()
          }.orEmpty()
        }
      }
    }
    val resolvedOpenSubtitlesBaseUrl = openSubtitlesBaseUrl
      .replace("\r", "")
      .replace("\n", "")
      .trim()
      .filter { it >= ' ' && it != '\u007F' }
      .trimEnd('/')
      .ifEmpty { "https://api.opensubtitles.com/api/v1" }
    val escapedOpenSubtitlesBaseUrl = resolvedOpenSubtitlesBaseUrl
      .replace("\\", "\\\\")
      .replace("\"", "\\\"")
    buildConfigField("String", osBaseUrlName, "\"$escapedOpenSubtitlesBaseUrl\"")

    // TMDB v3 API key.
    // This is TMDB's public client identifier for direct client requests: it is NOT a secret
    // and NOT a Bearer read-access token. It may appear in an APK or in network traffic.
    // It is still never hardcoded in source: configure TMDB_API_KEY via the environment,
    // a Gradle property, local.properties or .env. When unset, metadata lookups stay disabled
    // and the app works normally.
    val tmdbApiKeyName = listOf("TMDB", "API", "KEY").joinToString("_")
    val tmdbApiKey = run {
      val fromEnv = System.getenv(tmdbApiKeyName)?.trim().orEmpty()
      val fromProp = (project.findProperty(tmdbApiKeyName) as? String)?.trim().orEmpty()
      if (fromEnv.isNotEmpty()) {
        fromEnv
      } else if (fromProp.isNotEmpty()) {
        fromProp
      } else {
        val fromLocalProps = rootProject.file("local.properties").takeIf { it.isFile }?.let { propsFile ->
          Properties().apply {
            propsFile.inputStream().use { load(it) }
          }.getProperty(tmdbApiKeyName)?.trim().orEmpty()
        }.orEmpty()
        if (fromLocalProps.isNotEmpty()) {
          fromLocalProps
        } else {
          rootProject.file(".env").takeIf { it.isFile }?.let { envFile ->
            Properties().apply {
              envFile.inputStream().use { load(it) }
            }.getProperty(tmdbApiKeyName)?.trim()
              ?.removeSurrounding("\"")
              ?.removeSurrounding("'")
              .orEmpty()
          }.orEmpty()
        }
      }
    }
    val escapedTmdbApiKey = tmdbApiKey
      .replace("\r", "")
      .replace("\n", "")
      .trim()
      .filter { it >= ' ' && it != '\u007F' }
      .replace("\\", "\\\\")
      .replace("\"", "\\\"")
    buildConfigField("String", tmdbApiKeyName, "\"$escapedTmdbApiKey\"")
  }

  signingConfigs {
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  splits {
    abi {
      isEnable = true
      reset()
      include("arm64-v8a", "armeabi-v7a")
      isUniversalApk = true
    }
  }
}

secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
  ignoreList.add(listOf("OPENSUBTITLES", "API", "KEY").joinToString("_"))
  ignoreList.add(listOf("OPENSUBTITLES", "BASE", "URL").joinToString("_"))
  ignoreList.add(listOf("TMDB", "API", "KEY").joinToString("_"))
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.exoplayer.hls)
  implementation(libs.androidx.media3.exoplayer.dash)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.common)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.media3.effect)
  implementation("androidx.media3:media3-inspector-frame:1.11.1")
  implementation("io.github.anilbeesetti:nextlib-media3ext:1.11.1-0.17.0")
  implementation("dev.chrisbanes.haze:haze:1.5.4")
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
}



