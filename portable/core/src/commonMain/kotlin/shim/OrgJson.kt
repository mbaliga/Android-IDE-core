// SPDX-License-Identifier: GPL-3.0-or-later
// org.json, written fresh against its documented behaviour (keys keep the order they were put in, as on
// Android), so that the shared code's readers and writers compile unchanged.
@file:Suppress("unused", "PackageDirectoryMismatch")

package org.json

open class JSONException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class JSONObject() {
    private val m = LinkedHashMap<String, Any>()
    constructor(text: String) : this() { val t = JSONTokener(text); t.readObjectInto(this); t.expectEnd() }
    constructor(t: JSONTokener) : this() { t.readObjectInto(this) }
    constructor(from: Map<*, *>) : this() { for ((k, v) in from) if (v != null) m[k.toString()] = wrap(v) }

    fun length() = m.size
    fun isEmpty() = m.isEmpty()
    fun has(k: String) = m.containsKey(k)
    fun isNull(k: String) = m[k].let { it == null || it === NULL }
    fun keys(): Iterator<String> = m.keys.toList().iterator()
    fun keySet(): Set<String> = m.keys
    fun names(): JSONArray? = if (m.isEmpty()) null else JSONArray(m.keys)
    fun remove(k: String): Any? = m.remove(k)
    fun toMap(): Map<String, Any?> = m.mapValues { (_, v) -> plain(v) }

    fun put(k: String, v: Any?): JSONObject { if (v == null) m.remove(k) else m[k] = wrap(check(v)); return this }
    fun put(k: String, v: Int): JSONObject { m[k] = v; return this }
    fun put(k: String, v: Long): JSONObject { m[k] = v; return this }
    fun put(k: String, v: Double): JSONObject { m[k] = check(v); return this }
    fun put(k: String, v: Boolean): JSONObject { m[k] = v; return this }
    fun putOpt(k: String?, v: Any?): JSONObject { if (k != null && v != null) put(k, v); return this }

    fun opt(k: String?): Any? = m[k]
    fun get(k: String): Any = m[k] ?: throw JSONException("No value for $k")
    fun getString(k: String): String = get(k).let { if (it === NULL) throw JSONException("Value at $k is null") else it.toString() }
    fun getInt(k: String): Int = num(get(k))?.toInt() ?: bad(k, "int")
    fun getLong(k: String): Long = num(get(k))?.toLong() ?: bad(k, "long")
    fun getDouble(k: String): Double = num(get(k))?.toDouble() ?: bad(k, "double")
    fun getBoolean(k: String): Boolean = bool(get(k)) ?: bad(k, "boolean")
    fun getJSONObject(k: String): JSONObject = get(k) as? JSONObject ?: bad(k, "JSONObject")
    fun getJSONArray(k: String): JSONArray = get(k) as? JSONArray ?: bad(k, "JSONArray")
    fun optString(k: String): String = optString(k, "")
    @Suppress("UNCHECKED_CAST") private fun <T> loose(v: String?): T = v as T
    /** [d] may be null, and then so may the answer, as in org.json. */
    fun optString(k: String, d: String?): String = loose(m[k]?.toString() ?: d)
    fun optInt(k: String): Int = optInt(k, 0)
    fun optInt(k: String, d: Int): Int = num(m[k])?.toInt() ?: d
    fun optLong(k: String): Long = optLong(k, 0L)
    fun optLong(k: String, d: Long): Long = num(m[k])?.toLong() ?: d
    fun optDouble(k: String): Double = optDouble(k, Double.NaN)
    fun optDouble(k: String, d: Double): Double = num(m[k])?.toDouble() ?: d
    fun optBoolean(k: String): Boolean = optBoolean(k, false)
    fun optBoolean(k: String, d: Boolean): Boolean = bool(m[k]) ?: d
    fun optJSONObject(k: String): JSONObject? = m[k] as? JSONObject
    fun optJSONArray(k: String): JSONArray? = m[k] as? JSONArray

