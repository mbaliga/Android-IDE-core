// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import dev.fonebrew.domain.cost.ChatLimit
import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.UsagePricing
import dev.fonebrew.domain.curation.BookmarkKind
import dev.fonebrew.domain.curation.CompactionDirective
import dev.fonebrew.domain.curation.Fidelity
import dev.fonebrew.domain.curation.FormState
import dev.fonebrew.domain.curation.GhostBranch
import dev.fonebrew.domain.curation.GhostReason
import dev.fonebrew.domain.curation.MessageBookmark
import dev.fonebrew.domain.curation.MessageRef
import dev.fonebrew.domain.curation.Verdict
import dev.fonebrew.domain.curation.Version
import dev.fonebrew.domain.ledger.InteractionModel
import dev.fonebrew.domain.ledger.LedgerEntry
import dev.fonebrew.domain.ledger.LedgerMoney
import dev.fonebrew.domain.ledger.Provenance
import dev.fonebrew.domain.ledger.Status
import dev.fonebrew.domain.ledger.Tier
import dev.fonebrew.domain.loop.LoopEvery
import dev.fonebrew.domain.loop.LoopSchedule
import dev.fonebrew.domain.loop.LoopTiming
import dev.fonebrew.domain.thread.DelegationEvent
import dev.fonebrew.domain.thread.DelegationKind
import dev.fonebrew.domain.thread.DelegationOutcome
import dev.fonebrew.domain.thread.ThreadMarker
import dev.fonebrew.domain.thread.ThreadMarkerKind
import dev.fonebrew.domain.thread.ThreadMarkerSource
import dev.fonebrew.domain.tree.BranchNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class CopyMoreTest {
    private fun spent(at: Long, cost: Long = 12) = LedgerEntry(
        at, null, "r", "m$at", "claude", "anthropic", Provenance.CLOUD, InteractionModel.COUNCIL_MODELS, "Skeptic", 100, 20, cost, 900, Tier.CLOUD, Status.COMPLETE, false, "loop", "l",
    )
    private val timing = LoopTiming("l", "Morning", LoopEvery.WEEK, 7, 30, 20_000, on = false, params = mapOf("city" to "Pune"), spendLimitMinor = 50, purpose = "Say what is new")
    private val full = CopyMore(
        ratings = listOf(Verdict("m", 2, 5)),
        marks = listOf(MessageBookmark("b1", MessageRef("m"), BookmarkKind.DECISION, "why", "Pick", 6), MessageBookmark("b2", MessageRef("m", 0), BookmarkKind.SNIPPET, at = 7)),
        versions = listOf(Version("v", "m", "First draft", "good", "proof", 8, "judge")),
        keep = listOf(CompactionDirective("m", true, Fidelity.F3)),
        leftBranches = listOf(GhostBranch("m", 9, GhostReason.REWIND)),
        forms = listOf(FormState("m", "{}", """{"a":"b"}""")),
        markers = listOf(
            ThreadMarker("c", "r", "m", ThreadMarkerKind.CHAPTER, "Plan", null, 10, ThreadMarkerSource.USER),
            ThreadMarker("s", "r", "m", ThreadMarkerKind.COMPACTION_RUN, at = 11, source = ThreadMarkerSource.SYSTEM, payloadJson = """{"receiptObjectId":"o1"}"""),
        ),
        shortened = listOf(ShortenedChat("o1", "1.0.0", "core-engine", 11, """{"payload":{"entries":[]}}""")),
        choicesMade = listOf(DelegationEvent("d", 12, DelegationKind.GATEWAY_AUTO, "r", "m", "x", listOf("x", "y"), DelegationOutcome.KEPT, 13)),
        branchNotes = mapOf("m" to BranchNote("It worked", "m", null)),
        tags = mapOf("r" to listOf("trip", "Pune")), tidied = mapOf("r" to 14L), opened = mapOf("r" to 3),
        chatLimits = mapOf("r" to ChatLimit(100, null)), limitForEach = ChatLimit(500, 9_000),
        prices = CopiedPrices("INR", PricingBook(mapOf("cloud:claude" to UsagePricing.perThousand(4, 20)), UsagePricing.perThousand(2, 6))),
        spending = listOf(spent(20), spent(21)), schedules = listOf(timing),
        settings = mapOf("tabBarPosition" to "BOTTOM"),
    )
    private val messages = setOf("r", "m")
    private fun CopyMore.onto(here: CopyMore, messages: Set<String> = this@CopyMoreTest.messages, loops: Set<String> = setOf("l"), fresh: Boolean = false) = missingFrom(here, messages, loops, fresh, 1_000)

    @Test fun everythingReadsBackAsItWas() = assertEquals(full, CopyMore.fromJson(full.toJson()))

    @Test fun anEmptyPhoneGetsAllOfItWithTheLoopSwitchedOff() {
        val got = CopyMore.fromJson(full.copy(schedules = listOf(timing.copy(on = true, startedAt = 3, lastAt = 4, outcome = "Finished."))).toJson()).onto(CopyMore(), fresh = true)
        assertEquals(full.copy(schedules = emptyList()), got.copy(schedules = emptyList()))
        val t = got.schedules.single()
        assertEquals(timing.copy(on = false, handled = 1_000, outcome = CopyMore.CAME_BACK), t)
        assertNull(LoopSchedule.next(t, 0, ZoneOffset.UTC))
        assertEquals("Off. " + CopyMore.CAME_BACK, LoopSchedule.state(t, 2_000, ZoneOffset.UTC))
    }

    @Test fun bringingTheSameCopyBackTwiceAddsNothing() = assertEquals(CopyMore(prices = full.prices), full.onto(full))

    @Test fun whatThisPhoneHasStaysAsItIs() {
        val here = CopyMore(
            ratings = listOf(Verdict("m", -2, 99)), marks = listOf(MessageBookmark("own", MessageRef("m"), BookmarkKind.REVISIT, at = 99)), tags = mapOf("r" to listOf("mine")),
            chatLimits = mapOf("r" to ChatLimit(1, null)), limitForEach = ChatLimit(2, null), schedules = listOf(timing.copy(hour = 9, on = true)), spending = listOf(spent(20)),
            prices = CopiedPrices("INR", PricingBook(mapOf("cloud:claude" to UsagePricing.perThousand(1, 1)))),
        )
        val got = full.copy(prices = full.prices.copy(book = full.prices.book.with("cloud:other", UsagePricing.perThousand(3, 3)))).onto(here)
        assertTrue(got.ratings.isEmpty() && got.tags.isEmpty() && got.chatLimits.isEmpty() && got.limitForEach == null && got.schedules.isEmpty() && got.settings.isEmpty())
        // One mark on a whole message, however many copies it comes from. The one on a part of it is another mark.
        assertEquals(listOf("b2"), got.marks.map { it.id })
        assertEquals(listOf(spent(21)), got.spending)
        assertEquals(PricingBook(mapOf("cloud:claude" to UsagePricing.perThousand(1, 1), "cloud:other" to UsagePricing.perThousand(3, 3))), got.prices.book)
    }

    @Test fun whatBelongsToAMessageOrLoopThatIsNotHereStaysOut() {
        val got = full.onto(CopyMore(), messages = setOf("other"), loops = emptySet())
        assertEquals(CopyMore(limitForEach = full.limitForEach, prices = full.prices, spending = full.spending), got)
        assertEquals(0, got.aroundChats)
    }

    @Test fun moneyInAnotherCurrencyIsNeverPutBesideTheMoneyHere() {
        val here = CopyMore(prices = CopiedPrices("USD", PricingBook(mapOf("cloud:x" to UsagePricing.perThousand(1, 2)))))
        assertFalse(full.sameMoney(here))
        val got = full.onto(here)
        assertEquals(here.prices, got.prices)
        assertTrue(got.spending.isEmpty() && got.chatLimits.values.all { it.costMinor == null })
        assertEquals(ChatLimit(null, 9_000), got.limitForEach)
        assertNull(got.schedules.single().spendLimitMinor)
        // A phone where nobody set a price or spent anything takes on the copy's.
        assertEquals(full.prices, full.onto(CopyMore()).prices)
        assertTrue(full.sameMoney(CopyMore()))
    }

    @Test fun aNewerOrDamagedFileCostsOnlyWhatCannotBeRead() {
        val odd = """{"somethingNew":[1],"ratings":[{"message":"m","grade":7},{"message":"m","grade":1},5],"marks":[{"id":"b","message":"m","kind":"LATER"}],
            "schedules":[{"loop":"l","every":"HOUR","hour":1,"minute":0,"from":1},{"loop":"l","every":"DAY","hour":25,"minute":0,"from":1}],"tags":{"r":"x"},"currency":"nope","shortened":[{"id":"o","schema":"1","producer":"p","payload":"not json"}]}"""
        assertEquals(CopyMore(ratings = listOf(Verdict("m", 1, 0))), CopyMore.fromJson(odd))
        assertEquals(CopyMore(), CopyMore.fromJson("{}"))
    }

    /** A copy as it was written before December 2026: whole cents for a thousand tokens, and limits with two decimals in every currency. */
    private fun older(currency: String) = """{"currency":"$currency","prices":{"fallback":{"in":1,"out":3},"models":{"cloud:claude":{"in":4,"out":20}}},
        "chatLimits":{"r":"100000,"},"limitForEach":"50000,9000","schedules":[{"loop":"l","name":"Brief","every":"DAY","hour":7,"minute":0,"from":1,"spend":20000}]}"""

    @Test fun anOlderCopyBringsItsPricesAndLimitsAsTheyWereMeant() {
        val inr = CopyMore.fromJson(older("INR"))
        assertEquals(CopiedPrices("INR", PricingBook(mapOf("cloud:claude" to UsagePricing.perThousand(4, 20)))), inr.prices)
        assertEquals(ChatLimit(100_000, null), inr.chatLimits["r"]); assertEquals(20_000L, inr.schedules.single().spendLimitMinor)
        // 1000 yen were kept as 100,000.
        val jpy = CopyMore.fromJson(older("JPY"))
        assertEquals(ChatLimit(1_000, null), jpy.chatLimits["r"]); assertEquals(ChatLimit(500, 9_000), jpy.limitForEach); assertEquals(200L, jpy.schedules.single().spendLimitMinor)
        // Written again, they are not put right a second time.
        assertEquals(jpy, CopyMore.fromJson(jpy.toJson()))
    }

    @Test fun useThatIsHereAlreadyIsNotAddedAgainWhenItsMoneyIsNoLongerCounted() {
        val here = CopyMore(prices = CopiedPrices("USD"), spending = LedgerMoney.countedFrom(full.spending, since = 1_000))
        assertTrue(here.spending.all { it.estCostMinor == 0L && it.estimated })
        assertTrue(full.onto(here).spending.isEmpty())
    }
}
