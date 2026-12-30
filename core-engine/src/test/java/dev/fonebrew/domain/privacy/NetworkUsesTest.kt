package dev.fonebrew.domain.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every file that can open a connection is listed here with the entry of [NetworkUses.ALL] that tells the
 * person about it. A new one fails the build until it is on the list they read.
 */
class NetworkUsesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "core-engine").isDirectory }

    /** Path after dev/fonebrew/ to the entries that cover it. */
    private val covered = mapOf(
        "inference/cloud/CloudEngine.kt" to listOf("cloud-model", "own-server"),
        "inference/image/CloudImageEngines.kt" to listOf("cloud-picture"),
        "inference/object3d/CloudObject3dEngines.kt" to listOf("cloud-3d"),
        "inference/video/OkHttpVideoNet.kt" to listOf("cloud-video"),
        "data/ProviderModels.kt" to listOf("provider-models", "own-server"),
        "data/ModelDownloader.kt" to listOf("model-download"),
        "data/ModelCatalogUpdater.kt" to listOf("model-list"),
        "data/FreeTierUpdater.kt" to listOf("free-tiers"),
        "data/GitTransport.kt" to listOf("git"),
        "data/BuildsRepo.kt" to listOf("git"),
        "data/ApkInstaller.kt" to listOf("git"),
        "data/gitcore/OkHttpGitTransport.kt" to listOf("git"),
        "data/gitcore/SshGitTransport.kt" to listOf("git"),
        "data/remote/SshjTransport.kt" to listOf("ssh"),
        "data/remote/SshSecurity.kt" to listOf("git", "ssh"),
        "data/DocumentFetcher.kt" to listOf("web-page"),
        "data/loop/OkHttpLoopTransport.kt" to listOf("loop-web"),
        "data/kindle/ApprovedPackageDownloader.kt" to listOf("kindle"),
        "service/WorkdeckService.kt" to listOf("kindle"),
        "data/watch/GmsWearTransport.kt" to listOf("watch"),
        "ui/graph/GraphWebRoom.kt" to listOf("drawn-pages"),
        "ui/object3d/ObjectViewerRoom.kt" to listOf("drawn-pages"),
        "ui/develop/RecipesSection.kt" to listOf("drawn-pages"),
        "inference/AiCoreEngine.kt" to listOf("gemini-nano"),
        "ui/onboarding/AiCoreAvailability.kt" to listOf("gemini-nano"),
    )

    /** Handed to another app, so there is no connection of ours to find. */
    private val noFile = setOf("commands", "folders", "links", "phone-speech")

    private val opens = Regex(
        """OkHttpClient\(|OkHttpClient\.Builder|\.newCall\(|newEventSource\(|newWebSocket\(|openConnection\(|HttpURLConnection|HttpsURLConnection|""" +
            """\b(Server|Datagram|Multicast|SSL)?Socket\(|SocketFactory\.getDefault|(Async)?(Server)?SocketChannel\.open|DatagramChannel\.open|InetAddress\.(getByName|getAllByName)|""" +
            """\bWebView\(|DownloadManager\.Request|SSHClient\(|SshSecurity(::|\.)client|\bWearable\.get|GenerativeModel\(|\.openStream\(\)|LocalSocket\(|LocalServerSocket\(|""" +
            """NsdManager|WifiP2pManager|BluetoothSocket|createRfcomm|HttpEngine|CronetEngine|java\.net\.http|createSpeechRecognizer\(""",
    )

    private fun sources(): List<File> = listOf(
        "core-engine/src/main", "core-engine/src/full", "core-engine/src/google", "core-engine/src/foss", "core-engine/src/play",
        "app/src/main", "sdengine/src/main", "textengine/src/main/java", "watch-bridge/src/main",
        "shared-libraries/crash-recovery/src/main", "shared-libraries/interaction-mode/src/main", "hyle-design-system/hyle/src/main",
    ).map { File(root, it) }.filter { it.isDirectory }.flatMap { d ->
        d.walkTopDown().onEnter { it.name != "cpp" }.filter { it.isFile && it.extension in setOf("kt", "java") }
    }

    private fun code(f: File) = f.readLines().filterNot { val t = it.trimStart(); t.startsWith("*") || t.startsWith("//") || t.startsWith("/*") }

    @Test fun everythingThatCanOpenAConnectionIsOnTheList() {
        val files = sources()
        assertTrue("only ${files.size} files looked at", files.size > 600)
        val found = files.filter { f -> code(f).any { opens.containsMatchIn(it) } }
            .map { it.invariantSeparatorsPath.substringAfter("dev/fonebrew/", it.invariantSeparatorsPath) }.toSortedSet()
        assertEquals(
            "A file can open a connection and nobody is told, or one on the list is gone. " +
                "Add an entry to NetworkUses.ALL in plain words, then name the file here.",
            covered.keys.toSortedSet(), found,
        )
    }

    @Test fun theListAndTheCodeNameTheSameThings() {
        val ids = NetworkUses.ALL.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(ids.toSet(), covered.values.flatten().toSet() + noFile)
        assertTrue(NetworkUses.ALL.all { it.starts.isNotBlank() && it.to.isNotBlank() && it.carries.isNotBlank() })
        assertEquals(listOf("watch", "gemini-nano"), ids - NetworkUses.inThisBuild(watch = false, geminiNano = false).map { it.id }.toSet())
    }

    @Test fun speechIsAskedForOnThePhoneOnly() {
        val asks = sources().flatMap { f -> code(f).filter { "RecognizerIntent.ACTION" in it || "SpeechRecognizer.create" in it } }
        assertTrue(asks.isNotEmpty() && asks.filter { "SpeechRecognizer.create" in it }.all { "createOnDeviceSpeechRecognizer" in it })
    }

    @Test fun noNativeCodeOfOursOpensASocket() {
        val ours = listOf("core-engine/src/main/cpp", "sdengine/src/main/cpp", "textengine/src/main/cpp")
            .flatMap { File(root, it).listFiles().orEmpty().filter { f -> f.isFile && f.extension in setOf("c", "cpp", "h", "cc") } }
        assertTrue(ours.isNotEmpty())
        for (f in ours) assertTrue(f.name, !Regex("""<sys/socket\.h>|<netdb\.h>|<curl/""").containsMatchIn(f.readText()))
    }

    @Test fun webPagesDrawnInTheAppTellGoogleNothing() {
        val manifest = File(root, "core-engine/src/main/AndroidManifest.xml").readText()
        assertTrue(Regex("""android\.webkit\.WebView\.MetricsOptOut"\s+android:value="true"""").containsMatchIn(manifest))
        assertTrue(Regex("""android\.webkit\.WebView\.EnableSafeBrowsing"\s+android:value="false"""").containsMatchIn(manifest))
    }

    @Test fun theDocumentIsTheList() {
        assertEquals(NetworkUses.document(), File(root, "docs/network.md").readText())
    }
}
