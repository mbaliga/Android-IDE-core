package dev.fonebrew.inference

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.loop.StreamingGenerator
import kotlinx.coroutines.flow.collect
import java.util.UUID
import dev.fonebrew.domain.text.Thinking
import dev.fonebrew.domain.tree.CutShort

/**
 * Adapts an [InferenceEngine] (on-device llama.cpp or a watched cloud provider) to
 * the workflow engine's [Generator] — the bridge that lets the council/workflow loop
 * (docs/design/council-workflows.md) run on real models. A node = {system, user};
 * we collect the streamed tokens into the completion text.
 *
 * [modelPath] is the GGUF path for a local engine (ignored by cloud/echo). Loading is
 * idempotent (one resident local model per device).
 */
class EngineGenerator(
    private val engine: InferenceEngine,
    private val modelPath: String?,
    /** How much the model was set up to read at once; null keeps the engine's own default. */
    private val contextWindow: Int? = null,
    /** For work that goes on out of sight: returns when the phone's one place for a model is free. Null for something a person waits for. */
    private val whenFree: (suspend () -> Unit)? = null,
    /** Says at the end of the text that it isn't all of it, where that is so. For words a person or another step reads, not for a list that is taken apart. */
    private val markCut: Boolean = false,
    /** Told after each answer, however it ended: a cloud model's was paid for. */
    private val counted: (suspend () -> Unit)? = null,
) : StreamingGenerator {

    override suspend fun stream(system: String, user: String, onDelta: suspend (String) -> Unit): String {
        whenFree?.invoke()
        if (!engine.isLoaded) {
            if (whenFree != null) engine.loadWhenFree(modelPath ?: "", contextWindow ?: InferenceEngine.DEFAULT_CONTEXT)
            else if (contextWindow != null) engine.loadModel(modelPath ?: "", contextWindow) else engine.loadModel(modelPath ?: "")
        }
        val messages = buildList {
            if (system.isNotBlank()) add(node(Role.SYSTEM, system))
            add(node(Role.USER, user))
        }
        val sb = StringBuilder()
        var cut: String? = null
        var again = if (whenFree == null) 0 else ASKED_AGAIN
        while (true) {
            try {
                engine.generate(messages, SamplingParams()).collect {
                    if (it.cut != null) { cut = it.cut; return@collect }
                    sb.append(it.text)
                    onDelta(it.text)
                }
                break
            } catch (e: ModelTakenException) {
                // A chat took the model halfway. Half an answer is no step, so it is asked for again.
                if (again-- <= 0) throw e
                sb.clear(); onDelta("\n\n")
                kotlinx.coroutines.delay(SETTLE_MS); whenFree?.invoke()
            } finally {
                counted?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { it() } } }
            }
        }
        // A step hands its answer to the next one, and a gateway reads how it starts.
        val answer = Thinking.answer(sb.toString()).trim()
        return cut?.let {
            if (answer.isEmpty()) throw IllegalStateException(it)
            if (markCut) CutShort.marked(answer, it) else answer
        } ?: answer
    }

    private companion object { const val ASKED_AGAIN = 20; const val SETTLE_MS = 1_500L }

    private fun node(role: Role, content: String) = MessageNode(
        id = UUID.randomUUID().toString(),
        parentId = null,
        role = role,
        content = content,
        modelId = null,
        createdAt = System.currentTimeMillis(),
    )
}
