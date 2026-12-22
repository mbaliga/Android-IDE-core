// SPDX-License-Identifier: GPL-3.0-or-later
//
// The same Kotlin that runs on Android, compiled in place for a plain Java runtime.
//
// files.txt names the Android files this build maps in; nothing is copied. It is written by
// scripts/core_files.py, which follows what the chats, loops, agent and search screens use, and CI checks
// that it is current. What Android itself would have given them (settings, files, the main thread, view
// models) comes from src/phone, a few small classes under the same names.
//
// The message store is a compilation of its own: Room writes different code when it can see an
// android.content.Context, and src/phone has one.
import java.time.Duration

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ksp)
    alias(libs.plugins.sqldelight)
    java
}

val repo: File = rootDir.parentFile.parentFile
val mapped: Map<String, List<File>> = file("files.txt").readLines()
    .filter { it.isNotBlank() && !it.startsWith("#") }
    .map { it.split(' ', limit = 2) }
    .groupBy({ it[0] }, { File(repo, it[1]) })

fun map(kind: String) = mapped.getValue(kind).also { fs -> fs.firstOrNull { !it.isFile }?.let { error("files.txt names $it, which isn't there. Run scripts/core_files.py.") } }

kotlin {
    jvmToolchain(21)
    compilerOptions {
        freeCompilerArgs.add("-Xjvm-default=all")
        // Warnings in mapped files belong to the Android build.
        suppressWarnings.set(true)
    }
}
val store: SourceSet = sourceSets.create("store")
kotlin.target.compilations.let { it.getByName("main").associateWith(it.getByName("store")) }

fun org.gradle.api.file.SourceDirectorySet.only(files: List<File>) {
    // A source folder with a filter, so the files stay where Android compiles them.
    val keep = files.map { it.canonicalPath }.toSet()
    val roots = listOf(
        "core-engine/src/main/java", "core-engine/src/foss/java", "contracts/kotlin",
        "shared-libraries/interaction-mode/src/main/java",
    ).map { repo.resolve(it) }.filter { r -> files.any { it.startsWith(r) } }
    srcDirs(roots)
    exclude { e -> !e.isDirectory && roots.any { e.file.startsWith(it) } && e.file.canonicalPath !in keep }
}

kotlin.sourceSets {
    named("store") { kotlin.only(map("store")) }
    named("main") {
        kotlin.only(map("main"))
        kotlin.srcDir("src/phone/kotlin")
    }
}
// The Android app's own assets, under a folder the shim's AssetManager reads.
val assets by tasks.registering(Sync::class) {
    from(repo.resolve("core-engine/src/main/assets")) { include("model_catalog.json", "free_tiers.json", "loops/**", "extensions/**") }
    val to = layout.buildDirectory.dir("assets/assets")
    into(to)
    doLast { to.get().asFile.let { d -> File(d, "names.txt").writeText(d.walk().filter { it.isFile && it.name != "names.txt" }.map { it.relativeTo(d).invariantSeparatorsPath }.sorted().joinToString("\n")) } }
}
sourceSets.main { resources.srcDir(files(layout.buildDirectory.dir("assets")).builtBy(assets)) }

ksp { arg("room.schemaLocation", layout.buildDirectory.dir("schemas").get().asFile.path) }

sqldelight {
    databases {
        create("SearchDatabase") {
            packageName.set("dev.fonebrew.data.search")
            // The Android plugin picks this from the oldest Android; here it has to be said.
            dialect("app.cash.sqldelight:sqlite-3-38-dialect:${libs.versions.sqldelight.get()}")
            srcDirs(repo.resolve("core-engine/src/main/sqldelight"))
        }
    }
}

dependencies {
    "storeImplementation"(libs.kotlinx.coroutines.core)
    "storeImplementation"(libs.androidx.room.runtime)
    "storeImplementation"("org.json:json:20240303")
    "kspStore"(libs.androidx.room.compiler)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.sqlite.bundled)
    implementation(libs.sqldelight.runtime)
    implementation(libs.sqldelight.coroutines.extensions)
    implementation(libs.sqldelight.androidx.driver)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.sshj)
    implementation(libs.bouncycastle.prov)
    // Android has org.json built in; this is the same reference code.
    implementation("org.json:json:20240303")
    // The Android build's PdfBox is a port of this one.
    implementation("org.apache.pdfbox:pdfbox:2.0.32")
    runtimeOnly("org.slf4j:slf4j-nop:2.0.16")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.jar {
    from(store.output)
    archiveFileName = "fonebrew-core.jar"
    // The libraries by name and in one order, so that Java's archive of loaded classes fits (package/parts.sh).
    val libraries = configurations.runtimeClasspath.map { c -> c.filter { it.isFile }.map { it.name }.sorted().joinToString(" ") }
    manifest { attributes("Main-Class" to "dev.fonebrew.ubuntu.MainKt", "Class-Path" to libraries) }
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
// What goes into the package beside the Java runtime: this jar and the libraries it needs.
val jars by tasks.registering(Sync::class) {
    from(tasks.jar)
    from(configurations.runtimeClasspath.get().filter { it.isFile })
    into(layout.buildDirectory.dir("jars"))
}

val version_ = file("../VERSION").readText().trim()
val stamp by tasks.registering {
    val out = layout.buildDirectory.dir("stamp"); outputs.dir(out); inputs.property("v", version_)
    doLast { out.get().file("fonebrew.version").asFile.apply { parentFile.mkdirs(); writeText(version_) } }
}
sourceSets.main { resources.srcDir(stamp) }

tasks.test {
    useJUnit()
    timeout = Duration.ofMinutes(8)
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
