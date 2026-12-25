package dev.fonebrew.domain.loop

/**
 * What the budget editor and the run summary SAY about enforcement and spend — pure text, so a
 * test pins the honesty (docs/design/loop-tools.md, "Money budget"). Glyph-led, never colour-only;
 * estimated figures are flagged "est.", and an unknown stays "unknown".
 */
object BudgetEnforcementPresenter {

    /** The editor's "what is enforced and what is not" lines for [budget] (null = no limits). */
    fun lines(budget: LoopBudget?): List<String> = buildList {
        add("✓ Step cap: always on (engine safety), checked before each step.")
        if (budget?.maxSteps != null) add("✓ Max steps ${budget.maxSteps}: enforced between steps (tool steps count).")
        if (budget?.maxWallMs != null) add("✓ Max time ${budget.maxWallMs / 1000} s: enforced between steps; a step in flight is not interrupted.")
        if (budget?.maxTokensTotal != null) {
            add("◐ Max tokens ${budget.maxTokensTotal}: enforced between steps. On-device counts are est. (local tokenizer); cloud counts come from the provider.")
        }
        if (budget?.maxSpendMinor != null) {
            add("✓ Money cap: enforced between steps. A single step can overshoot it.")
            add("✓ On-device steps cost zero. Cloud steps are priced from provider-reported usage × the price you set for that model.")
            add("⚠ If a cloud step's price is unknown (no price set, or no usage reported) the run STOPS rather than run unenforced.")
        } else {
            add("○ Money cap: not set. What it spends is recorded, not limited.")
        }
        add("○ Network steps: zero tokens, zero money, but counted as steps and listed in the summary.")
    }
}

object RunSummaryPresenter {

    /** What a run took and which way it went, one line each. [formatMoney] writes minor units in the person's currency, [nameOf] names a step by its id. */
    fun lines(result: GraphRunResult, budget: LoopBudget?, formatMoney: (Long) -> String, nameOf: (String) -> String = { it }): List<String> = buildList {
        val spend = result.totalSpendMinor
        val unpriced = result.unpricedSteps
        val some = if (unpriced == 1) "1 step" else "$unpriced steps"
        when {
            spend == null && unpriced > 0 -> add("What it cost isn't known.")
            spend == null -> Unit
            unpriced > 0 -> add("At least ${formatMoney(spend)}. What $some cost isn't known.")
            spend == 0L -> add("It cost nothing.")
            else -> add("${formatMoney(spend)}, at the prices you set.")
        }
        if (budget?.maxSpendMinor != null) add("Your limit was ${formatMoney(budget.maxSpendMinor)}. It is looked at before each step, so the last one can go a little over.")
        val hosts = result.hostsContacted
        if (hosts.isNotEmpty()) add("${ToolSideEffect.NETWORK.glyph} Reached ${ToolWords.list(hosts.toList())}.")
        else if (result.steps.any { it.isTool }) add("${ToolSideEffect.NETWORK.glyph} Its tools reached no address.")
        result.gatewayDecisions.forEach { d -> add("At ${nameOf(d.nodeId)}: ${because(d.reason)}") }
    }

    /** Why a choice went the way it did, from the runner's own note. */
    fun because(reason: String): String = when {
        reason.startsWith("branch label") || reason.startsWith("condition matched") -> "it went the way the answer called for."
        reason == "no condition matched - default branch" -> "nothing fitted the answer, so it took the way for that."
        reason == "only one outgoing edge" -> "there was only one way to go."
        reason == "no outgoing edge" -> "there was no way on."
        else -> reason
    }
}

/** The budget editor's money field: major units typed by the user -> the ledger's minor unit. */
object BudgetInput {
    /** `null` for blank/invalid/negative/over-precise input (never rounds silently). */
    fun majorToMinor(text: String, currencyCode: String): Long? {
        val t = text.trim().replace(',', '.')
        if (t.isEmpty() || !t.all { it.isDigit() || it == '.' } || t.count { it == '.' } > 1) return null
        val digits = runCatching { java.util.Currency.getInstance(currencyCode.uppercase()).defaultFractionDigits.coerceAtLeast(0) }.getOrDefault(2)
        val bd = runCatching { java.math.BigDecimal(t) }.getOrNull() ?: return null
        if (bd.scale() > digits) return null
        val minor = bd.movePointRight(digits)
        return runCatching { minor.longValueExact() }.getOrNull()
    }
}
