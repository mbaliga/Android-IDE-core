package dev.fonebrew.data.incognito

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.inference.InferenceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The one chat that is never written down. Its words live in this object and nowhere else, and [close]
 * lets go of them. It is kept out of the chats, the search index, the run records, the copies, the
 * widgets and the watch by never being handed to any of them: there is no store here to write to, and
 * nothing that reads this apart from its own screen. Android taking the app down ends it too.
 *
 * What a cloud model used is still counted, as amounts with no words, through [count].
 */
class IncognitoChat(
    private val scope: CoroutineScope,
    private val modelOf: (String) -> ModelSpec?,
    private val engineFor: (ModelSpec) -> InferenceEngine?,
    /** Why a model on this phone can't be asked just now, such as another chat's answer still being written. */
    private val busy: () -> String?,
    private val keepAlive: (Boolean) -> Unit,
    private val count: suspend (ModelSpec, InferenceEngine) -> Unit,
) {
    /** [model] is the name of what wrote it, for a report the person may want to send. */
    data class Turn(val mine: Boolean, val text: String, val stopped: Boolean = false, val model: String? = null)

    data class State(
        val modelId: String?,
        val turns: List<Turn> = emptyList(),
        val draft: String = "",
        /** The answer so far; null when nothing is being written. */
        val writing: String? = null,
        val problem: String? = null,
    )

    private val _state = MutableStateFlow<State?>(null)
    /** Null when no incognito chat is open. */
    val state: StateFlow<State?> = _state.asStateFlow()

    private var job: Job? = null
    private var lastEngine: InferenceEngine? = null
    /** Goes up at each close, so an answer still unwinding from the last chat can't land in the next one. */
    @Volatile private var session = 0

    fun open(modelId: String?) { if (_state.value == null) _state.value = State(modelId) }

    fun draft(text: String) = change { it.copy(draft = text) }

    /** The next question goes to [modelId]. Everything said so far goes with it, so the screen says where that is. */
    fun use(modelId: String) = change { if (it.writing != null) it else it.copy(modelId = modelId, problem = null) }

    fun send() {
        val s = _state.value ?: return
        val text = s.draft.trim()
        if (text.isEmpty() || s.writing != null) return
        ask(s.copy(turns = s.turns + Turn(true, text), draft = ""))
    }

    /** Asks the last question again after a failure or a stop before any words. */
    fun again() { _state.value?.takeIf { it.writing == null && it.turns.lastOrNull()?.mine == true }?.let { ask(it) } }

    private fun ask(s: State) {
        val spec = s.modelId?.let(modelOf)
        val engine = spec?.let(engineFor)
        if (spec == null || engine == null) { _state.value = s.copy(problem = "Choose a model that can answer."); return }
        if (spec.isOnDevice) busy()?.let { _state.value = s.copy(problem = it); return }
        _state.value = s.copy(writing = "", problem = null)
        if (spec.isOnDevice) lastEngine = engine // kept when the next question goes elsewhere: it has still read the chat
        val mine = session
        job = scope.launch {
            val said = StringBuilder()
            var problem: String? = null
            keepAlive(true)
            try {
                engine.loadModel(spec.modelPath ?: "(dev)", spec.contextWindow)
                // No session paths: the engine may otherwise save its reading of the chat to a file.
                engine.generate(asked(s.turns), SamplingParams()).collect { t -> t.cut?.let { problem = it }; said.append(t.text); change(mine) { it.copy(writing = said.toString()) } }
                if (said.isBlank() && problem == null) problem = "It gave no answer. Try again."
            } catch (_: CancellationException) {
                stopped(said, mine, spec.displayName)
                return@launch
            } catch (t: Throwable) {
                problem = dev.fonebrew.domain.net.Trouble.of(t, "It couldn't answer. Try again.")
            } finally {
                keepAlive(false)
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { count(spec, engine) } }
            }
            change(mine) { it.copy(writing = null, problem = problem, turns = it.turns + answer(said, cut = problem != null, spec.displayName)) }
        }
    }

    private fun stopped(said: StringBuilder, mine: Int, by: String) = change(mine) { it.copy(writing = null, turns = it.turns + answer(said, cut = true, by)) }
    private fun answer(said: StringBuilder, cut: Boolean, by: String): List<Turn> = said.trim().toString().let { if (it.isEmpty()) emptyList() else listOf(Turn(false, it, cut, by)) }

    fun stop() { job?.cancel() }

    /** Ends the chat. What was said is let go of here, and a model on this phone is put away with what it had read. */
    fun close() {
        if (_state.value == null) return
        session++
        _state.value = null
        val writing = job
        val engine = lastEngine
        job = null; lastEngine = null
        writing?.cancel()
        if (engine != null) scope.launch { writing?.join(); runCatching { engine.unload() } }
    }

    private inline fun change(of: Int = session, f: (State) -> State) { if (of == session) _state.value?.let { _state.value = f(it) } }

    private fun asked(turns: List<Turn>): List<MessageNode> = turns.mapIndexed { i, t ->
        MessageNode("incognito-$i", if (i == 0) null else "incognito-${i - 1}", if (t.mine) Role.USER else Role.ASSISTANT, t.text, createdAt = i.toLong())
    }

    companion object {
        /** What the usage record files incognito cloud use under: every one of them, so none can be told apart. */
        const val USAGE_ID = "incognito"
    }
}
