// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.curation

import org.json.JSONObject

/**
 * The mark of a shortening in a copy of the chat. The receipt names the messages of the first chat, so the mark in
 * the copy says which of its own messages each of them is.
 */
object CopiedRun {
    private const val COPIED = "copiedIds"

    /** [payload] of the first chat's mark for a copy whose messages are [ids], old to new. Null when it can't be read. */
    fun payload(payload: String?, ids: Map<String, String>): String? {
        val mark = runCatching { JSONObject(payload.orEmpty()) }.getOrNull() ?: return null
        // What several voices said goes by the id of the question they were asked.
        val both = ids + ids.map { (old, new) -> "voices-$old" to "voices-$new" }
        val earlier = idsIn(payload)
        // A copy of a copy: the receipt still names the messages of the very first.
        val now = if (earlier.isEmpty()) both else earlier.mapNotNull { (first, old) -> both[old]?.let { first to it } }.toMap()
        val copied = JSONObject()
        now.forEach { (first, new) -> copied.put(first, new) }
        return mark.put(COPIED, copied).toString()
    }

    fun idsIn(payload: String?): Map<String, String> {
        val o = runCatching { JSONObject(payload.orEmpty()).optJSONObject(COPIED) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (k in o.keys()) out[k] = o.getString(k)
        return out
    }
}
