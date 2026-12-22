// Reads the words in a picture, on the phone: Tesseract 5 and Leptonica built from source, plus the
// English data file (tessdata_fast, Apache-2.0) as a plain resource. It replaced Google's ML Kit, which reports
// usage and device details to Google. Nothing here opens a connection or a file outside the app.
// A module of its own, like :sdengine, so it can also be built for the CI emulator without the engines.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// CI-only emulator ABI (docs/ci/emulator-smoke.md). Unlike the two model engines this library IS built
// for the emulator: it takes a minute, and it is the only way to see it read a picture on Android in CI.
val smokeAbi: String? = providers.gradleProperty("fonebrew.smokeAbi").orNull?.takeIf { it.isNotBlank() }

android {
    namespace = "dev.fonebrew.textengine"
    compileSdk = 36

    defaultConfig {
        minSdk = 31
        ndk { abiFilters += (smokeAbi ?: "arm64-v8a") }
        externalNativeBuild {
            cmake { arguments += listOf("-DANDROID_PLATFORM=android-31", "-DANDROID_STL=c++_static") }
        }
    }

    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        jvmToolchain(17)
    }
}
