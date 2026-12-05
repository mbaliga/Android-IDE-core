package dev.fonebrew.domain.language

import dev.fonebrew.contracts.language.LspCapability
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

data class LspDiagnostic(
    val startLine: Int, val startCharacter: Int, val endLine: Int, val endCharacter: Int,
    /** 1 error, 2 warning, 3 information, 4 hint (LSP numbering); 0 when the server did not say. */
    val severity: Int, val message: String, val source: String?, val code: String?,
)

/**
 * What the server last said about one document. [analysedVersion] is the document version the server
 * analysed (null if the server does not report versions); the list is [current] only while the editor
 * has not moved on since.
 */
data class LspDocumentProblems(val uri: String, val analysedVersion: Int?, val documentVersion: Int, val items: List<LspDiagnostic>) {
    val current: Boolean get() = analysedVersion == null || analysedVersion == documentVersion
}

data class LspCompletionItem(val label: String, val insertText: String, val detail: String?, val kind: Int)

class LspRequestException(val code: Int, message: String) : IOException("Language server error $code: $message")

/**
 * L14: a real language-server client -- JSON-RPC framing, the initialize handshake, versioned
 * full-text document sync, pushed diagnostics, completion, crash detection and restart -- driven by
 * [LspSessionMachine]. Transport-agnostic: [transportFactory] starts the server (a local process,
 * a Termux job, a test fake). What it does NOT do: choose or install a server, or touch the editor.
 *
 * Honest limits: DIAGNOSTICS is treated as negotiated because servers push `publishDiagnostics`
 * without declaring it; pull diagnostics are not used. Sync is full-text, not incremental.
 */
