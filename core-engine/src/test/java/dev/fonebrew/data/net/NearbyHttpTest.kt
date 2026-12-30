// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.net

import dev.fonebrew.data.ProviderModels
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.gitcore.transport.HttpReq
import dev.fonebrew.domain.gitcore.transport.HttpResp
import dev.fonebrew.domain.gitcore.transport.MiniHttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

class NearbyHttpTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "core-engine").isDirectory }
    private val base = OkHttpClient()
    private val here = listOf(InetAddress.getByName("127.0.0.1"))
    private val outThere = listOf(InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8)))

    private fun <T> server(answer: (HttpReq) -> HttpResp = { HttpResp(200, body = "hi".toByteArray()) }, use: (Int, List<HttpReq>) -> T): T {
        val seen = CopyOnWriteArrayList<HttpReq>()
        return MiniHttpServer { seen += it; answer(it) }.use { use(it.port, seen) }
    }

    private fun get(client: OkHttpClient, url: String) = client.newCall(Request.Builder().url(url).header("Authorization", "Bearer k").build()).execute()

    @Test fun `a server at home is reached by its own name, and Android is asked about localhost only`() = server { port, seen ->
        val url = "http://desk.local:$port/v1/models"
        val asked = ArrayList<String>()
        val c = NearbyHttp.client("http://desk.local:$port/v1", base) { asked += it; here }
        val connected = CopyOnWriteArrayList<String>()
        val watched = c.newBuilder().addNetworkInterceptor { connected += it.connection()!!.route().address.url.host; it.proceed(it.request()) }.build()
        get(watched, url).use { r -> assertEquals("hi", r.body!!.string()); assertEquals("the caller sees the address it asked for", url, r.request.url.toString()) }
        assertEquals("desk.local:$port", seen.single().header("host")); assertEquals("/v1/models", seen.single().path); assertEquals("Bearer k", seen.single().header("authorization"))
        assertEquals("this is the name the platform's own check is given", listOf("localhost"), connected)
        assertEquals(listOf("desk.local"), asked)
    }

    @Test fun `a name that leads out to the internet gets no connection`() = server { port, seen ->
        val c = NearbyHttp.client("http://desk.local:$port/v1", base) { outThere }
        assertThrows(IOException::class.java) { get(c, "http://desk.local:$port/v1") }
        assertTrue(seen.isEmpty())
    }

    @Test fun `a bare name is used when it leads to this network, and never when it leads out`() = server({ HttpResp(200, body = "hi".toByteArray()) }) { port, seen ->
        get(NearbyHttp.client("http://nas:$port/v1", base) { here }, "http://nas:$port/v1").use { assertEquals("hi", it.body!!.string()) }
        assertEquals(1, seen.size)
        assertThrows(IOException::class.java) { get(NearbyHttp.client("http://nas:$port/v1", base) { outThere }, "http://nas:$port/v1") }
        assertEquals(1, seen.size)
    }

    @Test fun `it is for one server, and is not led elsewhere`() = server({ HttpResp.redirect("http://other.local/", 307) }) { port, seen ->
        val c = NearbyHttp.client("http://desk.local:$port/v1", base) { here }
        for (u in listOf("http://other.local:$port/", "http://example.com:$port/", "http://desk.local:${port + 1}/", "https://desk.local:$port/", "http://localhost:$port/")) assertThrows(u, IOException::class.java) { get(c, u) }
        assertTrue(seen.isEmpty())
        get(c, "http://desk.local:$port/v1").use { assertEquals(307, it.code) }; assertEquals(1, seen.size)
    }

    @Test fun `every other address keeps the ordinary client, which Android holds to https`() {
        for (a in listOf("https://api.example.com/v1", "http://api.example.com/v1", "http://8.8.8.8/v1", "https://192.168.1.4/v1", "nonsense")) assertSame(a, base, NearbyHttp.client(a, base))
        assertNotSame(base, NearbyHttp.client("http://192.168.1.4:11434/v1", base))
        // Two servers never share an open connection, whatever pool they are given.
        assertFalse(NearbyHttp.client("http://192.168.1.4:11434", base).dns == NearbyHttp.client("http://192.168.1.5:11434", base).dns)
    }

    @Test fun `a server without a key lists its models, and is sent none`() = server({ HttpResp(200, body = """{"data":[{"id":"llama"}]}""".toByteArray()) }) { port, seen ->
        val got = runBlocking { ProviderModels(base).list(ProviderKind.OPENAI_COMPATIBLE, "http://127.0.0.1:$port/v1", "") }
        assertEquals(listOf("llama"), got.getOrThrow().map { it.id }); assertEquals(null, seen.single().header("authorization"))
        val refused = runBlocking { ProviderModels(base).list(ProviderKind.OPENAI_COMPATIBLE, "http://api.example.com/v1", "k") }
        assertTrue(refused.exceptionOrNull()!!.message!!.contains("https://"))
    }

    /** What lets this be the only door: Android refuses plain http to everything but this phone, for every client and every page. */
    @Test fun `the rest of the app stays shut`() {
        val config = File(root, "core-engine/src/main/res/xml/network_security_config.xml").readText().replace(Regex("(?s)<!--.*?-->"), "")
        assertTrue(config.contains("""<base-config cleartextTrafficPermitted="false" />"""))
        assertEquals(listOf("127.0.0.1", "localhost"), Regex("""<domain [^>]*>([^<]+)</domain>""").findAll(config).map { it.groupValues[1] }.toList())
        assertFalse(config.contains("includeSubdomains=\"true\"") || config.contains("debug-overrides"))
        val manifests = root.walkTopDown().onEnter { it.name !in setOf("build", "third_party", ".git", "desktop", "tools") }.filter { it.name == "AndroidManifest.xml" && "core-engine" in it.path }.toList()
        assertTrue(manifests.isNotEmpty() && manifests.none { "usesCleartextTraffic" in it.readText() })
        // Nothing else gives a client its own idea of where a name leads, which is what the door is made of.
        val others = File(root, "core-engine/src").walkTopDown().onEnter { it.name != "test" }.filter { it.extension == "kt" && it.name != "NearbyHttp.kt" }
            .filter { f -> f.readLines().any { l -> Regex("""\.dns\(|\bDns\b|\.socketFactory\(""").containsMatchIn(l) && !l.trimStart().startsWith("*") } }
        assertEquals(emptyList<String>(), others.map { it.name }.toList())
    }
}
