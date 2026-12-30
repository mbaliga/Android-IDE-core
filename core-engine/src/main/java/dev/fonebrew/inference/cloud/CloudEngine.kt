package dev.fonebrew.inference.cloud

import dev.fonebrew.core_engine.BuildConfig
import dev.fonebrew.data.net.NearbyHttp
import dev.fonebrew.domain.GeneratedToken
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.cloud.AskingStyle
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.cloud.ServerAddress
import dev.fonebrew.domain.cloud.Source
import dev.fonebrew.domain.cost.UsageAccumulator
import dev.fonebrew.domain.cost.UsageReport
import dev.fonebrew.domain.cost.UseMeter
import dev.fonebrew.domain.inspect.ProviderLogprobs
import dev.fonebrew.domain.stream.pieces
import dev.fonebrew.inference.InferenceEngine
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/**
 * Base for cloud-backed engines. Streams tokens over Server-Sent Events; provider
 * specifics (request shape, how a delta is pulled from an event) are the subclass's
 * job.
 *
 * How sure the model was of each token is asked for only when [wantsLogprobs] says the owner
 * is looking, and only of the kinds that document an answer ([asksForLogprobs]). A model that
 * refuses the question is asked again without it, once, and not asked it again.
 * Token counts are a coarse chars/4 estimate since the provider exposes no
 * tokenizer.
 */
