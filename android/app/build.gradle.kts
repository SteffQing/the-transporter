// The one Transporter app: passengers and drivers together.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Push notifications need Firebase's config file, which stays out of git. Without
// it the app builds and works the same, only without push.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

// The backend URL baked into the app. Change android/gradle.properties, pass
// -Ptransporter.apiBaseUrl=https://..., or (for CI-release builds) edit the GitHub
// repository variable TRANSPORTER_API_BASE_URL. Retrofit needs a trailing slash,
// so add one if it's missing.
val mapProvider = providers.gradleProperty("transporter.mapProvider").orElse(providers.environmentVariable("TRANSPORTER_MAP_PROVIDER")).getOrElse("openmap").trim().lowercase()
require(mapProvider == "google" || mapProvider == "openmap") { "transporter.mapProvider must be google or openmap" }
val googleMapsApiKey = providers.gradleProperty("transporter.googleMapsApiKey").getOrElse("").trim()
val placesProvider = providers.gradleProperty("transporter.placesProvider").getOrElse("pelias").trim().lowercase()
val routingProvider = providers.gradleProperty("transporter.routingProvider").getOrElse("ors").trim().lowercase()
require(placesProvider != "google" && routingProvider != "google" || mapProvider == "google") { "Google Places/Routes content must be displayed on Google Maps; set transporter.mapProvider=google" }
require((placesProvider != "google" && routingProvider != "google" && mapProvider != "google") || googleMapsApiKey.isNotEmpty()) { "Google Maps selected or required by a Google data provider: set transporter.googleMapsApiKey" }
require(mapProvider != "google" || googleMapsApiKey.isNotEmpty()) { "Google Maps selected: set -Ptransporter.googleMapsApiKey or switch transporter.mapProvider=openmap" }

val apiBaseUrl = providers.gradleProperty("transporter.apiBaseUrl").get().trim().let {
    if (it.endsWith("/")) it else "$it/"
}
require(apiBaseUrl.startsWith("http://") || apiBaseUrl.startsWith("https://")) {
    "transporter.apiBaseUrl must be an http:// or https:// URL, got '$apiBaseUrl'"
}

android {
    namespace = "ng.transporter.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "ng.transporter.app" // change once the name is final; can't change after Play release
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["googleMapsApiKey"] = googleMapsApiKey
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "MAP_PROVIDER", "\"$mapProvider\"")
        buildConfigField("String", "GOOGLE_MAPS_API_KEY", "\"$googleMapsApiKey\"")
        buildConfigField("String", "SENTRY_DSN", "\"${providers.gradleProperty("transporter.sentryDsn").getOrElse("")}\"")
    }

    // Release signing.
    // - A real Play upload key can be supplied with -Ptransporter.releaseKeystore=<path>
    //   plus -Ptransporter.releaseKeystorePassword, -Ptransporter.releaseKeyAlias and
    //   -Ptransporter.releaseKeyPassword.
    // - Without one, release builds are signed with the committed
    //   android/sideload-release.p12 key. Its password is public on purpose: it only signs
    //   the test APKs published on GitHub Releases, so they install on a phone and can
    //   update each other. Play will never accept this key as an upload key.
    val releaseKeystore = providers.gradleProperty("transporter.releaseKeystore").orNull
    signingConfigs {
        create("release") {
            if (releaseKeystore != null) {
                storeFile = file(releaseKeystore)
                storePassword = providers.gradleProperty("transporter.releaseKeystorePassword").orNull
                keyAlias = providers.gradleProperty("transporter.releaseKeyAlias").orNull
                keyPassword = providers.gradleProperty("transporter.releaseKeyPassword").orNull
            } else {
                storeFile = rootProject.file("sideload-release.p12")
                storeType = "PKCS12"
                storePassword = "transporter-sideload"
                keyAlias = "transporter"
                keyPassword = "transporter-sideload"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }
    // One APK per CPU architecture instead of one fat APK: MapLibre's native library
    // is the biggest part of the app, and a phone only needs its own copy. Play's AAB
    // splits the same way automatically; this keeps the sideloaded APKs small too.
    // x86_64 is kept for the emulator (debug/test installs only; no such phones).
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            // Robolectric + Compose UI tests need the merged Android resources.
            isIncludeAndroidResources = true
            all { test ->
                test.maxHeapSize = "1g"
            }
        }
    }
}

dependencies {
    // Compose UI
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    // AndroidX
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore)

    // Hilt
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    // Coroutines + serialization
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.serialization.json)

    // Network
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    // Map + location
    implementation(libs.maplibre)
    implementation(libs.play.services.maps)
    implementation(libs.play.services.location)

    // Passkeys
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)

    // Push notifications
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    // Crash reporting
    implementation(libs.sentry.android)

    // JVM tests (unit, network, ViewModel, Compose UI via Robolectric) — run on CI.
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    // Instrumented smoke tests — run only in the labelled emulator workflow.
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
