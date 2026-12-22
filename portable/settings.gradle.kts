// SPDX-License-Identifier: GPL-3.0-or-later
// A build of its own beside the Android one, which never includes it. It compiles the app's Kotlin for iPhone,
// on a Mac with Xcode: `./gradlew :core:iosSimulatorArm64Test`. See docs/IPHONE.md.
pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0" }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { mavenCentral() }
}
rootProject.name = "fonebrew-portable"
include(":core", ":phone")
