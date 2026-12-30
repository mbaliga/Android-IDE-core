package dev.fonebrew.ui.search

import dev.fonebrew.data.GenerationStatus
import dev.fonebrew.di.AppContainer
import dev.fonebrew.domain.ask.Ask
import dev.fonebrew.domain.ask.AskSource
import dev.fonebrew.domain.council.Generator
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.docs.roughTokens
import dev.fonebrew.domain.loop.StreamingGenerator
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.text.Thinking
import dev.fonebrew.inference.EngineGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Where a question stands. */
sealed interface AskState {
    data object Looking : AskState
    /** Nothing here bears on it, so no model was asked. */
    data object NothingFound : AskState
    data class Failed(val reason: String) : AskState
    /** [text] so far, the places it was given, and the model writing it. */
    data class Answer(val text: String, val given: List<AskSource>, val model: ModelSpec, val done: Boolean) : AskState {
        /** What to show under it: the places it names, or everything it was given when it names none. */
        val sources: List<AskSource> get() = Ask.named(text, given).ifEmpty { given }
        val named: Boolean get() = Ask.named(text, given).isNotEmpty()
    }
}

/** Looks a question up on this phone, then has the chat's own model answer from what was found. */
class Answerer(
    val model: Flow<ModelSpec?>,
    private val current: () -> ModelSpec?,
    private val busy: () -> Boolean,
    private val find: suspend (question: String, budget: Int) -> List<AskSource>,
    private val generator: (ModelSpec) -> Generator?,
) {
    fun answer(question: String): Flow<AskState> = channelFlow {
        val spec = current() ?: run { send(AskState.Failed("Choose a model in Chat first, then ask again.")); return@channelFlow }
        // One model runs at a time on a phone, and the chat got there first.
        if (busy()) { send(AskState.Failed("Your model is still answering in a chat. Ask again when it has finished.")); return@channelFlow }
        send(AskState.Looking)
        try {
            val given = find(question, Grounding.budget(spec.contextWindow, roughTokens(question) + roughTokens(Ask.SYSTEM)))
            if (given.isEmpty()) { send(AskState.NothingFound); return@channelFlow }
            val writer = generator(spec) ?: run { send(AskState.Failed("${spec.displayName} can't run right now.")); return@channelFlow }
            send(AskState.Answer("", given, spec, done = false))
            val prompt = Ask.prompt(question, given)
            val text = if (writer is StreamingGenerator) {
                val soFar = StringBuilder()
                writer.stream(Ask.SYSTEM, prompt) { soFar.append(it); send(AskState.Answer(Thinking.answer(soFar.toString()), given, spec, done = false)) }
            } else {
                writer.complete(Ask.SYSTEM, prompt)
            }
            send(if (text.isBlank()) AskState.Failed("${spec.displayName} stopped without an answer.") else AskState.Answer(text, given, spec, done = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            send(AskState.Failed(dev.fonebrew.domain.net.Trouble.of(e, "The model stopped before it finished.")))
        }
    }

    companion object {
        fun from(c: AppContainer): Answerer {
            fun spec(id: String?): ModelSpec? = id?.let { c.modelRegistry.byId(it) }?.takeIf { c.engineProvider.isRunnable(it) }
            return Answerer(
                // The chat says which model it settled on, which can be one nobody has picked by hand yet.
                model = c.generationStatus.state.map { spec(it.activeModelId ?: c.sessionStore.activeModelId.value) }.distinctUntilChanged(),
                current = { spec(c.generationStatus.state.value.activeModelId ?: c.sessionStore.activeModelId.value) },
                busy = { c.generationStatus.state.value.phase != GenerationStatus.Phase.IDLE },
                find = c.askEverything::find,
                generator = { s -> c.engineProvider.engineFor(s)?.let { e -> EngineGenerator(e, s.modelPath, s.contextWindow, markCut = true, counted = { c.countCloud(s, e, "search") }) } },
            )
        }
    }
}
