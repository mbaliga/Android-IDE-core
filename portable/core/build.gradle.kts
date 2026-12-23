// SPDX-License-Identifier: GPL-3.0-or-later
// The Android app's own Kotlin, compiled where it stands. sources.txt and app-sources.txt say which files, and
// what is swapped where an iPhone has no such thing; what Java and Android offered them is written in src/.
plugins { alias(libs.plugins.kotlin.multiplatform) }

val engine = rootDir.parentFile.resolve("core-engine")
fun mirror(name: String, vararg how: String) = tasks.register<Exec>("mirror" + name.replaceFirstChar(Char::uppercase)) {
    val out = layout.buildDirectory.dir("mirror/$name")
    inputs.dir(engine.resolve("src/main/java")); inputs.files(fileTree(projectDir) { include("*.txt", "*.py") })
    if ("--tests" in how) inputs.dir(engine.resolve("src/test/java"))
    outputs.dir(out)
    workingDir = projectDir
    commandLine(listOf("python3", "-I", "sources.py", out.get().asFile.path) + how)
}
val domain = mirror("domain")
val app = mirror("app", "--app")
val domainTests = mirror("domain-tests", "--tests")
val appTests = mirror("app-tests", "--app", "--tests")
/** Some tests read the app's own files. The simulator can see them, once a test starts where the JVM's would. */
val whereTestsStart = tasks.register("whereTestsStart") {
    val out = layout.buildDirectory.dir("start"); val repo = rootDir.parentFile.path
    inputs.property("repo", repo); outputs.dir(out)
    doLast { out.get().file("Start.kt").asFile.apply { parentFile.mkdirs() }.writeText("@file:OptIn(ExperimentalStdlibApi::class)\npackage dev.fonebrew.portable\n\n@EagerInitialization\nprivate val start = platform.posix.chdir(\"$repo\")\n") }
}
val rooms = tasks.register<Exec>("mirrorRooms") {
    val out = layout.buildDirectory.dir("mirror/rooms")
    inputs.dir(engine.resolve("src/main/java/dev/fonebrew/data")); inputs.file("rooms.py"); outputs.dir(out)
    workingDir = projectDir
    doFirst { out.get().asFile.mkdirs() }
    commandLine("python3", "-I", "rooms.py", out.get().file("Rooms.kt").asFile.path)
}

kotlin {
    iosArm64(); iosSimulatorArm64()
    compilerOptions {
        freeCompilerArgs.addAll("-Xallow-kotlin-package", "-Xexpect-actual-classes")
        suppressWarnings.set(true)   // The app's own build checks its warnings.
    }
    sourceSets {
        commonMain {
            for (m in listOf(domain, app, rooms)) kotlin.srcDir(m)
            dependencies { api(libs.coroutines) }
        }
        commonTest {
            for (m in listOf(domainTests, appTests)) kotlin.srcDir(m)
            dependencies { implementation(libs.kotlin.test); implementation(libs.coroutines.test) }
        }
        iosTest { kotlin.srcDir(whereTestsStart) }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("failed") }
}
