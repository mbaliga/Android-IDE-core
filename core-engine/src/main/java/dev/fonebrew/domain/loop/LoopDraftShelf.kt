// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import org.json.JSONArray
import org.json.JSONObject

/** A loop as the editor left it. The saved loop, where there is one, stays as it was until Save. */
data class KeptDraft(
    /** The loop's id, or a stand-in for one that was never saved. */
    val key: String,
    /** Null for a loop that was never saved. */
    val loopId: String?,
    val name: String,
    val objective: String,
    val bpmnXml: String,
    /** Whether anything in it is not in the saved loop. */
    val changed: Boolean,
    val at: Long = 0,
    /** [printOf] the saved loop it was opened from, to tell when that one has changed since. */
    val base: String? = null,
)

/** Tells one version of a loop from another. */
fun printOf(bpmnXml: String?): String? = bpmnXml?.let { dev.fonebrew.domain.contracts.Digest.ofUtf8(it).digestHex }

/**
 * What the loop editor has in hand: the loop that is [open], and the ones put [aside] with changes
 * nobody saved when another was opened. So leaving a loop, or Android closing the app, never loses work,
 * and nobody has to be asked about it on the way.
 */
data class LoopDraftShelf(val open: KeptDraft? = null, val aside: List<KeptDraft> = emptyList()) {

    /** Everything with changes that aren't saved, the open one first. */
    val unsaved: List<KeptDraft> get() = (listOfNotNull(open) + aside).filter { it.changed }

    fun of(key: String): KeptDraft? = open?.takeIf { it.key == key } ?: aside.firstOrNull { it.key == key }

    /** [draft] is what the editor shows now. One it takes the place of is put aside if it has changes. */
    fun keep(draft: KeptDraft): LoopDraftShelf {
        val before = open?.takeIf { it.key != draft.key && it.changed }
        return LoopDraftShelf(draft, (listOfNotNull(before) + aside.filter { it.key != before?.key }).filter { it.key != draft.key }.take(MOST_ASIDE))
    }

    /** Forgets the draft under [key]: it was saved, or the loop was deleted. */
    fun letGo(key: String): LoopDraftShelf = LoopDraftShelf(open?.takeIf { it.key != key }, aside.filter { it.key != key })

    fun encode(): String = JSONObject().apply {
        open?.let { put("open", toJson(it)) }
        put("aside", JSONArray().apply { aside.forEach { put(toJson(it)) } })
    }.toString()

    companion object {
        const val MOST_ASIDE = 30

        fun decode(json: String?): LoopDraftShelf {
            val o = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return LoopDraftShelf()
            val a = o.optJSONArray("aside")
            return LoopDraftShelf(
                o.optJSONObject("open")?.let(::fromJson),
                if (a == null) emptyList() else (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::fromJson) },
            )
        }

        private fun toJson(d: KeptDraft) = JSONObject().put("key", d.key).put("loop", d.loopId.orEmpty()).put("name", d.name)
            .put("objective", d.objective).put("bpmn", d.bpmnXml).put("changed", d.changed).put("at", d.at).put("base", d.base.orEmpty())

        private fun fromJson(o: JSONObject): KeptDraft? {
            val key = o.optString("key")
            val xml = o.optString("bpmn")
            if (key.isEmpty() || xml.isEmpty()) return null
            return KeptDraft(key, o.optString("loop").ifEmpty { null }, o.optString("name"), o.optString("objective"), xml, o.optBoolean("changed"), o.optLong("at"), o.optString("base").ifEmpty { null })
        }

        /** The one draft earlier versions kept, which sat among the saved loops under this id. */
        const val OLD_SLOT = "__draft_autosave__"
        private const val OLD_OBJECTIVE = "__autosaveObjective"
        private const val OLD_LOOP = "__autosaveOriginalLoopId"

        /** That draft as one kept here, or null when it can't be read. [saved] finds the loop it was a change to. */
        fun fromOldSlot(slot: Loop, saved: (String) -> Loop?): KeptDraft? {
            val graph = slot.bpmnXml?.let { runCatching { BpmnArchive.read(it) }.getOrNull() } ?: return null
            val start = graph.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext.orEmpty()
            val objective = start[OLD_OBJECTIVE].orEmpty()
            val was = start[OLD_LOOP]?.let(saved)
            val before = was?.bpmnXml?.let { runCatching { BpmnArchive.read(it) }.getOrNull() }
            val clean = graph.copy(nodes = graph.nodes.map { n -> n.copy(ext = n.ext - OLD_OBJECTIVE - OLD_LOOP) })
            val changed = before == null ||
                LoopProvenance.seal(clean, objective) != LoopProvenance.seal(before, before.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext?.get("objective").orEmpty())
            return KeptDraft(was?.id ?: slot.id, was?.id, slot.name, objective, BpmnArchive.write(clean), changed, slot.updatedAt)
        }
    }
}
