// SPDX-License-Identifier: GPL-3.0-or-later
// Fonebrew's core for Ubuntu Touch: its own Gradle build, like desktop/, with no Android plugin or SDK.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
    // The same versions as the Android app, read from the same file.
    versionCatalogs { create("libs") { from(files("../../gradle/libs.versions.toml")) } }
}
rootProject.name = "fonebrew-ubuntu-touch-core"