abstract class CloudEngine(
    protected val provider: CloudProvider,
    protected val apiKey: String,
) : InferenceEngine {

    override val tokenizerId: String = "cloud:${provider.model}"
    override val supportsLogprobs: Boolean get() = asksForLogprobs && wantsLogprobs() && !refused

    /** Whether the owner has the confidence view on. Set by [CloudEngineFactory]. */
    var wantsLogprobs: () -> Boolean = { false }

    /** Whether this kind of provider documents a way to ask how sure the model was. */
    protected open val asksForLogprobs: Boolean = false

    /** How this provider wants its answers asked for, until it refuses that. */
    protected open val ownStyle: AskingStyle = AskingStyle.USUAL
    protected val style: AskingStyle get() = if (refusalKey in REFUSED_STYLE) AskingStyle.PLAIN else ownStyle

    private val refusalKey get() = "${provider.baseUrl} ${provider.model}"
    private val refused: Boolean get() = refusalKey in REFUSED_LOGPROBS
    override val supportsSamplingParams: Boolean = provider.kind.supportsSampling
    override val isLoaded: Boolean = true

    override suspend fun loadModel(modelPath: String, contextSize: Int) = Unit
    override suspend fun unload() = Unit

    /** Coarse estimate (~4 chars/token); the provider gives no tokenizer. */
    override suspend fun countTokens(text: String): Int =
        ceil(text.length / 4.0).toInt()

    protected val client: OkHttpClient = NearbyHttp.client(
        provider.baseUrl,
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            // Between two pieces, not for the whole answer. A computer at home may read a long prompt for many minutes.
            .readTimeout(if (ServerAddress.keyOptional(provider.baseUrl)) 30 else 5, TimeUnit.MINUTES)
            .build(),
    )

    /**
     * The usage reported by the most recent [generate] stream (Cost epic, P1). Provider-reported
     * token counts captured live from the SSE events via [usageOf]; [UsageReport.ZERO] until a
     * turn reports any. Surfacing this into the per-turn Cost display is the runtime follow-on.
     */
    @Volatile
    var lastUsage: UsageReport = UsageReport.ZERO
        private set

    /**
     * Parse provider-reported usage out of one SSE event, or null if it carries none. Subclasses
     * override per their response shape (e.g. `ProviderUsage.fromAnthropic`). Default: no capture.
     */
    protected open fun usageOf(type: String?, data: String): UsageReport? = null

    /**
     * The sources a server-side web search tool surfaced during the most recent [generate]
     * stream (W2). Provider-reported, captured live from the SSE events via [sourcesOf]; empty
     * until a turn reports any, reset at the start of every [generate] call.
     */
    @Volatile
    var lastSources: List<Source> = emptyList()
        private set

    /**
     * Parse zero or more search-result sources out of one SSE event, or null if it carries none
     * (i.e. this event isn't a sources-bearing one at all). Subclasses override per their
     * response shape (e.g. Anthropic's `content_block_start` / `web_search_tool_result`).
     * Default: no capture.
     */
    protected open fun sourcesOf(type: String?, data: String): List<Source>? = null

    /**
     * Whether the most recent [generate] stream was paused by the provider mid-turn (W2 — e.g.
     * Anthropic's server-side search loop hitting its cap, `stop_reason:"pause_turn"`). Reset at
     * the start of every [generate] call; latched true the moment [isPaused] reports it once.
     */
    @Volatile
    var wasPaused: Boolean = false
        private set

    /**
     * True when this SSE event marks a provider-side pause (not a normal end-of-stream).
     * Subclasses override per their response shape. Default: never paused.
     */
    protected open fun isPaused(type: String?, data: String): Boolean = false

    /** Why this event says the answer ends here although the model wasn't done, or null. */
    protected open fun cutOf(type: String?, data: String): String? = null

    /** The owner's monthly limit for this provider, and the count it is held against. Set by [CloudEngineFactory]. */
    var meter: UseMeter? = null

    override fun generate(
        messages: List<MessageNode>,
        params: SamplingParams,
        sessionLoadPath: String?,
        sessionSavePath: String?,
    ): Flow<GeneratedToken> = pieces {
        meter?.check() // before anything leaves the phone
        ServerAddress.refusal(provider.baseUrl)?.let { error(it) }
        var asking = supportsLogprobs
        var said = false
        var letters = 0L
        val usage = UsageAccumulator()
        lastUsage = UsageReport.ZERO
        val sources = mutableListOf<Source>()
        lastSources = emptyList()
        wasPaused = false
        var source: EventSource? = null
        var cut: String? = null
        fun end() { cut?.let { trySend(GeneratedToken("", cut = it)) }; close() }
        lateinit var ask: () -> Unit
        val listener = object : EventSourceListener() {
            override fun onEvent(es: EventSource, id: String?, type: String?, data: String) {
                runCatching { usageOf(type, data) }
                    .onFailure { logSseParseFailure("usageOf", type, it) }
                    .getOrNull()?.let {
                        usage.merge(it); lastUsage = usage.current
                    }
                runCatching { sourcesOf(type, data) }
                    .onFailure { logSseParseFailure("sourcesOf", type, it) }
                    .getOrNull()?.let { found ->
                        mergeSourcesByUrl(sources, found)
                        lastSources = sources.toList()
                    }
                if (runCatching { isPaused(type, data) }
                        .onFailure { logSseParseFailure("isPaused", type, it) }
                        .getOrDefault(false)
                ) {
                    wasPaused = true
                }
                // A provider can report a failure *inside* a 200 stream (overload, quota, safety).
                // Without this the stream just ended and the user saw a silently truncated reply.
                val streamError = runCatching { streamErrorOf(type, data) }.getOrNull()
                if (streamError != null) {
                    close(IllegalStateException(ProviderSaid.midway(provider.displayName, redact(streamError))))
                    return
                }
                runCatching { cutOf(type, data) }.onFailure { logSseParseFailure("cutOf", type, it) }.getOrNull()?.let { cut = it }
                if (isDone(type, data)) {
                    end()
                    return
                }
                val text = runCatching { parseDelta(type, data) }
                    .onFailure { logSseParseFailure("parseDelta", type, it) }
                    .getOrNull()
                if (text.isNullOrEmpty()) return
                said = true
                letters += text.length
                val tokens = if (!asking) null else runCatching { tokensOf(data, text) }
                    .onFailure { logSseParseFailure("tokensOf", type, it) }
                    .getOrNull()
                (tokens ?: listOf(GeneratedToken(text))).forEach { trySend(it) }
            }

            override fun onClosed(es: EventSource) {
                end()
            }

            override fun onFailure(es: EventSource, t: Throwable?, response: Response?) {
                // Providers may echo (part of) the submitted key in a 401 body; never let it
                // reach the exception message (and from there the UI or a log).
                val detail = response?.let { r ->
                    runCatching { r.body?.string() }.getOrNull()?.let { redact(it) }?.take(500)
                }
                if (asking && !said && ProviderLogprobs.refusesLogprobs(response?.code, detail)) {
                    REFUSED_LOGPROBS += refusalKey
                    asking = false
                    ask()
                    return
                }
                if (!said && style != AskingStyle.PLAIN && provider.kind == ProviderKind.OPENAI_COMPATIBLE && AskingStyle.refused(response?.code, detail)) {
                    REFUSED_STYLE += refusalKey
                    ask()
                    return
                }
                if (response == null && t is IOException && ServerAddress.keyOptional(provider.baseUrl) && !said) {
                    close(IllegalStateException(ServerAddress.silent(provider.baseUrl), t))
                    return
                }
                close(ProviderSaid.failed(provider.displayName, response?.code, detail, t))
            }
        }
        ask = { source = EventSources.createFactory(client).newEventSource(buildRequest(messages, params, asking), listener) }
        ask()
        // Counted however the stream ends: a reply that was stopped halfway was still paid for.
        awaitClose { source?.cancel(); meter?.used(atLeast(usage.current, messages, letters)) }
    }

    /** Most say what was used only at the very end. One that was stopped before it is counted by what came, as the chat's own record is. */
    private fun atLeast(told: UsageReport, messages: List<MessageNode>, letters: Long): UsageReport {
        val out = (letters + 3) / 4
        if (letters == 0L || told.outputTokens >= out / 2 && told.inputTokens > 0) return told
        return told.copy(inputTokens = maxOf(told.inputTokens, messages.sumOf { it.content.length + 3L } / 4), outputTokens = maxOf(told.outputTokens, out))
    }

    /** [askLogprobs] is only ever true where [asksForLogprobs] is. */
    protected abstract fun buildRequest(messages: List<MessageNode>, params: SamplingParams, askLogprobs: Boolean): Request

    /** One event's text as tokens that say how sure the model was, where the event carries that. */
    protected open fun tokensOf(data: String, text: String): List<GeneratedToken> = listOf(GeneratedToken(text))

    /** True when this event marks end-of-stream. Default: OpenAI's "[DONE]". */
    protected open fun isDone(type: String?, data: String): Boolean = data.trim() == "[DONE]"

    /**
     * A provider-reported failure carried by one SSE event of an otherwise-200 stream (e.g.
     * Anthropic's `event: error`), as a short human message, or null if this isn't an error
     * event. Subclasses override per their response shape. Default: none.
     */
    protected open fun streamErrorOf(type: String?, data: String): String? = null

    /** Extract the text chunk from one SSE event, or null if it carries none. */
    protected abstract fun parseDelta(type: String?, data: String): String?

    /**
     * Debug-only visibility into a swallowed SSE parse failure — [usageOf] and [parseDelta]
     * stay tolerant of malformed/unexpected provider events (still return null, still never
     * crash or surface to the user), but silently eating every exception made provider drift
     * indistinguishable from a quiet stream. Release builds stay silent.
     */
    private fun logSseParseFailure(fn: String, type: String?, t: Throwable) {
        if (BuildConfig.DEBUG) {
            // Logging must never be able to kill the stream (a JVM test's android.util.Log stub
            // throws "not mocked"); the failure being logged is already tolerated above.
            runCatching {
                android.util.Log.w("Fonebrew", "CloudEngine.$fn failed on event type=$type: ${redact(t.toString())}")
            }
        }
    }

    /** Strip this engine's API key from any string headed for a message or a log line. */
    private fun redact(text: String): String =
        if (apiKey.isBlank()) text else text.replace(apiKey, "[redacted-key]")

    private companion object {
        /** The models that refused to say how sure they were, for as long as the app is running. */
        val REFUSED_LOGPROBS: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        val REFUSED_STYLE: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    }
}

/**
 * Append [found] onto [into] in place, skipping any source whose `url` already appears in
 * [into] (from an earlier SSE event on the same turn). A provider (Gemini's grounding metadata
 * is documented as arriving cumulatively across chunks) can re-report the same source on more
 * than one event; without this, [CloudEngine.lastSources] — and the sources footer it feeds —
 * would show duplicate rows for one result. Factored out of [CloudEngine.generate] so the merge
 * behaviour is unit-testable without standing up an SSE stream.
 */
internal fun mergeSourcesByUrl(into: MutableList<Source>, found: List<Source>) {
    val existingUrls = into.mapTo(mutableSetOf()) { it.url }
    for (s in found) {
        if (existingUrls.add(s.url)) into.add(s)
    }
}
