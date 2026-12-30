package dev.fonebrew.inference

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.curation.CompactionAgent
import dev.fonebrew.domain.curation.MessageFate
import dev.fonebrew.domain.curation.ResolvedFidelity
import kotlinx.coroutines.flow.collect

/**
 * The model-call half of the Compaction Contract — [dev.fonebrew.domain.curation.CompactionEngine]'s
 * own KDoc names this split explicitly: *"generating gist/faithful text is a model call through
 * the existing [InferenceEngine] machinery... never faked here."* Wraps any already-loadable
 * [InferenceEngine] to produce fate-appropriate compacted text for the three fates
 * [dev.fonebrew.domain.curation.CompactionEngine.run] actually calls an agent for.
 *
 * The caller is responsible for [InferenceEngine.loadModel] before running a compaction batch —
 * this class issues one `generate` call per message and never loads/unloads itself, so a caller
 * compacting many messages in one run only pays the load cost once (same division of
 * responsibility [dev.fonebrew.ui.ChatViewModel.runTurn] already uses for the main chat loop).
 */
class EngineCompactionAgent(
    private val engine: InferenceEngine,
    /** How much [engine] can read. A message longer than that is read by its beginning and its end. */
    private val window: Int = Int.MAX_VALUE / 8,
    /** Hears of each answer, so what it used can be counted; what it throws ends the run. */
    private val after: suspend (asked: String, said: String) -> Unit = { _, _ -> },
) : CompactionAgent {

    override suspend fun compact(original: MessageNode, fate: MessageFate, resolution: ResolvedFidelity): String {
        val instruction = instructionFor(fate)
        if (original.content.isBlank()) return original.content // a picture or an object: there are no words to retell
        val now = System.currentTimeMillis()
        val sysId = "compact-sys-${original.id}"
        val messages = listOf(
            MessageNode(sysId, null, Role.SYSTEM, instruction, createdAt = now),
            MessageNode("compact-usr-${original.id}", sysId, Role.USER, dev.fonebrew.domain.tree.SummaryRoom.fit(original.content, window), createdAt = now + 1),
        )
        val sb = StringBuilder(); var cut = false
        try {
            engine.generate(messages, SamplingParams()).collect { if (it.cut != null) cut = true; sb.append(it.text) }
        } catch (ended: Throwable) {
            // Stopped or broken off: what it had said by then was still paid for.
            if (sb.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { after(instruction + original.content, sb.toString()) } }
            throw ended
        }
        after(instruction + original.content, sb.toString())
        // With nothing said, or a retelling that breaks off, the message stays as it was.
        val said = dev.fonebrew.domain.text.Thinking.answer(sb.toString()).trim()
        return if (said.isEmpty() || cut && fate == MessageFate.FAITHFUL) original.content else said
    }

    /**
     * @throws IllegalStateException for [MessageFate.KEPT_VERBATIM]/[MessageFate.DROPPED] —
     *   [dev.fonebrew.domain.curation.CompactionEngine.run] never calls [compact] for either (it
     *   keeps F3 verbatim itself and never asks for text it's about to discard), so reaching this
     *   branch means a caller bypassed that contract.
     */
    private fun instructionFor(fate: MessageFate): String = when (fate) {
        MessageFate.GIST ->
            "Compress the message below to ONE short line that preserves its point. Output ONLY that line, no preamble."
        MessageFate.FAITHFUL ->
            "Paraphrase the message below, preserving every detail, name, and number exactly. Output ONLY the paraphrase, no preamble."
        MessageFate.TOMBSTONE ->
            "The message below was marked wrong by the user. Output ONLY a one-line failure note " +
                "describing what was tried and that it failed — never a summary that could read as an endorsement."
        MessageFate.KEPT_VERBATIM, MessageFate.DROPPED ->
            error(
                "EngineCompactionAgent.compact must never be called for $fate — " +
                    "CompactionEngine.run handles both directly and never asks the agent.",
            )
    }
}
