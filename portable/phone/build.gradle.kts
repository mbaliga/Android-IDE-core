// SPDX-License-Identifier: GPL-3.0-or-later
// What the iPhone's screens are given: one class per room, plain values to show, and calls to make. Everything
// under it stays inside the framework.
plugins { alias(libs.plugins.kotlin.multiplatform) }

val place = tasks.register("testPlace") {
    val out = layout.buildDirectory.dir("place"); val assets = rootDir.parentFile.resolve("core-engine/src/main/assets").path
    inputs.property("assets", assets); outputs.dir(out)
    doLast { out.get().file("TestPlace.kt").asFile.apply { parentFile.mkdirs() }.writeText("package dev.fonebrew.iphone\ninternal const val ASSETS = \"$assets\"\n") }
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { t ->
        t.binaries.framework { baseName = "FonebrewCore"; isStatic = true; binaryOption("bundleId", "com.asoc.fonebrew.core") }
    }
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes"); suppressWarnings.set(true) }
    sourceSets {
        commonMain { dependencies { implementation(project(":core")) } }
        commonTest { kotlin.srcDir(place); dependencies { implementation(libs.kotlin.test); implementation(libs.coroutines.test) } }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("failed") }
}
