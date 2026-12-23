import java.util.Properties

// :app — the thin, shipping application shell (§ de-fork). All the reusable substrate now
// lives in :core-engine (a com.android.library, so a future Studio :app can depend on it too);
// this module carries only what's genuinely application-scoped: applicationId, versionCode/
// versionName, signing, and the dist-flavor declarations needed to assemble real full/play
// variants. No installStudio* calls happen anywhere in this open-core tree, so a bare build of
// this module shows core's own locked placeholders — exactly the open-core shape.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// Release signing: gitignored keystore.properties, overridable via environment
// (FONEBREW_KEYSTORE_FILE/_PASSWORD/_ALIAS/_KEY_PASSWORD). The upload key never
// enters the repo; Play App Signing holds the app key. Builds without either
// stay unsigned so CI/agent environments still assemble.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(prop: String, env: String): String? =
    keystoreProps.getProperty(prop) ?: System.getenv(env)

// CI-only emulator-smoke ABI (docs/ci/emulator-smoke.md). GitHub-hosted runners are x86_64, the
// shipped app is arm64-v8a only. -Pfonebrew.smokeAbi=x86_64 swaps the ABI filter AND drops the
// native engine build for that one invocation, so the smoke APK carries no libfonebrew_*.so at all
// (which also makes every eager JNI load a hard crash the smoke test would catch). Absent -> the
// property is null -> arm64-v8a + the full native build, exactly as before. Never set for release.
val smokeAbi: String? = providers.gradleProperty("fonebrew.smokeAbi").orNull?.takeIf { it.isNotBlank() }
require(smokeAbi == null || smokeAbi == "x86_64") { "fonebrew.smokeAbi only supports x86_64 (got '$smokeAbi')" }

// Every file this module makes is called fonebrew-<flavor>-<build type>.
base.archivesName.set("fonebrew")

android {
    // Fonebrew. applicationId/namespace stay dev.fonebrew for installed-base continuity
    // (an id change would install as a second app); the SOURCE package is dev.fonebrew
    // (post-rename), so android:name references in the manifest are fully qualified.
    namespace = "dev.fonebrew"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.fonebrew"
        minSdk = 31          // pragmatic floor; adjustable as system-integration lands
        targetSdk = 36       // recent Android (the target device)
        // Fonebrew launch build (2026-07-16): resets the version spine for this brand's first
        // ship. +1 per Play upload (docs/play/release-process.md); also bumped for sideload
        // refreshes so a new APK always installs over the previous one.
        // Continues the launch spine (0.1.0 reset, 2026-07-16). versionCode jumps past 17
        // because interim dev sideloads shipped 0.13.0(17) — code must stay monotonic for
        // in-place upgrades on devices that installed those.
        versionCode = 32
        versionName = "0.4.1"

        // arm64 is the only ABI the target device (and most modern phones) needs;
        // restricting it keeps the packaged native libs (from :core-engine's AAR) small.
        ndk { abiFilters += (smokeAbi ?: "arm64-v8a") }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val uploadKeystore = signingValue("storeFile", "FONEBREW_KEYSTORE_FILE")
    if (uploadKeystore != null) {
        signingConfigs {
            create("release") {
                storeFile = file(uploadKeystore)
                storePassword = signingValue("storePassword", "FONEBREW_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "FONEBREW_KEYSTORE_ALIAS")
                keyPassword = signingValue("keyPassword", "FONEBREW_KEY_PASSWORD")
            }
        }
    }

    // I09 stable signing identity. A self-build (phone-triggered CI run) must sign its debug APKs with
    // the SAME key every time, or Android treats each build as a different app and an "upgrade" would
    // have to wipe the data. Opt-in (-Pfonebrew.stableSigning=true) so an ordinary local build keeps the
    // machine's debug key, and it FAILS rather than falling back: a runner that mints its own debug key
    // is exactly the bug this exists to prevent. The phone and watch modules read the same
    // FONEBREW_KEYSTORE_* contract, which is what makes a built pair share a signer.
    val stableSigning = providers.gradleProperty("fonebrew.stableSigning").orNull == "true"
    require(!stableSigning || uploadKeystore != null) {
        "fonebrew.stableSigning=true needs the FONEBREW_KEYSTORE_FILE/_PASSWORD/_ALIAS/_KEY_PASSWORD signing environment"
    }

    buildTypes {
        if (stableSigning) {
            debug { signingConfig = signingConfigs.getByName("release") }
        }
        // A build to try something on a phone that already has Fonebrew. It installs beside the real one
        // under its own name, so trying it can't touch the chats that are there, and a debug key that
        // differs from build to build never asks for an uninstall.
        if (providers.gradleProperty("fonebrew.sideBySide").orNull == "true") {
            debug {
                applicationIdSuffix = ".trial"
                resValue("string", "app_name", "Fonebrew trial")
            }
        }
        release {
            // Deliberately NOT minified: llama_jni.cpp (inside :core-engine's AAR) resolves
            // the streaming sink by name (GetMethodID("onToken")) — R8 renaming would kill
            // token streaming silently; sdengine has the same shape. This flag lives here
            // (not on the library) because only the final application module actually runs
            // R8 — a library's own isMinifyEnabled is a no-op; :core-engine instead ships a
            // consumerProguardFiles rule carrying the same intent forward.
            isMinifyEnabled = false
            // Off so that the same commit gives the same APK wherever it is built (docs/reproducible-builds.md):
            // the crunched pictures depend on the machine, and the commit note on having the .git folder.
            isCrunchPngs = false
            vcsInfo.include = false
            if (uploadKeystore != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // Distribution split (owner decision 2026-06-12) — must match :core-engine's own
    // productFlavors exactly (same dimension name, same flavor names). This is a real,
    // direct consumer of both variants (not a missingDimensionStrategy bystander), so it
    // declares the dimension itself rather than deferring to one.
    flavorDimensions += "dist"
    productFlavors {
        create("full") {
            dimension = "dist"
            isDefault = true
            applicationIdSuffix = ".full"
        }
        create("play") {
            dimension = "dist"
        }
        // For F-Droid: no closed Google library in it (docs/fdroid.md).
        create("foss") {
            dimension = "dist"
            applicationIdSuffix = ".foss"
        }
    }

    // Packaging is final-APK-assembly-time behaviour, so it belongs on the application module
    // even though the actual jniLibs/META-INF content originates from :core-engine's AAR (and
    // sdengine's) — a library's own `packaging{}` block only governs that library's own AAR
    // artifact, not how the consuming app later merges everything together. Moved here
    // verbatim from the old monolithic :app; dropping this (discovered via a real
    // :app:assembleFullDebug run, not assumed) reproduces a mergeFullDebugJavaResource
    // failure on duplicate META-INF/versions/9/OSGI-INF/MANIFEST.MF across the sshj→
    // BouncyCastle jars.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/*.kotlin_module",
                "META-INF/versions/**",
                "META-INF/BC*.SF",
                "META-INF/BC*.DSA",
                "META-INF/BC*.RSA",
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "module-info.class",
            )
        }
    }

    // A list of dependencies encrypted for Google, different on every build. Only an app store wants it, so
    // it stays in the Play bundle and out of the APKs.
    dependenciesInfo { includeInApk = false }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        jvmToolchain(17)
    }

    testOptions {
        // Animations off keeps the Compose smoke deterministic on a CI emulator.
        animationsDisabled = true
    }
}

