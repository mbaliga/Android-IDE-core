package dev.fonebrew.domain.record

import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON for the record's lines. Written here rather than by org.json so that keys keep the order they
 * were given in, and a line reads the same on every phone.
 */
object RunJson {
    fun write(map: Map<String, Any?>): String = StringBuilder().also { value(it, map) }.toString()

    private fun value(out: StringBuilder, v: Any?) {
        when (v) {
            null -> out.append("null")
            is Boolean, is Int, is Long -> out.append(v)
            is Double -> if (v.isNaN() || v.isInfinite()) out.append("null") else if (v == Math.rint(v) && Math.abs(v) < 1e15) out.append(v.toLong()) else out.append(v)
            is Number -> out.append(v)
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, x) in v) {
                    if (!first) out.append(',')
                    first = false
                    text(out, k.toString()); out.append(':'); value(out, x)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                v.forEachIndexed { i, x -> if (i > 0) out.append(','); value(out, x) }
                out.append(']')
            }
            else -> text(out, v.toString())
        }
    }

    private fun text(out: StringBuilder, s: String) {
        out.append('"')
        for (i in s.indices) {
            val c = s[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                // Line separators would split a line for some readers; half a surrogate pair is not UTF-8.
                c < ' ' || c == '\u2028' || c == '\u2029' || c == '\u007f' || loneSurrogate(s, i) -> out.append("\\u%04x".format(c.code))
                else -> out.append(c)
            }
        }
        out.append('"')
    }

    private fun loneSurrogate(s: String, i: Int): Boolean = when {
        s[i].isHighSurrogate() -> i + 1 >= s.length || !s[i + 1].isLowSurrogate()
        s[i].isLowSurrogate() -> i == 0 || !s[i - 1].isHighSurrogate()
        else -> false
    }

    /** One line as plain maps and lists, or null when it isn't a JSON object. */
    fun read(line: String): Map<String, Any?>? = try {
        plain(JSONObject(line))
    } catch (e: org.json.JSONException) {
        null
    } catch (e: StackOverflowError) {
        null // nested past any sense
    }

    private fun plain(o: JSONObject): Map<String, Any?> = LinkedHashMap<String, Any?>().also { m -> for (k in o.keys()) m[k] = plain(o.opt(k)) }

    private fun plain(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONObject -> plain(v)
        is JSONArray -> List(v.length()) { plain(v.opt(it)) }
        else -> v
    }
}

/** Reading loosely typed fields without a cast that can throw. */
internal fun Map<*, *>.str(key: String): String? = this[key] as? String
internal fun Map<*, *>.num(key: String): Long? = when (val v = this[key]) { is Number -> v.toLong(); is String -> v.toLongOrNull(); else -> null }
internal fun Map<*, *>.map(key: String): Map<*, *>? = this[key] as? Map<*, *>
internal fun Map<*, *>.list(key: String): List<*>? = this[key] as? List<*>
internal fun Map<*, *>.flag(key: String): Boolean = this[key] == true
