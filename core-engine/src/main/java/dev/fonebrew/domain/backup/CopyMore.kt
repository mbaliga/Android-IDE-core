// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import dev.fonebrew.domain.cost.ChatLimit
import dev.fonebrew.domain.cost.CurrencyPref
import dev.fonebrew.domain.cost.MoneyText
import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.PricingCodec
import dev.fonebrew.domain.curation.CompactionDirective
import dev.fonebrew.domain.curation.FormState
import dev.fonebrew.domain.curation.GhostBranch
import dev.fonebrew.domain.curation.MessageBookmark
import dev.fonebrew.domain.curation.MessageRef
import dev.fonebrew.domain.curation.Verdict
import dev.fonebrew.domain.curation.Version
import dev.fonebrew.domain.ledger.LedgerEntry
import dev.fonebrew.domain.loop.LoopTiming
import dev.fonebrew.domain.thread.DelegationEvent
import dev.fonebrew.domain.thread.ThreadMarker
import dev.fonebrew.domain.thread.ThreadMarkerKind
import dev.fonebrew.domain.tree.BranchNote
import org.json.JSONArray
import org.json.JSONObject

/** What a shortened chat was shortened to. The mark in the chat points at it by [objectId]. */
data class ShortenedChat(val objectId: String, val schemaVersion: String, val producer: String, val at: Long, val payload: String)

/** Money as the owner set it up. [book] is only theirs once they typed a price. */
data class CopiedPrices(val currency: String = CurrencyPref.DEFAULT, val book: PricingBook = PricingBook()) {
    val untouched: Boolean get() = book == PricingBook()
}

/**
 * What a person added around their chats and set in the app, in a copy of everything. It sits in a file of its
 * own in the copy ([CopyFile.MORE]), so a copy without it still comes back, and an older version of the app
 * passes over it.
 */
