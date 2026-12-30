// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopCatalog
import dev.fonebrew.domain.loop.LoopDraftShelf
import java.util.UUID

/** Which loops of a copy come in, and as what, beside the ones a phone has. */
object CopiedLoops {
    /**
     * What to keep of [copied] on a phone with [here]. One that isn't here comes in as it is. One that is here just as
     * it came with the app gives way to the copy's. Any other that differs comes in beside it, under an id made from
     * what it holds, so bringing the same copy back again adds nothing.
     */
    fun toBring(copied: List<Loop>, here: List<Loop>): List<Loop> {
        val now = here.associateByTo(LinkedHashMap()) { it.id }
        val out = ArrayList<Loop>()
        for (theirs in copied.map(LoopCatalog::corrected)) {
            // The place where an older version kept a draft. It isn't a loop anyone saved.
            if (theirs.id == LoopDraftShelf.OLD_SLOT) continue
            val mine = now[theirs.id]
            val bring = when {
                mine == null || LoopCatalog.asItCame(mine) && !same(mine, theirs) -> theirs
                // Untouched in the copy, so there is no work in it to lose.
                same(mine, theirs) || LoopCatalog.asItCame(theirs) -> continue
                else -> {
                    val id = UUID.nameUUIDFromBytes("${theirs.id}\n${theirs.bpmnXml}".toByteArray()).toString()
                    if (id in now) continue
                    theirs.copy(id = id, name = free("${theirs.name}, from the copy", now.values))
                }
            }
            now[bring.id] = bring
            out += bring
        }
        return out
    }

    /** The name is in the drawing as well, so one that was only renamed differs too. */
    private fun same(a: Loop, b: Loop) = a.bpmnXml.orEmpty() == b.bpmnXml.orEmpty() && a.name == b.name

    private fun free(name: String, here: Collection<Loop>): String {
        val taken = here.mapTo(HashSet()) { it.name }
        return if (name !in taken) name else generateSequence(2) { it + 1 }.map { "$name $it" }.first { it !in taken }
    }
}
