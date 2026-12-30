// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.council

import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.UsageReport

/** One of the answers a message is about to ask for. */
data class Asked(
    /** What the model is called, for saying which one has no price. */
    val model: String,
    val onDevice: Boolean,
    /** What its price is kept under; null when it has none to look up. */
    val tokenizerId: String?,
    /** Tokens it is given besides the chat: how it should answer, and what it looks up in documents. */
    val reads: Int = 0,
)

/**
 * Roughly what the next message will cost, worked out before anything is sent, at the prices the person set.
 * On this phone nothing costs money. A model without a price makes the figure unknown, never zero.
 */
data class AnswerCost(
    val answers: Int,
    val inCloud: Int,
    /** Millionths of the smallest unit of the person's currency, over the answers that have a price. */
    val millionths: Long,
    /** Cloud models with no price set, by name. */
    val unpriced: List<String>,
) {
    private fun figure(money: (Long) -> String): String = when {
        millionths < 1_000_000 -> "less than ${money(1)}"
        else -> "about ${money((millionths + 500_000) / 1_000_000)}"
    }

    private val priced: Boolean get() = millionths > 0

    /** For the page where people pick who answers. [money] writes an amount in the smallest unit. */
    fun line(money: (Long) -> String): String = when {
        inCloud == 0 -> if (answers == 1) "Nothing. It answers on this phone." else "Nothing. They all answer on this phone."
        unpriced.isEmpty() && !priced -> "Nothing, by the prices you set."
        unpriced.isEmpty() -> "${figure(money).replaceFirstChar { it.uppercase() }} for each message."
        priced -> "At least ${money(((millionths + 500_000) / 1_000_000).coerceAtLeast(1))} for each message. ${noPrice()}"
        else -> "Not known. ${noPrice()}"
    }

    private fun noPrice(): String {
        val who = if (unpriced.size <= 2) unpriced.joinToString(" and ") else "${unpriced[0]}, ${unpriced[1]} and ${unpriced.size - 2} more"
        return "$who ${if (unpriced.size == 1) "has" else "have"} no price yet. Prices are in Settings, Models."
    }

    /** The same in a few words, for one line in a sheet. */
    fun short(money: (Long) -> String): String = when {
        inCloud == 0 || (unpriced.isEmpty() && !priced) -> "costs nothing"
        unpriced.isEmpty() -> "${figure(money)} a message"
        else -> "cost not known"
    }

    companion object {
        /** A short message, and an answer of about 700 words: the length a loop's trial reckons with too. */
        const val MESSAGE_TOKENS = 100
        const val ANSWER_TOKENS = 1_000

        /** [chatTokens] is what is in the chat so far, which every one of them is sent. */
        fun of(asked: List<Asked>, chatTokens: Int, prices: PricingBook): AnswerCost {
            var millionths = 0L
            val unpriced = LinkedHashSet<String>()
            for (a in asked) {
                if (a.onDevice) continue
                val id = a.tokenizerId
                if (id == null || !prices.isExplicit(id)) { unpriced += a.model; continue }
                val price = prices.priceFor(id)
                millionths += price.millionthsFor(UsageReport(chatTokens.toLong() + MESSAGE_TOKENS + a.reads, ANSWER_TOKENS.toLong()))
            }
            return AnswerCost(asked.size, asked.count { !it.onDevice }, millionths, unpriced.toList())
        }
    }
}
