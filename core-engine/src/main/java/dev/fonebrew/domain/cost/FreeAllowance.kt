package dev.fonebrew.domain.cost

import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.Words

/** One cloud provider the person let take part, with what it publishes for free and what this phone has used of it. */
data class FreeCandidate(
    val providerId: String,
    val name: String,
    val model: String,
    val tier: FreeTierProvider?,
    val hasKey: Boolean = true,
    val requestsToday: Int = 0,
    val tokensToday: Long = 0,
    val tokensThisMonth: Long = 0,
    val seesPictures: Boolean = false,
    val searches: Boolean = false,
    val contextWindow: Int = Int.MAX_VALUE,
    /** It said today that its allowance is used up, whatever this phone counted. */
    val turnedAway: Boolean = false,
)

/** What the question needs. [tokens] is the length of what would be sent, when that is known. */
data class FreeNeeds(val tokens: Long = 0, val pictures: Boolean = false, val search: Boolean = false)

/** Who would answer for free and why, and why the ones before it were passed over. [use] null: nobody has room. */
data class FreePick(val use: FreeCandidate?, val left: String?, val next: FreeCandidate?, val passed: List<Pair<FreeCandidate, String>>) {
    /** "Groq, free: 812 of 1,000 requests left today." */
    val line: String? get() = use?.let { "${it.name}, free" + (left?.let { l -> ": $l" } ?: "") }

    /** Kept with the answer, so it still says later who was asked and why. */
    val why: String? get() = use?.let { u ->
        "${u.name} had room in its free allowance" + (left?.let { " ($it)" } ?: "") +
            (passed.takeIf { it.isNotEmpty() }?.joinToString("; ", prefix = ". Passed over: ") { (c, r) -> "${c.name}, $r" } ?: "") + "."
    }

    fun toChoice(at: Long? = null) = RunEvent.Choice(
        what = "free allowance", chosen = use?.let { "${it.name} ${it.model}" }, by = "rule",
        options = passed.map { it.first.name } + listOfNotNull(use?.name, next?.name),
        reason = Words.of(why ?: FreeAllowance.NOBODY), at = at,
    )
}

/**
 * Chooses among free cloud allowances, in the person's own order, and never lands on something paid: a
 * provider without a published ongoing allowance, one that asks for a card, or one whose allowance has no
 * room is passed over, and when nobody is left the answer is nobody. Pure, so a chat, a loop or the agent
 * can ask it the same way.
 */
object FreeAllowance {
    const val NOBODY = "None of the free allowances you chose has room today."

    fun pick(inOrder: List<FreeCandidate>, needs: FreeNeeds = FreeNeeds()): FreePick {
        val passed = ArrayList<Pair<FreeCandidate, String>>()
        var use: FreeCandidate? = null
        for (c in inOrder) {
            val no = whyNot(c, needs)
            if (no != null) { if (use == null) passed += c to no } else if (use == null) use = c else return FreePick(use, left(use), c, passed)
        }
        return FreePick(use, use?.let { left(it) }, null, passed)
    }

    /** Why this one can't take the question for free, in a few words, or null when it can. */
    fun whyNot(c: FreeCandidate, needs: FreeNeeds = FreeNeeds()): String? = notFree(c) ?: c.tier!!.let { t ->
        when {
            !c.hasKey -> "it has no key"
            c.turnedAway -> "it said its allowance is used up today"
            t.requestsPerDay != null && c.requestsToday >= t.requestsPerDay -> "all ${CloudUse.count(t.requestsPerDay.toLong())} of today's requests are used"
            t.tokensPerDay != null && c.tokensToday + needs.tokens >= t.tokensPerDay -> "today's tokens are used"
            t.tokensPerMonth != null && c.tokensThisMonth + needs.tokens >= t.tokensPerMonth -> "this month's tokens are used"
            needs.pictures && !c.seesPictures -> "it can't see pictures"
            needs.search && !c.searches -> "it can't search the web"
            needs.tokens > c.contextWindow -> "this chat is longer than it can read"
            else -> null
        }
    }

    /** Why a provider can never take part: it has no allowance that comes back by itself without a card. */
    fun notFree(c: FreeCandidate): String? = when {
        c.tier == null -> "no free allowance is listed for it"
        c.tier.kind != FreeTierKind.ONGOING_FREE -> "it gives a credit that runs out, not a free allowance"
        c.tier.requiresCard -> "it asks for a card, so it could charge"
        c.tier.id == "openrouter" && !c.model.endsWith(":free") -> "only its models ending in :free cost nothing"
        else -> null
    }

    /** The tightest of its published figures; null when it publishes none. */
    fun left(c: FreeCandidate): String? {
        val t = c.tier ?: return null
        return listOfNotNull(
            t.requestsPerDay?.let { Triple(it - c.requestsToday.toLong(), it.toLong(), "requests left today") },
            t.tokensPerDay?.let { Triple(it - c.tokensToday, it, "tokens left today") },
            t.tokensPerMonth?.let { Triple(it - c.tokensThisMonth, it, "tokens left this month") },
        ).minByOrNull { (left, of, _) -> left.toDouble() / of }
            ?.let { (left, of, what) -> "${CloudUse.count(left.coerceAtLeast(0))} of ${CloudUse.count(of)} $what" }
    }

    /** True when a failed request reads as "your allowance is used up" and not as a fault. */
    fun turnedAway(message: String?): Boolean =
        message != null && (Regex("""\b(429|402)\b""").containsMatchIn(message) || listOf("quota", "rate_limit", "RESOURCE_EXHAUSTED").any { message.contains(it, ignoreCase = true) })
}