data class CopyMore(
    val ratings: List<Verdict> = emptyList(),
    val marks: List<MessageBookmark> = emptyList(),
    val versions: List<Version> = emptyList(),
    /** What has to stay in when a chat is shortened, and how closely. */
    val keep: List<CompactionDirective> = emptyList(),
    val leftBranches: List<GhostBranch> = emptyList(),
    val forms: List<FormState> = emptyList(),
    /** Chapters, fresh starts, where a chat was shortened and what it was forked from. */
    val markers: List<ThreadMarker> = emptyList(),
    val shortened: List<ShortenedChat> = emptyList(),
    val choicesMade: List<DelegationEvent> = emptyList(),
    val branchNotes: Map<String, BranchNote> = emptyMap(),
    val tags: Map<String, List<String>> = emptyMap(),
    /** Chats whose suggested names and tags were answered already, and when each was last active then. */
    val tidied: Map<String, Long> = emptyMap(),
    val opened: Map<String, Int> = emptyMap(),
    val chatLimits: Map<String, ChatLimit> = emptyMap(),
    val limitForEach: ChatLimit? = null,
    val prices: CopiedPrices = CopiedPrices(),
    val spending: List<LedgerEntry> = emptyList(),
    val schedules: List<LoopTiming> = emptyList(),
    /** Switches and picks from Settings, by the name each is kept under. */
    val settings: Map<String, String> = emptyMap(),
) {
    /** True when this phone already counts money its own way. */
    private val countsMoney: Boolean get() = !prices.untouched || spending.any { it.estCostMinor != 0L }

    /**
     * What of this copy isn't on the phone yet, where [here] is what the phone has. What the phone has always
     * stays as it is; only [prices] is the whole of what the phone should have afterwards. [messages] are the
     * messages on the phone once the copy's chats are in, and [loops] its loops; something about a message or a
     * loop that isn't there is left out. A schedule comes back switched off, because a loop that runs by itself
     * has to be switched on by somebody on this phone. Settings are choices, so only a phone with no chats yet
     * ([fresh]) takes them.
     */
    fun missingFrom(here: CopyMore, messages: Set<String>, loops: Set<String>, fresh: Boolean, now: Long): CopyMore {
        fun <T, K> List<T>.new(have: List<T>, key: (T) -> K): List<T> = have.map(key).toSet().let { h -> filter { key(it) !in h }.distinctBy(key) }
        fun <V> Map<String, V>.new(have: Map<String, V>): Map<String, V> = filter { (id, _) -> id in messages && id !in have }
        val money = sameMoney(here)
        fun ChatLimit.kept() = if (money) this else copy(costMinor = null)
        val newMarkers = markers.filter { it.rootId in messages && (it.anchorMsgId == null || it.anchorMsgId in messages) }.new(here.markers) { it.id }
        val pointedAt = newMarkers.filter { it.kind == ThreadMarkerKind.COMPACTION_RUN }.mapNotNull { it.payloadJson }
        return CopyMore(
            ratings = ratings.filter { it.msgId in messages }.new(here.ratings) { it.msgId },
            // By place as well as by id: two marks on one message would take two taps to clear.
            marks = marks.filter { it.ref.msgId in messages }.new(here.marks) { it.id }.new(here.marks) { it.ref },
            versions = versions.filter { it.branchTipMsgId in messages }.new(here.versions) { it.id },
            keep = keep.filter { it.msgId in messages }.new(here.keep) { it.msgId },
            leftBranches = leftBranches.filter { it.branchTipMsgId in messages }.new(here.leftBranches) { it.branchTipMsgId },
            forms = forms.filter { it.msgId in messages }.new(here.forms) { it.msgId },
            markers = newMarkers,
            shortened = shortened.filter { s -> pointedAt.any { s.objectId in it } }.new(here.shortened) { it.objectId },
            choicesMade = choicesMade.filter { it.rootId == null || it.rootId in messages }.new(here.choicesMade) { it.id },
            branchNotes = branchNotes.new(here.branchNotes),
            tags = tags.new(here.tags),
            tidied = tidied.new(here.tidied),
            opened = opened.new(here.opened),
            chatLimits = chatLimits.new(here.chatLimits).mapValues { it.value.kept() },
            limitForEach = limitForEach?.kept()?.takeIf { it.isSet && here.limitForEach == null },
            prices = when {
                !money -> here.prices
                here.countsMoney -> here.prices.copy(book = here.prices.book.let { b -> b.copy(byModel = prices.book.byModel + b.byModel) })
                countsMoney || fresh -> prices
                else -> here.prices
            },
            // What a use cost can read differently here, if the currency changed since. It is the same use all the same.
            spending = if (!money) emptyList() else spending.new(here.spending) { it.copy(estCostMinor = 0, estimated = false) },
            schedules = schedules.filter { it.loopId in loops }.new(here.schedules) { it.loopId }.map { it.copy(on = false, handled = now, startedAt = 0, lastAt = 0, outcome = CAME_BACK, went = true, spendLimitMinor = it.spendLimitMinor.takeIf { money }) },
            settings = if (fresh) settings else emptyMap(),
        )
    }

    /** How many things a person put on their chats. */
    val aroundChats: Int get() = ratings.size + marks.size + versions.size + markers.count { it.kind == ThreadMarkerKind.CHAPTER } + tags.values.sumOf { it.size }

    /** True when there is anything in here that isn't on a phone with [here]. */
    fun addsTo(here: CopyMore): Boolean = copy(prices = CopiedPrices()) != CopyMore() || prices != here.prices

    /** Amounts are kept without their currency, so those of another one can't be put beside the ones here. */
    fun sameMoney(here: CopyMore): Boolean = !countsMoney || !here.countsMoney || prices.currency == here.prices.currency

    fun toJson(): String = JSONObject()
        .put("ratings", arr(ratings) { o -> o.put("message", msgId).put("grade", grade).put("at", at) })
        .put("marks", arr(marks) { o -> o.put("id", id).put("message", ref.msgId).put("block", ref.blockIndex ?: NONE).put("kind", kind.name).put("note", note ?: NONE).put("label", label ?: NONE).put("at", at) })
        .put("versions", arr(versions) { o -> o.put("id", id).put("message", branchTipMsgId).put("name", name).put("note", note ?: NONE).put("proof", proofRef ?: NONE).put("at", at).put("by", suggestedBy ?: NONE) })
        .put("keep", arr(keep) { o -> o.put("message", msgId).put("mustInclude", mustInclude).put("fidelity", fidelity.name) })
        .put("leftBranches", arr(leftBranches) { o -> o.put("message", branchTipMsgId).put("at", rewoundAt).put("reason", reason.name) })
        .put("forms", arr(forms) { o -> o.put("message", msgId).put("form", schemaJson).put("answers", answersJson) })
        .put("markers", arr(markers) { o ->
            o.put("id", id).put("chat", rootId).put("message", anchorMsgId ?: NONE).put("kind", kind.name).put("label", label ?: NONE).put("note", note ?: NONE)
                .put("at", at).put("source", source.name).put("payload", payloadJson ?: NONE)
        })
        .put("shortened", arr(shortened) { o -> o.put("id", objectId).put("schema", schemaVersion).put("producer", producer).put("at", at).put("payload", payload) })
        .put("choicesMade", arr(choicesMade) { o ->
            o.put("id", id).put("at", at).put("kind", kind.name).put("chat", rootId ?: NONE).put("message", anchorMsgId ?: NONE).put("chosen", chosenRef ?: NONE)
                .put("others", JSONArray(alternatives)).put("outcome", outcome.name).put("outcomeAt", outcomeAt ?: NONE)
        })
        .put("branchNotes", obj(branchNotes) { JSONObject().put("text", it.text).put("leaf", it.leafId).put("by", it.by ?: NONE) })
        .put("tags", obj(tags) { JSONArray(it) }).put("tidied", obj(tidied) { it }).put("opened", obj(opened) { it })
        .put("chatLimits", obj(chatLimits) { it.encode() }).put("limitForEach", limitForEach?.encode() ?: NONE)
        .put(OWN_UNITS, true)
        .put("currency", prices.currency).put("prices", if (prices.untouched) NONE else JSONObject(PricingCodec.encode(prices.book)))
        .put("spending", arr(spending) { o ->
            o.put("at", timestampMillis).put("project", projectId ?: NONE).put("chat", chatId).put("message", nodeId).put("model", model).put("provider", provider)
                .put("where", provenance.name).put("how", interactionModel.name).put("member", councilMemberId ?: NONE).put("in", inputTokens).put("out", outputTokens)
                .put("cost", estCostMinor).put("ms", latencyMs).put("tier", tier.name).put("status", status.name).put("estimated", estimated).put("surface", surface).put("loop", loopId ?: NONE)
        })
        .put("schedules", arr(schedules) { o ->
            o.put("loop", loopId).put("name", name).put("every", every.name).put("hour", hour).put("minute", minute).put("from", from).put("params", obj(params) { it }).put("spend", spendLimitMinor ?: NONE).put("purpose", purpose)
        })
        .put("settings", obj(settings) { it })
        .toString()

    companion object {
        const val CAME_BACK = "It came back from a copy. Switch it on if it should run on this phone."
        private val NONE = JSONObject.NULL
        /** Says that limits are in the currency's own smallest unit. Copies from before December 2026 have two decimals for every currency. */
        private const val OWN_UNITS = "limitsInOwnUnits"

        /** Reads what this version wrote and what a later one added to. A damaged item is passed over, and so is one this version doesn't know. */
        fun fromJson(json: String): CopyMore {
            val o = JSONObject(json)
            val currency = CurrencyPref.normalize(o.optString("currency"))
            val asKept = o.optBoolean(OWN_UNITS) || MoneyText.digits(currency) == 2
            fun limit(kept: Long) = if (asKept) kept else MoneyText.fromTwoDecimals(kept, currency)
            fun ChatLimit.read() = costMinor?.let { copy(costMinor = limit(it)) } ?: this
            return CopyMore(
                ratings = o.list("ratings") { Verdict(it.getString("message"), it.getInt("grade"), it.optLong("at")) },
                marks = o.list("marks") { MessageBookmark(it.getString("id"), MessageRef(it.getString("message"), if (it.isNull("block")) null else it.getInt("block")), enumValueOf(it.getString("kind")), it.text("note"), it.text("label"), it.optLong("at")) },
                versions = o.list("versions") { Version(it.getString("id"), it.getString("message"), it.getString("name"), it.text("note"), it.text("proof"), it.optLong("at"), it.text("by")) },
                keep = o.list("keep") { CompactionDirective(it.getString("message"), it.getBoolean("mustInclude"), enumValueOf(it.getString("fidelity"))) },
                leftBranches = o.list("leftBranches") { GhostBranch(it.getString("message"), it.optLong("at"), enumValueOf(it.getString("reason"))) },
                forms = o.list("forms") { FormState(it.getString("message"), it.getString("form"), it.getString("answers")) },
                markers = o.list("markers") {
                    ThreadMarker(it.getString("id"), it.getString("chat"), it.text("message"), enumValueOf(it.getString("kind")), it.text("label"), it.text("note"), it.optLong("at"), enumValueOf(it.getString("source")), it.text("payload"))
                },
                shortened = o.list("shortened") { ShortenedChat(it.getString("id"), it.getString("schema"), it.getString("producer"), it.optLong("at"), it.getString("payload").also(::JSONObject)) },
                choicesMade = o.list("choicesMade") {
                    DelegationEvent(
                        it.getString("id"), it.optLong("at"), enumValueOf(it.getString("kind")), it.text("chat"), it.text("message"), it.text("chosen"),
                        it.optJSONArray("others").strings(), enumValueOf(it.getString("outcome")), if (it.isNull("outcomeAt")) null else it.getLong("outcomeAt"),
                    )
                },
                branchNotes = o.map("branchNotes") { m, k -> m.getJSONObject(k).let { BranchNote(it.getString("text"), it.getString("leaf"), it.text("by")) } },
                tags = o.map("tags") { m, k -> m.getJSONArray(k).strings() }.filterValues { it.isNotEmpty() },
                tidied = o.map("tidied") { m, k -> m.getLong(k) },
                opened = o.map("opened") { m, k -> m.getInt(k) },
                chatLimits = o.map("chatLimits") { m, k -> ChatLimit.decode(m.getString(k))!!.read() },
                limitForEach = ChatLimit.decode(o.text("limitForEach"))?.read()?.takeIf { it.isSet },
                prices = CopiedPrices(currency, o.optJSONObject("prices")?.let { p -> runCatching { PricingCodec.decode(p.toString()) }.getOrNull() } ?: PricingBook()),
                spending = o.list("spending") {
                    LedgerEntry(
                        it.getLong("at"), it.text("project"), it.getString("chat"), it.getString("message"), it.getString("model"), it.getString("provider"),
                        enumValueOf(it.getString("where")), enumValueOf(it.getString("how")), it.text("member"), it.getLong("in"), it.getLong("out"), it.getLong("cost"), it.optLong("ms"),
                        enumValueOf(it.getString("tier")), enumValueOf(it.getString("status")), it.optBoolean("estimated"), it.optString("surface", "chat"), it.text("loop"),
                    )
                },
                schedules = o.list("schedules") {
                    val hour = it.getInt("hour"); val minute = it.getInt("minute")
                    require(hour in 0..23 && minute in 0..59)
                    LoopTiming(
                        it.getString("loop"), it.optString("name"), enumValueOf(it.getString("every")), hour, minute, it.getLong("from"), on = false,
                        params = it.map("params") { m, k -> m.getString(k) }, spendLimitMinor = if (it.isNull("spend")) null else limit(it.getLong("spend")),
                        purpose = it.optString("purpose"),
                    )
                },
                settings = o.map("settings") { m, k -> m.getString(k) },
            )
        }

        private fun <T> arr(items: List<T>, fill: T.(JSONObject) -> Unit) = JSONArray().also { a -> items.forEach { i -> a.put(JSONObject().also { o -> i.fill(o) }) } }
        private fun <V> obj(m: Map<String, V>, value: (V) -> Any) = JSONObject().also { o -> m.forEach { (k, v) -> o.put(k, value(v)) } }
        private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }.filter { it.isNotEmpty() }
        private fun JSONObject.text(k: String): String? = if (isNull(k)) null else optString(k)
        private fun <T> JSONObject.list(key: String, read: (JSONObject) -> T): List<T> {
            val a = optJSONArray(key) ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { e -> runCatching { read(e) }.getOrNull() } }
        }
        private fun <V> JSONObject.map(key: String, read: (JSONObject, String) -> V): Map<String, V> {
            val m = optJSONObject(key) ?: return emptyMap()
            val out = LinkedHashMap<String, V>()
            for (k in m.keys()) runCatching { read(m, k) }.getOrNull()?.let { out[k] = it }
            return out
        }
    }
}