    fun similar(o: Any?): Boolean = o is JSONObject && o.m.keys == m.keys && m.all { (k, v) -> alike(v, o.m[k]) }
    override fun toString(): String = buildString { write(this, this@JSONObject, 0, 0) }
    fun toString(indent: Int): String = buildString { write(this, this@JSONObject, indent, 0) }
    private fun bad(k: String, t: String): Nothing = throw JSONException("Value ${m[k]} at $k cannot be converted to $t")

    companion object {
        val NULL: Any = object { override fun toString() = "null"; override fun equals(other: Any?) = other == null || other === this; override fun hashCode() = 0 }
        fun wrap(v: Any?): Any = when (v) {
            null -> NULL
            is JSONObject, is JSONArray, is String, is Boolean, is Number -> v
            is Map<*, *> -> JSONObject(v)
            is Collection<*> -> JSONArray(v)
            is Array<*> -> JSONArray(v.toList())
            else -> if (v === NULL) v else v.toString()
        }
        internal fun check(v: Any): Any { if (v is Double && !v.isFinite() || v is Float && !v.isFinite()) throw JSONException("Forbidden numeric value: $v"); return v }
        internal fun num(v: Any?): Number? = when (v) { is Number -> v; is String -> v.trim().let { it.toLongOrNull() ?: it.toDoubleOrNull() }; else -> null }
        internal fun bool(v: Any?): Boolean? = when (v) { is Boolean -> v; is String -> if (v.equals("true", true)) true else if (v.equals("false", true)) false else null; else -> null }
        internal fun plain(v: Any?): Any? = when { v === NULL -> null; v is JSONObject -> v.toMap(); v is JSONArray -> v.toList(); else -> v }
        internal fun alike(a: Any?, b: Any?): Boolean = when (a) { is JSONObject -> a.similar(b); is JSONArray -> a.similar(b); is Number -> b is Number && (a == b || a.toDouble() == b.toDouble()); else -> a == b }
        fun numberToString(n: Number): String {
            if (n is Double || n is Float) {
                val d = n.toDouble()
                if (!d.isFinite()) throw JSONException("JSON does not allow non-finite numbers.")
                if (d == kotlin.math.floor(d) && kotlin.math.abs(d) < 1e15) return if (d == 0.0 && 1.0 / d < 0) "-0" else d.toLong().toString()
            }
            return n.toString()
        }
        fun quote(s: String?): String {
            if (s.isNullOrEmpty()) return "\"\""
            return buildString(s.length + 8) {
                append('"'); var last = ' '
                for (c in s) {
                    when {
                        c == '"' || c == '\\' -> { append('\\'); append(c) }
                        c == '/' -> { if (last == '<') append('\\'); append(c) }
                        c == '\n' -> append("\\n"); c == '\r' -> append("\\r"); c == '\t' -> append("\\t")
                        c == '\b' -> append("\\b"); c == '\u000C' -> append("\\f")
                        c < ' ' || c in '\u0080'..'\u009f' || c == '\u2028' || c == '\u2029' -> append("\\u" + c.code.toString(16).padStart(4, '0'))
                        else -> append(c)
                    }
                    last = c
                }
                append('"')
            }
        }
        internal fun write(out: StringBuilder, v: Any?, indent: Int, depth: Int) {
            fun nl(d: Int) { if (indent > 0) { out.append('\n'); repeat(indent * d) { out.append(' ') } } }
            when (v) {
                null -> out.append("null")
                is JSONObject -> {
                    if (v.m.isEmpty()) { out.append("{}"); return }
                    out.append('{'); var first = true
                    for ((k, x) in v.m) { if (!first) out.append(','); first = false; nl(depth + 1); out.append(quote(k)).append(if (indent > 0) ": " else ":"); write(out, x, indent, depth + 1) }
                    nl(depth); out.append('}')
                }
                is JSONArray -> {
                    if (v.length() == 0) { out.append("[]"); return }
                    out.append('[')
                    for (i in 0 until v.length()) { if (i > 0) out.append(','); nl(depth + 1); write(out, v.opt(i), indent, depth + 1) }
                    nl(depth); out.append(']')
                }
                is Number -> out.append(numberToString(v))
                is Boolean -> out.append(v)
                else -> if (v === NULL) out.append("null") else out.append(quote(v.toString()))
            }
        }
    }
}