dependencies {
    implementation(project(":core-engine"))

    // Emulator smoke (app/src/androidTest). Apache-2.0, androidTest-only; checkLicense scans
    // :core-engine's runtime graph and never sees these.
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.kotlinx.coroutines.core)
    // InteractionMode appears in InteractionModeBridge.setMode's signature; core-engine keeps it
    // `implementation`, so the test names it itself.
    androidTestImplementation("com.asystemofcells:interaction-mode:0.1.0")
}

// Closed Google libraries, and the reporting kits other apps embed, checked against what each build
// really resolves to (transitive dependencies included). CI runs this on every push.
val reporting = listOf(
    "com.google.mlkit", "com.google.firebase", "com.google.android.datatransport", "com.google.android.ump",
    "com.facebook", "io.sentry", "com.bugsnag", "com.amplitude", "com.mixpanel", "com.segment", "com.appsflyer",
    "com.adjust", "com.datadoghq", "com.newrelic", "com.microsoft.appcenter", "com.posthog", "org.matomo",
)
val closedGoogle = listOf(
    "com.google.android.gms", "com.google.android.odml", "com.google.android.play", "com.google.ai.edge",
    "com.google.android.libraries", "com.android.billingclient", "com.android.installreferrer",
)
tasks.register("checkNoTrackers") {
    group = "verification"
    description = "No build carries a reporting kit; the foss build carries no closed Google library."
    val graphs = mapOf("full" to reporting, "play" to reporting, "foss" to reporting + closedGoogle).map { (flavor, refused) ->
        Triple(flavor, refused, configurations.getByName("${flavor}ReleaseRuntimeClasspath").incoming.resolutionResult.rootComponent)
    }
    doLast {
        for ((flavor, refused, root) in graphs) {
            val seen = linkedMapOf<String, org.gradle.api.artifacts.result.ResolvedComponentResult>()
            val queue = ArrayDeque(listOf(root.get()))
            while (queue.isNotEmpty()) {
                val c = queue.removeFirst()
                if (seen.put(c.id.displayName, c) != null) continue
                c.dependencies.forEach { d ->
                    when (d) {
                        is org.gradle.api.artifacts.result.ResolvedDependencyResult -> queue.add(d.selected)
                        else -> throw GradleException("$flavor: ${d.requested} did not resolve, so it can't be checked")
                    }
                }
            }
            if (seen.size < 50) throw GradleException("$flavor: only ${seen.size} dependencies found; the check isn't looking at the real build")
            val bad = seen.keys.filter { id -> refused.any { id.startsWith("$it:") || id.startsWith("$it.") } }
            if (bad.isNotEmpty()) throw GradleException("$flavor must not contain: ${bad.joinToString()}")
            println("$flavor: ${seen.size} dependencies, none of them refused")
        }
    }
}
