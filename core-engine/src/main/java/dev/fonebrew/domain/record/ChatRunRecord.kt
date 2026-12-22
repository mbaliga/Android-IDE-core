package dev.fonebrew.domain.record

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.curation.MessageFate
import dev.fonebrew.domain.curation.Receipt
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.ledger.LedgerEntry
import dev.fonebrew.domain.ledger.Status
import dev.fonebrew.domain.ledger.Tier
import dev.fonebrew.domain.tree.Conversations

/**
 * A chat, from its first message to one of its last, as a run record: who answered and where, what it
 * used and cost, and what of the earlier messages later answers no longer saw in full.
 */
object ChatRunRecord {
    /** A tidying-up of the chat at [anchorId]; answers after it saw what [receipt] kept. */
    data class Tidied(val anchorId: String, val receipt: Receipt)

    fun events(
        path: List<MessageNode>,
        ledger: Map<String, LedgerEntry>,
        tidied: List<Tidied>,
        identify: (String?) -> ModelIdentity,
        currency: String?,
    ): List<RunEvent> = buildList {
        val byAnchor = tidied.groupBy { it.anchorId }
        val byId = path.associateBy { it.id }
        var step = 0
        for (m in path) {
            when (m.role) {
                Role.ASSISTANT -> {
                    step++
                    for (p in DocMetadata.decodePlaces(m.metadata[DocMetadata.PLACES_KEY])) {
                        add(RunEvent.ContextPart(step, "document", "${p.docTitle}, ${p.label}", Fate.INCLUDED, at = m.createdAt))
                    }
                    if (m.metadata[Conversations.WEB_SEARCH_KEY] == "true") add(RunEvent.Note(Words.of("The model was allowed to search the web for this answer."), at = m.createdAt))
                    add(answer(m, step, ledger[m.id], identify, currency))
                }
                Role.USER -> add(RunEvent.ContextPart(step + 1, "message", RunEvent.FROM_PERSON, Fate.INCLUDED, bytesAfter = m.content.toByteArray().size.toLong(), text = Words.of(m.content), at = m.createdAt))
                Role.SYSTEM -> add(RunEvent.ContextPart(step + 1, if (m.metadata["summary"] == "true") "summary" else "instructions", fate = Fate.INCLUDED, text = Words.of(m.content), at = m.createdAt))
            }
            for (t in byAnchor[m.id].orEmpty()) for (e in t.receipt.entries) {
                val fate = when (e.fate) {
                    MessageFate.KEPT_VERBATIM -> continue
                    MessageFate.DROPPED -> Fate.LEFT_OUT
                    MessageFate.FAITHFUL -> Fate.SHORTENED
                    MessageFate.GIST, MessageFate.TOMBSTONE -> Fate.SUMMARISED
                }
                val was = byId[e.msgId]
                add(
                    RunEvent.ContextPart(
                        step + 1, "message", was?.let { if (it.role == Role.USER) RunEvent.FROM_PERSON else "from the model" }, fate,
                        bytesBefore = was?.content?.toByteArray()?.size?.toLong(), bytesAfter = (e.text?.toByteArray()?.size ?: 0).toLong(),
                        why = "the chat was tidied up", text = e.text?.let(Words::of), at = t.receipt.runAt,
                    ),
                )
            }
        }
        add(RunEvent.Ended("finished", at = path.lastOrNull()?.createdAt))
    }

    private fun answer(m: MessageNode, step: Int, l: LedgerEntry?, identify: (String?) -> ModelIdentity, currency: String?): RunEvent.ModelTurn {
        val who = identify(m.modelId)
        val place = when (l?.tier) { null -> who.place; Tier.ON_DEVICE -> Place.DEVICE; else -> Place.CLOUD }
        return RunEvent.ModelTurn(
            step = step, role = m.metadata["agent"], model = who.model, provider = who.provider.takeIf { place != Place.DEVICE }, place = place, host = who.host.takeIf { place != Place.DEVICE },
            inputTokens = l?.inputTokens, outputTokens = l?.outputTokens,
            tokens = when { l == null -> TokenSource.UNKNOWN; !l.estimated -> TokenSource.REPORTED; place == Place.DEVICE -> TokenSource.COUNTED; else -> TokenSource.ESTIMATED },
            cost = when { place == Place.DEVICE -> Cost.FREE; l == null || l.estimated -> Cost.UNKNOWN; else -> Cost(CostSource.PRICE_LIST, l.estCostMinor, currency) },
            durationMs = l?.latencyMs, output = Words.of(m.content), note = if (l?.status == Status.STOPPED) "Stopped before it finished." else null, at = m.createdAt,
        )
    }
}
