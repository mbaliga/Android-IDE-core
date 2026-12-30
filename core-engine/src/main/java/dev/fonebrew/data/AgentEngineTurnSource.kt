package dev.fonebrew.data

import dev.fonebrew.domain.GeneratedToken
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.agent.AgentMessage
import dev.fonebrew.domain.agent.AgentTurnSource
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.agent.ToolCallParser
import dev.fonebrew.domain.agent.RunOn
import dev.fonebrew.domain.agent.TurnLimits
import dev.fonebrew.domain.agent.TurnReply
import dev.fonebrew.domain.agent.TurnUsage
import dev.fonebrew.domain.cost.UsagePricing
import dev.fonebrew.domain.ledger.LedgerEntry
import dev.fonebrew.domain.ledger.Tier
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.inference.InferenceEngine
import kotlinx.coroutines.flow.transformWhile

/**
 * Adapts an [InferenceEngine] to the agent loop's one model seam, and writes one `surface = agent`
 * ledger row per model call through the existing [AgentRepoRunner.recordAgentUsage] (cloud priced
 * and flagged, on-device zero). The engine must already be loaded. A failed or cancelled call
 * writes no row: that is today's behaviour, and whether it should become an error row is an owner
 * question (see docs/design/agent-multistep.md), deliberately not decided here.
 */
class AgentEngineTurnSource(
    private val engine: InferenceEngine,
    private val spec: ModelSpec,
    private val cancel: CancelToken,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGen: () -> String = { java.util.UUID.randomUUID().toString() },
    private val appendLedger: suspend (LedgerEntry) -> Unit = {},
    private val priceFor: (String) -> UsagePricing,
    /** Whether the person set a price for this model. Without one the cost is unknown, never the stand-in price. */
    private val isPriced: (tokenizerId: String) -> Boolean = { true },
    private val recordFreeTier: (providerId: String, tokensIn: Long, tokensOut: Long) -> Unit = { _, _, _ -> },
    /** Returns when nobody else needs the phone's one place for a model. */
    private val chatIsQuiet: suspend () -> Unit = {},
    private val till: dev.fonebrew.domain.cost.Till = dev.fonebrew.domain.cost.Till(),
) : AgentTurnSource {

    /** A chat with another model stops the answer in hand. Half an answer is no step, so once the chat is done the same one is asked again. */
    override suspend fun next(messages: List<AgentMessage>, limits: TurnLimits): TurnReply {
        repeat(ASKED_AGAIN) {
            if (spec.isOnDevice) untilQuiet()
            if (cancel.isCancelled) return TurnReply("", null)
            try { return ask(messages, limits) } catch (e: dev.fonebrew.inference.ModelTakenException) { kotlinx.coroutines.delay(SETTLE_MS) }
        }
        return ask(messages, limits)
    }

    /** A person can still stop the run while it stands aside. */
    private suspend fun untilQuiet() {
        while (!cancel.isCancelled && kotlinx.coroutines.withTimeoutOrNull(SETTLE_MS) { chatIsQuiet(); true } == null) Unit
    }

    private suspend fun ask(messages: List<AgentMessage>, limits: TurnLimits): TurnReply {
        val startedAt = clock()
        val nodes = ArrayList<MessageNode>(messages.size)
        messages.forEachIndexed { i, m ->
            nodes += MessageNode("agent-$i", if (i == 0) null else "agent-${i - 1}", m.role, m.text, createdAt = startedAt + i)
        }
        val sb = StringBuilder()
        var tokens = 0
        var opened = -1
        var ranOn = -1
        cancel.untilStopped {
            engine.generate(nodes, sampling(limits)).transformWhile<GeneratedToken, Unit> {
                sb.append(it.text)
                tokens++
                if (limits.oneCall && opened < 0) opened = sb.indexOf(ToolCallParser.OPEN)
                val said = opened >= 0 && (
                    sb.indexOf(ToolCallParser.END, maxOf(opened, sb.length - it.text.length - ToolCallParser.END.length)) >= 0 ||
                        ('>' in it.text && ToolCallParser.endsBlock(sb.substring(sb.lastIndexOf('\n') + 1)))
                )
                // A paid model is left alone: it doesn't do this, and its answer is already on the bill.
                if (spec.isOnDevice && !said && tokens % LOOK_EVERY == 0) ranOn = RunOn.from(sb)
                !(said || ranOn >= 0 || cancel.isCancelled || tokens >= limits.maxOutputTokens || sb.length >= limits.maxOutputBytes)
            }.collect { }
        }
        val raw = sb.toString()
        var captured: LedgerEntry? = null
        // A ledger failure must never fail the step itself.
        runCatching {
            AgentRepoRunner.recordAgentUsage(
                spec = spec,
                tokenizerId = engine.tokenizerId,
                reported = (engine as? dev.fonebrew.inference.cloud.CloudEngine)?.lastUsage,
                countTokens = { engine.countTokens(it) },
                promptText = messages.joinToString("\n") { it.text },
                outputText = raw,
                startedAt = startedAt,
                finishedAt = clock(),
                runId = idGen(),
                appendLedger = { e -> captured = e; appendLedger(e) },
                priceFor = priceFor,
                recordFreeTier = recordFreeTier,
                till = till,
            )
        }
        val e = captured
        val usage = e?.let {
            TurnUsage(
                it.inputTokens, it.outputTokens, it.estimated,
                costMinor = if (it.tier == Tier.ON_DEVICE) 0L else it.estCostMinor.takeIf { isPriced(engine.tokenizerId) },
            )
        }
        return if (ranOn >= 0) TurnReply(raw.take(ranOn), usage, ranOn = true) else TurnReply(raw, usage)
    }

    /** Code wants the likeliest word and has every reason to repeat itself, so a phone's model is asked for just that. */
    private fun sampling(limits: TurnLimits): SamplingParams =
        if (!spec.isOnDevice) SamplingParams()
        else SamplingParams(
            temperature = if (limits.shakeUp) 0.8f else 0.2f, topP = 0.95f, topK = 40, repeatPenalty = 1f,
            maxTokens = limits.maxOutputTokens, grammar = limits.grammar,
        )

    private companion object {
        const val LOOK_EVERY = 16
        const val ASKED_AGAIN = 20
        /** Between being stopped and looking whether the other is done, so that it has begun by then. */
        const val SETTLE_MS = 1_500L
    }
}
