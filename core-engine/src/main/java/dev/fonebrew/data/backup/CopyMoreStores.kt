// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.backup

import com.asystemofcells.interactionmode.InteractionMode
import dev.fonebrew.di.AppContainer
import dev.fonebrew.domain.backup.CopiedPrices
import dev.fonebrew.domain.backup.CopyMore
import kotlinx.coroutines.flow.first

/** Where the parts of a [CopyMore] live. What is in it and what stays out is decided in CopyHoldsEverythingTest. */
internal class CopyMoreStores(private val c: AppContainer) {
    suspend fun read(): CopyMore {
        val organised = c.organiser.store.state.value
        val limits = c.chatLimitStore.limits.value
        return CopyMore(
            ratings = c.curationStore.verdicts.first(), marks = c.curationStore.bookmarks.first(), versions = c.curationStore.versions.first(),
            keep = c.curationStore.directives.first(), leftBranches = c.curationStore.ghostBranches.first(), forms = c.curationStore.forms.first(),
            markers = c.threadMarkerStore.markers.first(), shortened = c.receiptStore.shortenedChats(), choicesMade = c.delegationStore.delegations.first(),
            branchNotes = c.branchNoteStore.notes.value, tags = organised.tags, tidied = organised.settled, opened = c.sessionStore.conversationOpens.value,
            chatLimits = limits.byChat, limitForEach = limits.forEach, prices = CopiedPrices(c.pricingStore.currencyCode.value, c.pricingStore.book.value),
            spending = c.ledgerStore.entries().first(), schedules = c.loopsByThemselves.kept.value,
            settings = c.sessionStore.choices() + if (c.interactionMode.hasExplicitChoice) mapOf(LAYOUT to c.interactionMode.mode.value.name) else emptyMap(),
        )
    }

    /** Adds [new], which [CopyMore.missingFrom] made: nothing in it is here yet. */
    suspend fun add(new: CopyMore) {
        c.curationStore.bringIn(new)
        // What a chat was shortened to comes before the mark that points at it.
        c.receiptStore.bringIn(new.shortened)
        c.threadMarkerStore.bringIn(new.markers)
        c.delegationStore.bringIn(new.choicesMade)
        c.ledgerStore.bringIn(new.spending)
        new.branchNotes.forEach { (id, note) -> c.branchNoteStore.set(id, note) }
        c.organiser.store.bringIn(new.tags, new.tidied)
        c.sessionStore.bringOpens(new.opened)
        new.chatLimits.forEach { (id, limit) -> c.chatLimitStore.set(id, limit, everyChat = false) }
        new.limitForEach?.let { c.chatLimitStore.set(null, it, everyChat = true) }
        if (new.prices.book != c.pricingStore.book.value) c.pricingStore.set(new.prices.book)
        if (new.prices.currency != c.pricingStore.currencyCode.value) c.pricingStore.setCurrencyCode(new.prices.currency)
        c.loopsByThemselves.bringIn(new.schedules)
        c.sessionStore.takeOver(new.settings)
        InteractionMode.entries.firstOrNull { it.name == new.settings[LAYOUT] }?.let(c.interactionMode::setMode)
    }

    private companion object { const val LAYOUT = "layout" }
}