class JSONArray() : Iterable<Any> {
    private val l = ArrayList<Any>()
    constructor(text: String) : this() { val t = JSONTokener(text); t.readArrayInto(this); t.expectEnd() }
    constructor(t: JSONTokener) : this() { t.readArrayInto(this) }
    constructor(from: Collection<*>) : this() { from.forEach { l += JSONObject.wrap(it) } }

    fun length() = l.size
    fun isEmpty() = l.isEmpty()
    override fun iterator(): Iterator<Any> = l.iterator()
    fun put(v: Any?): JSONArray { l += JSONObject.wrap(v?.let { JSONObject.check(it) }); return this }
    fun put(i: Int, v: Any?): JSONArray { while (l.size <= i) l += JSONObject.NULL; l[i] = JSONObject.wrap(v); return this }
    fun remove(i: Int): Any? = if (i in l.indices) l.removeAt(i) else null
    fun opt(i: Int): Any? = l.getOrNull(i)
    fun get(i: Int): Any = l.getOrNull(i) ?: throw JSONException("Index $i out of range [0..${l.size})")
    fun isNull(i: Int) = l.getOrNull(i).let { it == null || it === JSONObject.NULL }
    fun getString(i: Int): String = get(i).let { if (it === JSONObject.NULL) throw JSONException("Value at $i is null") else it.toString() }
    fun getInt(i: Int): Int = JSONObject.num(get(i))?.toInt() ?: bad(i)
    fun getLong(i: Int): Long = JSONObject.num(get(i))?.toLong() ?: bad(i)
    fun getDouble(i: Int): Double = JSONObject.num(get(i))?.toDouble() ?: bad(i)
    fun getBoolean(i: Int): Boolean = JSONObject.bool(get(i)) ?: bad(i)
    fun getJSONObject(i: Int): JSONObject = get(i) as? JSONObject ?: bad(i)
    fun getJSONArray(i: Int): JSONArray = get(i) as? JSONArray ?: bad(i)
    fun optString(i: Int): String = optString(i, "")
    fun optString(i: Int, d: String): String = l.getOrNull(i)?.toString() ?: d
    fun optInt(i: Int): Int = optInt(i, 0)
    fun optInt(i: Int, d: Int): Int = JSONObject.num(l.getOrNull(i))?.toInt() ?: d
    fun optLong(i: Int): Long = optLong(i, 0L)
    fun optLong(i: Int, d: Long): Long = JSONObject.num(l.getOrNull(i))?.toLong() ?: d
    fun optDouble(i: Int): Double = optDouble(i, Double.NaN)
    fun optDouble(i: Int, d: Double): Double = JSONObject.num(l.getOrNull(i))?.toDouble() ?: d
    fun optBoolean(i: Int): Boolean = optBoolean(i, false)
    fun optBoolean(i: Int, d: Boolean): Boolean = JSONObject.bool(l.getOrNull(i)) ?: d
    fun optJSONObject(i: Int): JSONObject? = l.getOrNull(i) as? JSONObject
    fun optJSONArray(i: Int): JSONArray? = l.getOrNull(i) as? JSONArray
    fun toList(): List<Any?> = l.map { JSONObject.plain(it) }
    fun similar(o: Any?): Boolean = o is JSONArray && o.l.size == l.size && l.indices.all { JSONObject.alike(l[it], o.l[it]) }
    override fun toString(): String = buildString { JSONObject.write(this, this@JSONArray, 0, 0) }
    fun toString(indent: Int): String = buildString { JSONObject.write(this, this@JSONArray, indent, 0) }
    private fun bad(i: Int): Nothing = throw JSONException("Value ${l[i]} at $i cannot be converted")
}

