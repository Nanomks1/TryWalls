plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "az.pdr.wallaudition"
    // Compose 1.13 requires compileSdk 37.1 (37 alone means 37.0 and fails
    // checkReleaseAarMetadata) and AGP 9.
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "az.pdr.wallaudition"
        // Android 10+ floor.
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        // Ship only the two app languages; library translations for every
        // locale on earth were a large slice of the old 20MB APK.
        resourceConfigurations += listOf("en", "ar")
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
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            // R8 shrink + obfuscate: without this, Compose/Material3 ship
            // whole and an empty app weighs ~20MB. Signing happens in
            // GitHub Actions with apksigner and repo secrets.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.activity:activity-compose:1.13.1")

    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    // Coil 3.7.0 (2026-12-08), local images only: no network artifact.
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    // Used directly (Dispatchers/withContext/launch); declared explicitly
    // instead of relying on transitive dependencies.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Unit tests only (not packaged into the APK).
    testImplementation("junit:junit:4.13.2")
}
