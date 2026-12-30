package dev.fonebrew.data

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.domain.text.Thinking
import dev.fonebrew.inference.InferenceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Small jobs of writing for the app itself, such as a chat's name or what a branch came to, done by a model
 * on this phone. A chat always comes first: this waits for one and gives way to one. Never uses a cloud
 * model unless [write] is handed one, which only happens when a person picked it for that job.
 */
class OnPhoneWriter(
    private val models: () -> List<ModelSpec>,
    private val preferred: () -> String?,
    private val engineFor: (ModelSpec) -> InferenceEngine?,
    /** True while a chat is being answered. */
    private val chatBusy: Flow<Boolean>,
    /** Told of a cloud model's use, so it is counted like any other. */
    private val count: suspend (ModelSpec, InferenceEngine) -> Unit,
) {
    class Written(val text: String, val by: String)

    private val one = Mutex()

    /** The model that would do it: the one in use when that is here, or else the first on this phone. */
    fun here(): ModelSpec? = models().filter { it.isOnDevice && it.runtime != Runtime.ECHO_DEV && engineFor(it) != null }
        .let { l -> l.firstOrNull { it.id == preferred() } ?: l.firstOrNull() }

    /** Null when nobody can write it now, or a chat needed the model first. With [load] false, only a model that is already loaded is asked. */
    suspend fun write(prompt: String, maxTokens: Int, spec: ModelSpec? = null, load: Boolean = true, onTrouble: (Throwable) -> Unit = {}): Written? = one.withLock {
        val who = spec ?: here() ?: return null
        val engine = engineFor(who) ?: return null
        if (!load && who.runtime == Runtime.LOCAL_GGUF && !engine.isLoaded) return null
        chatBusy.first { !it }
        val said = StringBuilder()
        var gaveWay = false
        try {
            coroutineScope {
                val work = launch {
                    engine.loadWhenFree(who.modelPath ?: "(dev)", who.contextWindow)
                    engine.generate(listOf(MessageNode("write-0", null, Role.USER, prompt, createdAt = 0)), SamplingParams(temperature = 0.2f, topK = 1, maxTokens = maxTokens + if (who.isOnDevice) THINKING_ROOM else CLOUD_THINKING_ROOM))
                        .collect { said.append(it.text) }
                }
                val watch = launch { chatBusy.first { it }; gaveWay = true; work.cancel() }
                work.join(); watch.cancel()
            }
        } catch (e: CancellationException) { throw e } catch (e: Throwable) { onTrouble(e); return null } finally {
            if (!who.isOnDevice) runCatching { count(who, engine) }
        }
        if (gaveWay) null else Thinking.answer(said.toString()).trim().takeIf { it.isNotEmpty() }?.let { Written(it, who.displayName.removePrefix("\u2601").trim()) }
    }

    private companion object {
        /** Some small models think out loud first; without room for it the answer would be cut off. */
        const val THINKING_ROOM = 400
        const val CLOUD_THINKING_ROOM = 2_000
    }
}