class JSONTokener(private val s: String) {
    private var p = if (s.startsWith("\uFEFF")) 1 else 0
    private var depth = 0

    fun more(): Boolean { ws(); return p < s.length }
    fun nextValue(): Any {
        ws()
        if (p >= s.length) fail("End of input")
        return when (val c = s[p]) {
            '{' -> JSONObject().also { readObjectInto(it) }
            '[' -> JSONArray().also { readArrayInto(it) }
            '"', '\'' -> string(c)
            else -> literal()
        }
    }
    internal fun expectEnd() { ws(); if (p < s.length) fail("Unexpected text after the value") }
    internal fun readObjectInto(o: JSONObject) {
        ws(); if (p >= s.length || s[p] != '{') fail("A JSONObject text must begin with '{'")
        enter(); p++; ws()
        if (p < s.length && s[p] == '}') { p++; depth--; return }
        while (true) {
            ws(); if (p >= s.length) fail("Unterminated object")
            val k = if (s[p] == '"' || s[p] == '\'') string(s[p]) else literal().toString()
            ws(); if (p >= s.length || s[p] != ':') fail("Expected ':' after $k")
            p++; o.put(k, nextValue()); ws()
            if (p >= s.length) fail("Unterminated object")
            when (s[p++]) { ',', ';' -> { ws(); if (p < s.length && s[p] == '}') { p++; depth--; return } }; '}' -> { depth--; return }; else -> { p--; fail("Expected a ',' or '}'") } }
        }
    }
    internal fun readArrayInto(a: JSONArray) {
        ws(); if (p >= s.length || s[p] != '[') fail("A JSONArray text must start with '['")
        enter(); p++; ws()
        if (p < s.length && s[p] == ']') { p++; depth--; return }
        while (true) {
            a.put(nextValue()); ws()
            if (p >= s.length) fail("Unterminated array")
            when (s[p++]) { ',', ';' -> { ws(); if (p < s.length && s[p] == ']') { p++; depth--; return } }; ']' -> { depth--; return }; else -> { p--; fail("Expected a ',' or ']'") } }
        }
    }
    private fun enter() { if (++depth > 512) fail("JSON nested too deeply") }
    private fun string(q: Char): String {
        p++; val b = StringBuilder()
        while (true) {
            if (p >= s.length) fail("Unterminated string")
            val c = s[p++]
            when {
                c == q -> return b.toString()
                c == '\n' || c == '\r' -> fail("Unterminated string")
                c == '\\' -> { if (p >= s.length) fail("Unterminated escape"); when (val e = s[p++]) {
                    'n' -> b.append('\n'); 'r' -> b.append('\r'); 't' -> b.append('\t'); 'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                    'u' -> { if (p + 4 > s.length) fail("Unterminated escape"); b.append((s.substring(p, p + 4).toIntOrNull(16) ?: fail("Illegal escape")).toChar()); p += 4 }
                    '"', '\'', '\\', '/' -> b.append(e)
                    else -> fail("Illegal escape")
                } }
                else -> b.append(c)
            }
        }
    }
    private fun literal(): Any {
        val from = p
        while (p < s.length && s[p] >= ' ' && s[p] !in ",:]}/\\\"[{;=#") p++
        val t = s.substring(from, p).trim()
        if (t.isEmpty()) fail("Missing value")
        if (t.equals("true", true)) return true
        if (t.equals("false", true)) return false
        if (t.equals("null", true)) return JSONObject.NULL
        if (t[0].isDigit() || t[0] == '-') {
            if (t.none { it == '.' || it == 'e' || it == 'E' } && t != "-0") t.toLongOrNull()?.let { return if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
            t.toDoubleOrNull()?.takeIf { d -> d.isFinite() && t.none { it == 'x' || it == 'f' || it == 'd' } }?.let { return it }
        }
        return t
    }
    private fun ws() { while (p < s.length && s[p] <= ' ') p++ }
    private fun fail(m: String): Nothing = throw JSONException("$m at character $p")
}
