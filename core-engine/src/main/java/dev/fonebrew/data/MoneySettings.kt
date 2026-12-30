// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import dev.fonebrew.data.loop.LoopsByThemselves
import dev.fonebrew.domain.cost.CurrencyChange
import dev.fonebrew.domain.cost.MoneyText
import dev.fonebrew.domain.cost.PricingBook

/** The person's currency, and every amount they typed in it: prices, the agent's limit, chat limits and loop limits. */
class MoneySettings(
    private val prices: PricingStore,
    private val agent: AgentChoiceStore,
    private val chats: ChatLimitStore,
    private val loops: () -> LoopsByThemselves,
) {
    /** What a change of currency would take off now. */
    fun atStake() = CurrencyChange(
        from = prices.currencyCode.value,
        prices = prices.book.value != PricingBook(),
        limits = agent.state.value.spendLimitMinor != null || chats.limits.value.let { l -> (l.byChat.values + listOfNotNull(l.forEach)).any { it.costMinor != null } },
        loops = loops().kept.value.count { it.on && it.spendLimitMinor != null },
    )

    /** Amounts in one currency are wrong in another, and no rate is ever looked up. So they are taken off, never relabelled. */
    fun changeCurrency(code: String) {
        if (code.trim().equals(prices.currencyCode.value, ignoreCase = true)) return
        changeLimits { null }
        prices.startCurrency(code)
        prices.limitsInOwnUnits = true
    }

    /**
     * Limits were kept with two decimals whatever the currency, so a limit of 1000 yen allowed 100,000. This
     * puts them in the currency's own smallest unit, once.
     */
    fun putLimitsRight() {
        if (prices.limitsInOwnUnits) return
        val code = prices.currencyCode.value
        if (MoneyText.digits(code) != 2) changeLimits { MoneyText.fromTwoDecimals(it, code) }
        prices.limitsInOwnUnits = true
    }

    private fun changeLimits(to: (Long) -> Long?) {
        agent.state.value.let { a -> a.spendLimitMinor?.let { agent.set(a.copy(spendLimitMinor = to(it))) } }
        chats.changeMoney(to)
        loops().changeLimits(to)
    }
}
