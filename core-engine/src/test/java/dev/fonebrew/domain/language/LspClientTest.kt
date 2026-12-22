package dev.fonebrew.domain.language

import dev.fonebrew.contracts.language.LspCapability
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory server: the test scripts replies, so ordering (stale diagnostics, hangs, crashes) is exact. */
internal class FakeServer(private val handler: FakeServer.(JSONObject) -> Unit = {}) : LspTransport {
    val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    val received = mutableListOf<JSONObject>()
    var capabilities: JSONObject = JSONObject().put("completionProvider", JSONObject())
    val hang = mutableSetOf<String>()
    var closed = false
    private var leftover = ByteArray(0)

    override suspend fun write(bytes: ByteArray) {
        val text = bytes.decodeToString()
        val message = JSONObject(text.substringAfter("\r\n\r\n"))
        received += message
        val method = message.optString("method")
        val id = message.opt("id")
        if (method in hang) return
        when {
            method == "initialize" -> reply(id!!, JSONObject().put("capabilities", capabilities))
            method == "shutdown" -> reply(id!!, JSONObject.NULL)
            else -> handler(message)
        }
    }

    fun reply(id: Any, result: Any?) = frame(JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result ?: JSONObject.NULL))
    fun push(method: String, params: JSONObject) = frame(JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params))
    fun serverRequest(id: Int, method: String, params: JSONObject) =
        frame(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params))
    fun frame(m: JSONObject) { incoming.trySend(LspFraming.encode(m)) }
    fun endOfStream() { incoming.close() }

    fun methods() = received.map { it.optString("method") }

    override suspend fun read(buffer: ByteArray): Int {
        if (leftover.isEmpty()) leftover = incoming.receiveCatching().getOrNull() ?: return -1
        val n = minOf(buffer.size, leftover.size)
        leftover.copyInto(buffer, 0, 0, n)
        leftover = leftover.copyOfRange(n, leftover.size)
        return n
    }

    override fun close() { closed = true; incoming.close() }
}

class LspClientTest {
    private val root = "file:///work"
    private val uri = "file:///work/app.py"

    private fun TestScope.client(vararg servers: FakeServer, wants: Set<LspCapability> = setOf(LspCapability.COMPLETION, LspCapability.DIAGNOSTICS)): LspClient {
        val queue = ArrayDeque(servers.toList())
        return LspClient(backgroundScope, root, { queue.removeFirst() }, wants, requestTimeoutMs = 5_000)
    }

    private fun diag(uri: String, version: Int?, message: String) = JSONObject().put("uri", uri).apply { version?.let { put("version", it) } }
        .put("diagnostics", JSONArray().put(JSONObject().put("range", JSONObject()
            .put("start", JSONObject().put("line", 1).put("character", 2)).put("end", JSONObject().put("line", 1).put("character", 5)))
            .put("severity", 1).put("message", message).put("source", "fake").put("code", 42)))

    @Test
    fun handshakeNegotiatesTheIntersectionAndReachesReady() = runTest {
        val server = FakeServer()
        val c = client(server)
        c.start()
        assertEquals(LspSessionState.READY, c.state.value)
        assertEquals(setOf(LspCapability.COMPLETION, LspCapability.DIAGNOSTICS), c.negotiated)
        assertEquals(listOf("initialize", "initialized"), server.methods())
        assertEquals(root, server.received[0].getJSONObject("params").getString("rootUri"))
    }

    @Test
    fun aCapabilityTheServerDidNotDeclareIsNeverRequested() = runTest {
        val server = FakeServer().apply { capabilities = JSONObject() }
        val c = client(server)
        c.start()
        assertFalse(LspCapability.COMPLETION in c.negotiated)
        c.open(uri, "python", "x = 1")
        assertTrue(runCatching { c.completion(uri, 0, 1) }.exceptionOrNull() is IllegalStateException)
        assertFalse(server.methods().contains("textDocument/completion"))
    }

    @Test
    fun documentsSyncWithIncreasingVersionsAndDiagnosticsArriveForTheCurrentOne() = runTest {
        val server = FakeServer()
        val c = client(server)
        c.start()
        c.open(uri, "python", "a")
        c.change(uri, "ab")
        c.change(uri, "abc")
        val versions = server.received.filter { it.optString("method").startsWith("textDocument/did") }.map {
            it.getJSONObject("params").getJSONObject("textDocument").getInt("version")
        }
        assertEquals(listOf(1, 2, 3), versions)
        server.push("textDocument/publishDiagnostics", diag(uri, 3, "bad"))
        runCurrent()
        val problems = c.problems.value.getValue(uri)
        assertTrue(problems.current)
        assertEquals("bad", problems.items.single().message)
        assertEquals(1, problems.items.single().severity)
    }

