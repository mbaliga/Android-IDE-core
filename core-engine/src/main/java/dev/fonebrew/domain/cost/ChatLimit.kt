package dev.fonebrew.domain.cost

import dev.fonebrew.domain.ledger.LedgerEntry
import dev.fonebrew.domain.ledger.Tier

/** The most one chat may take from the cloud. Either figure alone is enough; whichever is reached first stops it. */
data class ChatLimit(val costMinor: Long? = null, val tokens: Long? = null) {
    val isSet: Boolean get() = costMinor != null || tokens != null

    fun encode(): String = "${costMinor ?: ""},${tokens ?: ""}"

    companion object {
        fun decode(s: String?): ChatLimit? = s?.split(',')?.takeIf { it.size == 2 }?.let { ChatLimit(it[0].toLongOrNull(), it[1].toLongOrNull()) }
    }
}

/** What one chat has taken from the cloud so far, on every branch: a branch left behind was paid for too. */
data class ChatUse(val costMinor: Long = 0, val tokens: Long = 0)

/** A limit held against what was used. A reply is checked before it is asked for, so the one that crosses the line still finishes. */
object ChatLimits {
    const val NEAR = 0.8

    enum class State { NONE, CLEAR, NEAR, REACHED }

    fun useOf(entries: List<LedgerEntry>, rootId: String?): ChatUse =
        if (rootId == null) ChatUse()
        else entries.filter { it.chatId == rootId && it.tier == Tier.CLOUD }.let { l ->
            ChatUse(l.sumOf { it.estCostMinor }, l.sumOf { it.inputTokens + it.outputTokens })
        }

    fun state(use: ChatUse, limit: ChatLimit?): State {
        if (limit == null || !limit.isSet) return State.NONE
        val parts = listOfNotNull(limit.costMinor?.let { part(use.costMinor, it) }, limit.tokens?.let { part(use.tokens, it) })
        val most = parts.max()
        return when { most >= 1.0 -> State.REACHED; most >= NEAR -> State.NEAR; else -> State.CLEAR }
    }

    private fun part(used: Long, of: Long): Double = if (of <= 0) 1.0 else used.toDouble() / of

    /** "$0.42 of $1.00, 3,100 of 10,000 tokens"; without a limit, what has been used. [money] writes an amount. */
    fun used(use: ChatUse, limit: ChatLimit?, money: (Long) -> String): String {
        val parts = listOfNotNull(
            limit?.costMinor?.let { "${money(use.costMinor)} of ${money(it)}" },
            limit?.tokens?.let { "${CloudUse.count(use.tokens)} of ${CloudUse.count(it)} tokens" },
        )
        return parts.ifEmpty { listOf(if (use.costMinor > 0) money(use.costMinor) else "${CloudUse.count(use.tokens)} tokens") }.joinToString(", ")
    }

    /** What to say above the message box, or null when there is nothing worth saying. */
    fun notice(use: ChatUse, limit: ChatLimit?, money: (Long) -> String): String? = when (state(use, limit)) {
        State.REACHED -> "This chat has used what you allowed it: ${used(use, limit, money)}."
        State.NEAR -> "This chat is close to its limit: ${used(use, limit, money)}."
        else -> null
    }
}
