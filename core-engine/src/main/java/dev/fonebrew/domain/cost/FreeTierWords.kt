package dev.fonebrew.domain.cost

/** A provider's free allowance in one short line, from its published numbers where it has them. */
object FreeTierWords {
    fun line(p: FreeTierProvider): String {
        val caps = listOfNotNull(
            p.trialCredit?.trim()?.takeIf { it.isNotEmpty() },
            p.requestsPerDay?.let { "%,d requests a day".format(it) },
            p.tokensPerDay?.let { "${CloudUse.count(it)} tokens a day" },
            p.tokensPerMonth?.let { "${CloudUse.count(it)} tokens a month" },
        )
        val said = caps.ifEmpty { listOf(firstSentence(p.summary)) }.filter { it.isNotEmpty() }
        return (said + if (p.requiresCard) "needs a card" else "no card").joinToString(", ")
    }

    /** What you have used today against the published daily number, when there is one. */
    fun used(requestsToday: Int, tokensToday: Long, tokensThisMonth: Long, tier: FreeTierProvider?): String = when {
        tier?.requestsPerDay != null -> "%,d of %,d requests today".format(requestsToday, tier.requestsPerDay)
        tier?.tokensPerDay != null -> "${CloudUse.count(tokensToday)} of ${CloudUse.count(tier.tokensPerDay)} tokens today"
        tier?.tokensPerMonth != null -> "${CloudUse.count(tokensThisMonth)} of ${CloudUse.count(tier.tokensPerMonth)} tokens this month"
        else -> "%,d ".format(requestsToday) + (if (requestsToday == 1) "request" else "requests") + " today, ${CloudUse.count(tokensThisMonth)} tokens this month"
    }

    private fun firstSentence(summary: String): String =
        summary.replace(Regex("\\([^)]*\\)"), "").substringBefore(" \u2014 ").trim().split(Regex("(?<=[.!?])\\s+")).firstOrNull().orEmpty().trimEnd('.', ' ')
}