    @Test
    fun staleDiagnosticsAreRejectedAndAnEditMarksTheOldOnesNotCurrent() = runTest {
        val server = FakeServer()
        val c = client(server)
        c.start()
        c.open(uri, "python", "a")
        c.change(uri, "ab")
        server.push("textDocument/publishDiagnostics", diag(uri, 1, "about version one"))
        runCurrent()
        assertEquals(1, c.staleDropped)
        assertTrue(c.problems.value[uri] == null)
        server.push("textDocument/publishDiagnostics", diag(uri, 2, "about two"))
        runCurrent()
        c.change(uri, "abc")
        val p = c.problems.value.getValue(uri)
        assertFalse("an edit after the analysis makes it stale", p.current)
        server.push("textDocument/publishDiagnostics", diag("file:///work/other.py", 1, "for a file nobody opened"))
        runCurrent()
        assertTrue(c.problems.value["file:///work/other.py"] == null)
    }

    @Test
    fun completionAcceptsListAndArrayShapes() = runTest {
        val server = FakeServer { m ->
            if (m.optString("method") == "textDocument/completion") {
                val items = JSONArray().put(JSONObject().put("label", "print").put("kind", 3).put("detail", "builtin"))
                    .put(JSONObject().put("label", "pass").put("insertText", "pass\n"))
                reply(m.get("id"), if (m.getInt("id") % 2 == 0) items else JSONObject().put("items", items))
            }
        }
        val c = client(server)
        c.start()
        c.open(uri, "python", "pr")
        val a = c.completion(uri, 0, 2)
        assertEquals(listOf("print", "pass"), a.map { it.label })
        assertEquals("pass\n", a[1].insertText)
        assertEquals(2, c.completion(uri, 0, 2).size)
    }

    @Test
    fun anUnansweredRequestDegradesTheSessionAndALaterAnswerRecoversIt() = runTest {
        val server = FakeServer { m -> if (m.optString("method") == "textDocument/completion") reply(m.get("id"), JSONArray()) }
        val c = client(server)
        c.start()
        c.open(uri, "python", "x")
        server.hang += "textDocument/completion"
        assertTrue(runCatching { c.completion(uri, 0, 0) }.isFailure)
        assertEquals(LspSessionState.DEGRADED, c.state.value)
        assertTrue(server.methods().contains("\$/cancelRequest"))
        server.hang.clear()
        c.completion(uri, 0, 0)
        assertEquals(LspSessionState.READY, c.state.value)
    }

    @Test
    fun aDeadServerIsDetectedAndRestartReplaysEveryDocumentAtItsCurrentVersion() = runTest {
        val first = FakeServer()
        val second = FakeServer()
        val c = client(first, second)
        c.start()
        c.open(uri, "python", "a")
        c.change(uri, "ab")
        first.push("textDocument/publishDiagnostics", diag(uri, 2, "old server's opinion"))
        runCurrent()
        first.endOfStream()
        runCurrent()
        assertEquals(LspSessionState.CRASHED, c.state.value)
        assertTrue("stale diagnostics must not outlive the server", c.problems.value.isEmpty())
        c.change(uri, "abc") // edited while the server was down
        c.restart()
        assertEquals(LspSessionState.READY, c.state.value)
        val replay = second.received.first { it.optString("method") == "textDocument/didOpen" }.getJSONObject("params").getJSONObject("textDocument")
        assertEquals("abc", replay.getString("text"))
        assertEquals(3, replay.getInt("version"))
    }

    @Test
    fun aServerThatNeverAnswersInitializeFailsStartCleanly() = runTest {
        val server = FakeServer().apply { hang += "initialize" }
        val c = client(server)
        val error = runCatching { c.start() }.exceptionOrNull()
        assertNotNull(error)
        assertEquals(LspSessionState.CRASHED, c.state.value)
        assertTrue(server.closed)
    }

    @Test
    fun serverInitiatedRequestsGetAnAnswerSoTheServerNeverStalls() = runTest {
        val server = FakeServer()
        val c = client(server)
        c.start()
        server.serverRequest(7, "workspace/configuration", JSONObject().put("items", JSONArray().put(JSONObject()).put(JSONObject())))
        server.serverRequest(8, "something/unknown", JSONObject())
        runCurrent()
        val answers = server.received.filter { !it.has("method") }
        assertEquals(JSONArray().put(JSONObject.NULL).put(JSONObject.NULL).toString(), answers.first { it.getInt("id") == 7 }.getJSONArray("result").toString())
        assertEquals(-32601, answers.first { it.getInt("id") == 8 }.getJSONObject("error").getInt("code"))
    }

    @Test
    fun stopShutsTheServerDownPolitely() = runTest {
        val server = FakeServer()
        val c = client(server)
        c.start()
        c.stop()
        assertEquals(listOf("initialize", "initialized", "shutdown", "exit"), server.methods())
        assertEquals(LspSessionState.STOPPED, c.state.value)
        assertTrue(server.closed)
    }
}
