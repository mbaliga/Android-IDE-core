// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * One and only one way to write a piece of JSON down, so that a signature made on one phone can be checked
 * on another: `fb-loop-canon-1` (schemas/loops/registries/canonicalization.v1.json), which is RFC 8785 with
 * fractions left out and text in its composed form. Anything it has no single form for is refused.
 */
object LoopCanon {
    const val VERSION = "fb-loop-canon-1"
    private const val MOST = 9_007_199_254_740_991L // 2^53 - 1, the largest whole number every reader keeps exactly

    fun bytes(value: Any?): ByteArray = StringBuilder().also { write(it, value) }.toString().toByteArray(Charsets.UTF_8)

    private fun write(out: StringBuilder, value: Any?) {
        when (value) {
            null, JSONObject.NULL -> out.append("null")
            is Boolean -> out.append(value)
            is Int, is Long, is Short, is Byte -> (value as Number).toLong().let { n ->
                require(n in -MOST..MOST) { "a number is too large to be written the same everywhere" }
                out.append(n)
            }
            is Number -> throw IllegalArgumentException("a number has a fraction, which has no single form")
            is String -> text(out, value)
            is JSONObject -> obj(out, value.keys().asSequence().associateWith { value.get(it) })
            is Map<*, *> -> obj(out, value.entries.associate { (it.key as String) to it.value })
            is JSONArray -> list(out, (0 until value.length()).map { value.get(it) })
            is List<*> -> list(out, value)
            else -> throw IllegalArgumentException("${value.javaClass.simpleName} has no form in JSON")
        }
    }

    private fun obj(out: StringBuilder, fields: Map<String, Any?>) {
        // String order here is by UTF-16 code unit, as RFC 8785 asks.
        val named = fields.entries.map { composed(it.key) to it.value }.sortedBy { it.first }
        require(named.zipWithNext().none { (a, b) -> a.first == b.first }) { "two fields have the same name" }
        out.append('{')
        named.forEachIndexed { i, (k, v) -> if (i > 0) out.append(','); text(out, k); out.append(':'); write(out, v) }
        out.append('}')
    }

    private fun list(out: StringBuilder, items: List<*>) {
        out.append('[')
        items.forEachIndexed { i, v -> if (i > 0) out.append(','); write(out, v) }
        out.append(']')
    }

    private fun composed(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

    private fun text(out: StringBuilder, raw: String) {
        val s = composed(raw)
        out.append('"')
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == '\t' -> out.append("\\t")
                c == '\n' -> out.append("\\n")
                c.code == 0x0C -> out.append("\\f")
                c == '\r' -> out.append("\\r")
                c < ' ' -> out.append("\\u").append("%04x".format(c.code))
                c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> { out.append(c).append(s[i + 1]); i++ }
                c.isSurrogate() -> throw IllegalArgumentException("text holds half a character")
                else -> out.append(c)
            }
            i++
        }
        out.append('"')
    }
}
