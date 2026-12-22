package dev.fonebrew.domain.language

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A REAL stdio session: the client talks Content-Length framed JSON-RPC to a child process over OS
 * pipes. The server is a tiny Python script, not pylsp or typescript-language-server, so this proves
 * the transport, framing, sync, diagnostics, completion and crash recovery over a genuine process
 * boundary -- not that any particular language server works on a phone.
 */
class LspProcessSessionTest {
    @get:Rule val tmp = TemporaryFolder()

    private val server = """
import sys, json, os
def read():
    headers = {}
    while True:
        line = sys.stdin.buffer.readline()
        if not line: return None
        if line in (b"\r\n", b"\n"): break
        k, _, v = line.decode().partition(":")
        headers[k.strip().lower()] = v.strip()
    n = int(headers["content-length"])
    return json.loads(sys.stdin.buffer.read(n).decode())
def send(m):
    b = json.dumps(m).encode()
    sys.stdout.buffer.write(b"Content-Length: %d\r\n\r\n" % len(b) + b); sys.stdout.buffer.flush()
docs = {}
def analyse(uri):
    text, version = docs[uri]
    if "CRASH" in text:
        sys.stderr.write("fatal: asked to crash\n"); sys.stderr.flush(); os._exit(3)
    diags = []
    for i, line in enumerate(text.split("\n")):
        j = line.find("TODO")
        if j >= 0:
            diags.append({"range": {"start": {"line": i, "character": j}, "end": {"line": i, "character": j + 4}},
                          "severity": 2, "message": "TODO found", "source": "fake-server"})
    send({"jsonrpc": "2.0", "method": "textDocument/publishDiagnostics", "params": {"uri": uri, "version": version, "diagnostics": diags}})
while True:
    m = read()
    if m is None: break
    method = m.get("method")
    if method == "initialize":
        send({"jsonrpc": "2.0", "id": m["id"], "result": {"capabilities": {"completionProvider": {}, "textDocumentSync": 1}}})
    elif method == "textDocument/didOpen":
        d = m["params"]["textDocument"]; docs[d["uri"]] = (d["text"], d["version"]); analyse(d["uri"])
    elif method == "textDocument/didChange":
        d = m["params"]["textDocument"]; docs[d["uri"]] = (m["params"]["contentChanges"][-1]["text"], d["version"]); analyse(d["uri"])
    elif method == "textDocument/completion":
        send({"jsonrpc": "2.0", "id": m["id"], "result": [{"label": "alpha", "kind": 6}, {"label": "beta"}]})
    elif method == "shutdown":
        send({"jsonrpc": "2.0", "id": m["id"], "result": None})
    elif method == "exit":
        break
""".trimIndent()

    private fun python(): String? = listOf("python3", "python").firstOrNull {
        runCatching { ProcessBuilder(it, "--version").redirectErrorStream(true).start().waitFor(5, TimeUnit.SECONDS) }.getOrDefault(false)
    }

    private suspend fun awaitTrue(what: String, ms: Long = 10_000, cond: () -> Boolean) {
        withTimeout(ms) { while (!cond()) delay(20) }
    }

    @Test
    fun aRealServerProcessSyncsDiagnosesCompletesCrashesAndRecovers() = runBlocking {
        val py = python()
        assumeTrue("python is not available", py != null)
        val script = tmp.newFile("fake_lsp.py").apply { writeText(server) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val transports = mutableListOf<ProcessLspTransport>()
        val client = LspClient(scope, "file://${tmp.root.absolutePath}", {
            ProcessLspTransport.start(listOf(py!!, script.absolutePath), tmp.root).also { transports += it }
        }, requestTimeoutMs = 10_000)
        try {
            client.start()
            assertEquals(LspSessionState.READY, client.state.value)
            val uri = "file://${tmp.root.absolutePath}/a.txt"
            client.open(uri, "plaintext", "one\ntwo TODO\n")
            awaitTrue("diagnostics") { client.problems.value[uri]?.items?.isNotEmpty() == true }
            val d = client.problems.value.getValue(uri).items.single()
            assertEquals(1, d.startLine); assertEquals(4, d.startCharacter); assertEquals("TODO found", d.message)

            client.change(uri, "clean\n")
            awaitTrue("cleared") { client.problems.value[uri]?.let { it.analysedVersion == 2 && it.items.isEmpty() } == true }

            assertEquals(listOf("alpha", "beta"), client.completion(uri, 0, 0).map { it.label })

            // The server dies on this text. The client must notice, drop its stale problems and recover on restart.
            client.change(uri, "CRASH\n")
            awaitTrue("crash detected") { client.state.value == LspSessionState.CRASHED }
            assertTrue(client.problems.value.isEmpty())
            assertTrue(transports[0].stderrTail.contains("asked to crash"))
            client.change(uri, "fixed TODO\n")
            client.restart()
            assertEquals(LspSessionState.READY, client.state.value)
            awaitTrue("diagnostics after restart") { client.problems.value[uri]?.items?.size == 1 }
            assertEquals(2, transports.size)
        } finally {
            runCatching { client.stop() }
            scope.cancel()
        }
    }
}
