// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.GeneratedToken
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.choose.Picked
import dev.fonebrew.domain.choose.Seat
import dev.fonebrew.domain.choose.SeatPicker
import dev.fonebrew.domain.choose.ToAnswer
import dev.fonebrew.domain.choose.Verdict
import dev.fonebrew.domain.choose.WhoAnswers
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.inference.InferenceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transformWhile

/**
 * Lets a model on this phone choose which model answers: a chat's next message, a step of a loop that names
 * no model, or a piece of work for the agent. Off until it is turned on. Turning it on lets in the models on
 * this phone and nothing else; each cloud model is let in by hand, and by default is asked about each time.
 */
class Chooser(
    context: Context,
    private val models: () -> List<ModelSpec>,
    private val sizeOf: (ModelSpec) -> Long?,
    private val engineFor: (ModelSpec) -> InferenceEngine?,
) {
    /** [out] are the models kept out, [cloudIn] the cloud ones let in, [goodAt] what the person wrote about each. */
    data class Choices(
        val on: Boolean = false,
        val askFirst: Boolean = true,
        val out: Set<String> = emptySet(),
        val cloudIn: Set<String> = emptySet(),
        val goodAt: Map<String, String> = emptyMap(),
    ) {
        fun lets(s: Seat): Boolean = if (s.cloud) s.modelId in cloudIn else s.modelId !in out
    }

    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.chooser", Context.MODE_PRIVATE)
    private val _choices = MutableStateFlow(
        Choices(
            prefs.getBoolean("on", false), prefs.getBoolean("ask", true),
            prefs.getStringSet("out", emptySet()).orEmpty().toSet(), prefs.getStringSet("cloud", emptySet()).orEmpty().toSet(),
            prefs.all.keys.filter { it.startsWith(GOOD_AT) }.associate { it.removePrefix(GOOD_AT) to prefs.getString(it, "").orEmpty() },
        ),
    )
    val choices: StateFlow<Choices> = _choices.asStateFlow()

    /** Every model that could take part, let in or not, those on this phone first. */
    fun everyone(): List<Seat> = models().filter { it.runtime != Runtime.ECHO_DEV && engineFor(it) != null }.sortedBy { !it.isOnDevice }.map { s ->
        val name = s.displayName.removePrefix("☁").trim()
        Seat(
            s.id, name, !s.isOnDevice, _choices.value.goodAt[s.id] ?: WhoAnswers.usualWork(name, !s.isOnDevice, sizeOf(s)),
            // A model needs room for its own answer too.
            s.supportsVision, s.supportsSearch, s.contextWindow - minOf(1_024, s.contextWindow / 4),
        )
    }

    fun mayAnswer(s: Seat): Boolean = _choices.value.lets(s)

    fun seats(): List<Seat> = everyone().filter(::mayAnswer)

    /** True when there is a choice to make at all. */
    fun ready(): Boolean = _choices.value.on && seats().size > 1

    /** Who stands in where one fixed model is asked for: the first on this phone, and never one in the cloud, which nobody would have been asked about. */
    fun standIn(): ModelSpec? = seats().firstOrNull { !it.cloud }?.let { s -> models().firstOrNull { it.id == s.modelId } }

    fun spec(v: Verdict): ModelSpec? = v.seat?.let { s -> models().firstOrNull { it.id == s.modelId } }

    suspend fun choose(q: ToAnswer): Verdict = WhoAnswers.choose(q, seats(), picker())

    /** The model that chooses: whichever is loaded already, so nothing is put away to ask it, or else [WhoAnswers.whichSorts]. */
    fun whoChooses(): ModelSpec? {
        val here = models().filter { it.runtime == Runtime.LOCAL_GGUF && engineFor(it) != null }
        return here.firstOrNull { engineFor(it)?.let { e -> e.isLoaded && e.tokenizerId.endsWith(":" + it.modelPath?.substringAfterLast('/')) } == true }
            ?: WhoAnswers.whichSorts(here.map { sizeOf(it) ?: 0L })?.let(here::get)
    }

    private fun picker(): SeatPicker? {
        val who = whoChooses() ?: return null
        val engine = engineFor(who) ?: return null
        return SeatPicker { question, among ->
            try {
                engine.loadModel(who.modelPath ?: "(dev)", who.contextWindow)
                OnPhonePicker(engine, who.displayName).pick(question, among)
            } catch (e: CancellationException) { throw e } catch (_: Throwable) { null }
        }
    }

    fun setOn(on: Boolean) = save(_choices.value.copy(on = on))
    fun setAskFirst(ask: Boolean) = save(_choices.value.copy(askFirst = ask))
    fun let(s: Seat, take: Boolean) = _choices.value.let { c ->
        save(if (s.cloud) c.copy(cloudIn = if (take) c.cloudIn + s.modelId else c.cloudIn - s.modelId) else c.copy(out = if (take) c.out - s.modelId else c.out + s.modelId))
    }
    fun describe(s: Seat, goodAt: String) = save(_choices.value.let { it.copy(goodAt = if (goodAt.isBlank()) it.goodAt - s.modelId else it.goodAt + (s.modelId to goodAt.trim())) })

    private fun save(c: Choices) {
        _choices.value = c
        prefs.edit().apply {
            putBoolean("on", c.on); putBoolean("ask", c.askFirst); putStringSet("out", c.out); putStringSet("cloud", c.cloudIn)
            prefs.all.keys.filter { it.startsWith(GOOD_AT) }.forEach { remove(it) }
            c.goodAt.forEach { (id, w) -> putString(GOOD_AT + id, w) }
        }.apply()
    }

    companion object {
        /** Stands for "whoever this phone chooses" where a model's id is asked for. */
        const val MODEL_ID = "phone-chooses"
        private const val GOOD_AT = "goodAt:"
    }
}

/** Asks a loaded model for a number and nothing else, and reads how sure it was of the one it gave. */
class OnPhonePicker(
    private val engine: InferenceEngine,
    private val name: String,
    /** Every piece as it comes, for a test to look at. */
    private val heard: (GeneratedToken) -> Unit = {},
) : SeatPicker {
    override suspend fun pick(question: String, among: Int): Picked? {
        val said = StringBuilder()
        var sure: Double? = null
        engine.generate(
            listOf(MessageNode("choose-0", null, Role.USER, question, createdAt = 0)),
            SamplingParams(temperature = 0f, topK = 1, repeatPenalty = 1f, maxTokens = 12, grammar = WhoAnswers.grammar(among)),
        ).transformWhile<GeneratedToken, Unit> { t ->
            heard(t)
            if (sure == null && t.text.any(Char::isDigit)) sure = t.logprob?.let { Math.exp(it.toDouble()) }
            said.append(t.text)
            WhoAnswers.read(said.toString(), among) == null
        }.collect { }
        return WhoAnswers.read(said.toString(), among)?.let { Picked(it, sure, name) }
    }
}
