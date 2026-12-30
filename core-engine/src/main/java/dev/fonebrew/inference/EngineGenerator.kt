package dev.fonebrew.inference

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.loop.StreamingGenerator
import kotlinx.coroutines.flow.collect
import java.util.UUID
import dev.fonebrew.domain.text.Thinking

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
        var again = if (whenFree == null) 0 else ASKED_AGAIN
        while (true) {
            try {
                engine.generate(messages, SamplingParams()).collect {
                    sb.append(it.text)
                    onDelta(it.text)
                }
                break
            } catch (e: ModelTakenException) {
                // A chat took the model halfway. Half an answer is no step, so it is asked for again.
                if (again-- <= 0) throw e
                sb.clear(); onDelta("\n\n")
                kotlinx.coroutines.delay(SETTLE_MS); whenFree?.invoke()
            }
        }
        // A step hands its answer to the next one, and a gateway reads how it starts.
        return Thinking.answer(sb.toString()).trim()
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