class LspClient(
    private val scope: CoroutineScope,
    private val rootUri: String,
    private val transportFactory: suspend () -> LspTransport,
    private val clientWants: Set<LspCapability> = setOf(LspCapability.COMPLETION, LspCapability.DIAGNOSTICS),
    private val requestTimeoutMs: Long = 10_000L,
    private val shutdownTimeoutMs: Long = 2_000L,
) {
    private class Doc(val languageId: String, @Volatile var version: Int, @Volatile var text: String)

    private val _state = MutableStateFlow(LspSessionState.NOT_STARTED)
    val state: StateFlow<LspSessionState> = _state.asStateFlow()
    private val _problems = MutableStateFlow<Map<String, LspDocumentProblems>>(emptyMap())
    val problems: StateFlow<Map<String, LspDocumentProblems>> = _problems.asStateFlow()

    @Volatile var negotiated: Set<LspCapability> = emptySet()
        private set
    /** Diagnostics dropped because they described an older version of a document. */
    @Volatile var staleDropped: Int = 0
        private set

    private val lock = Mutex()
    private val docs: MutableMap<String, Doc> = java.util.Collections.synchronizedMap(LinkedHashMap())
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()
    private var nextId = 1
    private var transport: LspTransport? = null
    private var pump: Job? = null
    private var stopping = false

    suspend fun start() = lock.withLock {
        check(_state.value == LspSessionState.NOT_STARTED) { "Already started (${_state.value})" }
        advance(LspSessionMachine.Event.Start)
        handshake()
    }

    /** Registers the document locally and, when a server is live, tells it. Safe while crashed: [restart] replays it. */
    suspend fun open(uri: String, languageId: String, text: String) = lock.withLock {
        val doc = Doc(languageId, 1, text)
        docs[uri] = doc
        publishProblems(uri, null)
        if (live()) notify("textDocument/didOpen", JSONObject().put("textDocument", textItem(uri, doc)))
    }

    suspend fun change(uri: String, text: String) = lock.withLock {
        val doc = docs[uri] ?: throw IllegalArgumentException("Document is not open: $uri")
        doc.version += 1
        doc.text = text
        _problems.update { it[uri]?.let { p -> it + (uri to p.copy(documentVersion = doc.version)) } ?: it }
        if (live()) notify(
            "textDocument/didChange",
            JSONObject().put("textDocument", JSONObject().put("uri", uri).put("version", doc.version))
                .put("contentChanges", JSONArray().put(JSONObject().put("text", text))),
        )
    }

    suspend fun close(uri: String) = lock.withLock {
        if (docs.remove(uri) == null) return@withLock
        _problems.update { it - uri }
        if (live()) notify("textDocument/didClose", JSONObject().put("textDocument", JSONObject().put("uri", uri)))
    }

    /** Needs a live server that declared completion. Position is zero-based, as in LSP. */
    suspend fun completion(uri: String, line: Int, character: Int): List<LspCompletionItem> {
        check(LspCapability.COMPLETION in negotiated) { "The language server did not offer completion" }
        check(live()) { "The language server is not running" }
        val reply = request(
            "textDocument/completion",
            JSONObject().put("textDocument", JSONObject().put("uri", uri))
                .put("position", JSONObject().put("line", line).put("character", character)),
        )
        val result = reply.opt("result")
        val array = when (result) {
            is JSONArray -> result
            is JSONObject -> result.optJSONArray("items") ?: JSONArray()
            else -> JSONArray()
        }
        return (0 until minOf(array.length(), MAX_COMPLETIONS)).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val label = o.optString("label").ifEmpty { return@mapNotNull null }
            LspCompletionItem(label, o.optString("insertText").ifEmpty { label }, o.optString("detail").ifEmpty { null }, o.optInt("kind", 0))
        }
    }

    /** Kills a live (or hung) server if need be, starts a new one and replays every open document at its current version. */
    suspend fun restart() = lock.withLock {
        if (_state.value == LspSessionState.READY || _state.value == LspSessionState.DEGRADED) {
            closeTransport()
            crashed()
        }
        check(_state.value == LspSessionState.CRASHED) { "Nothing to restart from ${_state.value}" }
        advance(LspSessionMachine.Event.RestartRequested)
        advance(LspSessionMachine.Event.RestartSucceeded)
        handshake()
    }

    suspend fun stop() = lock.withLock {
        stopping = true
        if (live()) {
            try { withTimeout(shutdownTimeoutMs) { rawRequest("shutdown", null) }; notify("exit", null) } catch (_: Exception) { }
        }
        closeTransport()
        _problems.value = emptyMap()
        if (_state.value != LspSessionState.STOPPED && _state.value != LspSessionState.NOT_STARTED) {
            if (LspSessionMachine.apply(_state.value, LspSessionMachine.Event.Stop) is LspSessionMachine.Result.Advanced) _state.value = LspSessionState.STOPPED
        }
    }

    // ---- internals -------------------------------------------------------------------------

    private fun live() = _state.value == LspSessionState.READY || _state.value == LspSessionState.DEGRADED

    private suspend fun handshake() {
        stopping = false
        try {
            val t = transportFactory()
            transport = t
            pump = scope.launch { pumpLoop(t) }
            val init = JSONObject()
                .put("processId", JSONObject.NULL)
                .put("rootUri", rootUri)
                .put("capabilities", JSONObject().put("textDocument", JSONObject()
                    .put("synchronization", JSONObject().put("didSave", false))
                    .put("publishDiagnostics", JSONObject().put("versionSupport", true))
                    .put("completion", JSONObject().put("completionItem", JSONObject().put("snippetSupport", false)))))
            val reply = withTimeout(requestTimeoutMs) { rawRequest("initialize", init) }
            reply.optJSONObject("error")?.let { throw LspRequestException(it.optInt("code"), it.optString("message")) }
            negotiated = LspSessionMachine.negotiate(clientWants, declared(reply.optJSONObject("result")?.optJSONObject("capabilities")))
            advance(LspSessionMachine.Event.ServerRespondedToInitialize(negotiated))
            notify("initialized", JSONObject())
            advance(LspSessionMachine.Event.InitializedNotificationSent)
            for ((uri, doc) in synchronized(docs) { docs.entries.map { it.key to it.value } }) notify("textDocument/didOpen", JSONObject().put("textDocument", textItem(uri, doc)))
        } catch (failure: Throwable) {
            if (failure is CancellationException && failure !is TimeoutCancellationException) throw failure
            closeTransport()
            if (_state.value != LspSessionState.CRASHED) crashed()
            throw if (failure is TimeoutCancellationException) IOException("The language server did not answer initialize", failure) else failure
        }
    }

    private fun declared(caps: JSONObject?): Set<LspCapability> {
        val out = mutableSetOf(LspCapability.DIAGNOSTICS)
        if (caps == null) return out
        fun has(key: String) = caps.has(key) && caps.opt(key).let { it != JSONObject.NULL && it != false }
        if (has("completionProvider")) out += LspCapability.COMPLETION
        if (has("hoverProvider")) out += LspCapability.HOVER
        if (has("definitionProvider")) out += LspCapability.GO_TO_DEFINITION
        if (has("referencesProvider")) out += LspCapability.FIND_REFERENCES
        if (has("renameProvider")) out += LspCapability.RENAME
        if (has("documentFormattingProvider")) out += LspCapability.FORMATTING
        if (has("codeActionProvider")) out += LspCapability.CODE_ACTIONS
        if (has("signatureHelpProvider")) out += LspCapability.SIGNATURE_HELP
        if (has("documentSymbolProvider")) out += LspCapability.DOCUMENT_SYMBOLS
        if (has("workspaceSymbolProvider")) out += LspCapability.WORKSPACE_SYMBOLS
        return out
    }

    /** Sends a request and waits, degrading the session (not killing it) on a timeout. */
    private suspend fun request(method: String, params: JSONObject?): JSONObject {
        val reply = try {
            withTimeout(requestTimeoutMs) { rawRequest(method, params) }
        } catch (e: TimeoutCancellationException) {
            if (_state.value == LspSessionState.READY) advance(LspSessionMachine.Event.RequestFailed)
            throw IOException("The language server did not answer $method in time", e)
        }
        if (_state.value == LspSessionState.DEGRADED) advance(LspSessionMachine.Event.Recovered)
        reply.optJSONObject("error")?.let { throw LspRequestException(it.optInt("code"), it.optString("message")) }
        return reply
    }

    private suspend fun rawRequest(method: String, params: JSONObject?): JSONObject {
        val id = nextId++
        val waiter = CompletableDeferred<JSONObject>()
        pending[id] = waiter
        try {
            send(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).apply { params?.let { put("params", it) } })
            return waiter.await()
        } catch (e: CancellationException) {
            pending.remove(id)
            runCatching { send(JSONObject().put("jsonrpc", "2.0").put("method", "\$/cancelRequest").put("params", JSONObject().put("id", id))) }
            throw e
        } finally {
            pending.remove(id)
        }
    }

    private suspend fun notify(method: String, params: JSONObject?) =
        send(JSONObject().put("jsonrpc", "2.0").put("method", method).apply { params?.let { put("params", it) } })

    private suspend fun send(message: JSONObject) {
        val t = transport ?: throw IOException("No language server connection")
        t.write(LspFraming.encode(message))
    }

    private fun textItem(uri: String, doc: Doc) = JSONObject()
        .put("uri", uri).put("languageId", doc.languageId).put("version", doc.version).put("text", doc.text)

    private suspend fun pumpLoop(t: LspTransport) {
        var reason = "The language server closed the connection"
        try {
            val reader = LspFraming.Reader(t)
            while (true) {
                val message = reader.next() ?: break
                handle(message)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reason = e.message ?: reason
        }
        if (transport !== t || stopping) return
        // The stream ended on its own: a crash, not a stop.
        transport = null
        val error = IOException(reason)
        pending.values.forEach { it.completeExceptionally(error) }
        runCatching { t.close() }
        if (live() || _state.value == LspSessionState.STARTING || _state.value == LspSessionState.NEGOTIATING) crashed()
    }

    private suspend fun handle(m: JSONObject) {
        val method = m.optString("method").ifEmpty { null }
        val id = m.opt("id")
        when {
            method == null && id is Int -> pending.remove(id)?.complete(m)
            method == null && id is Long -> pending.remove(id.toInt())?.complete(m)
            method == "textDocument/publishDiagnostics" -> m.optJSONObject("params")?.let { onDiagnostics(it) }
            method != null && id != null && id != JSONObject.NULL -> answerServerRequest(method, id, m.optJSONObject("params"))
            else -> Unit // other notifications (logMessage, progress, telemetry) are not acted on or forwarded anywhere
        }
    }

    private suspend fun answerServerRequest(method: String, id: Any, params: JSONObject?) {
        val reply = JSONObject().put("jsonrpc", "2.0").put("id", id)
        when (method) {
            "workspace/configuration" -> reply.put("result", JSONArray().apply { repeat(params?.optJSONArray("items")?.length() ?: 0) { put(JSONObject.NULL) } })
            "window/workDoneProgress/create", "client/registerCapability", "client/unregisterCapability", "window/showMessageRequest" ->
                reply.put("result", JSONObject.NULL)
            else -> reply.put("error", JSONObject().put("code", -32601).put("message", "Method not supported by this client"))
        }
        runCatching { send(reply) }
    }

    private fun onDiagnostics(p: JSONObject) {
        val uri = p.optString("uri")
        val doc = docs[uri] ?: return
        val version = if (p.has("version") && !p.isNull("version")) p.optInt("version") else null
        if (version != null && version < doc.version) { staleDropped++; return }
        if (version != null && version > doc.version) { staleDropped++; return }
        val items = p.optJSONArray("diagnostics") ?: JSONArray()
        val parsed = (0 until minOf(items.length(), MAX_DIAGNOSTICS)).mapNotNull { i ->
            val d = items.optJSONObject(i) ?: return@mapNotNull null
            val r = d.optJSONObject("range") ?: return@mapNotNull null
            val s = r.optJSONObject("start") ?: return@mapNotNull null
            val e = r.optJSONObject("end") ?: return@mapNotNull null
            LspDiagnostic(s.optInt("line"), s.optInt("character"), e.optInt("line"), e.optInt("character"),
                d.optInt("severity", 0), d.optString("message"), d.optString("source").ifEmpty { null }, d.opt("code")?.takeIf { it != JSONObject.NULL }?.toString())
        }
        _problems.update { it + (uri to LspDocumentProblems(uri, version, doc.version, parsed)) }
    }

    private fun publishProblems(uri: String, items: List<LspDiagnostic>?) {
        if (items == null) _problems.update { it - uri }
    }

    private fun closeTransport() {
        stopping = true
        val t = transport
        transport = null
        pump?.cancel()
        pump = null
        pending.values.forEach { it.completeExceptionally(IOException("The language server connection was closed")) }
        runCatching { t?.close() }
    }

    private fun crashed() {
        _problems.value = emptyMap()
        negotiated = emptySet()
        advance(LspSessionMachine.Event.ProcessCrashed)
    }

    private fun advance(event: LspSessionMachine.Event) {
        when (val r = LspSessionMachine.apply(_state.value, event)) {
            is LspSessionMachine.Result.Advanced -> _state.value = r.state
            is LspSessionMachine.Result.Rejected -> Unit // a late event from a connection we have already left; ignored by design
        }
    }

    private companion object {
        const val MAX_COMPLETIONS = 200
        const val MAX_DIAGNOSTICS = 500
    }
}
