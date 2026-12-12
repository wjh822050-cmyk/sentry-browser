plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.sentrybrowser"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "org.sentrybrowser"
        minSdk = 27
        targetSdk = 35
        versionCode = 10
        versionName = "0.4.6"

        // This APK is built for the user's ARM64 Android phone. Excluding
        // emulator-only x86 and unused 32-bit native payloads keeps downloads
        // and installed storage substantially smaller.
        ndk {
            abiFilters += setOf("arm64-v8a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview:162.0.20261204170453")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
}
