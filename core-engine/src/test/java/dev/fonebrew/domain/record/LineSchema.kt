package dev.fonebrew.domain.record

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** As much of JSON Schema as docs/format/run-record.schema.json uses. An unknown keyword fails, so the schema can't outgrow it unseen. */
class LineSchema(private val root: JSONObject) {
    fun problems(line: String): List<String> = ArrayList<String>().also { check(JSONObject(line), root, "", it) }

    private fun check(v: Any?, s: JSONObject, at: String, out: MutableList<String>) {
        for (k in s.keys()) when (k) {
            "\$schema", "\$id", "\$comment", "\$defs", "title", "description", "then" -> Unit
            "\$ref" -> check(v, root.getJSONObject("\$defs").getJSONObject(s.getString(k).removePrefix("#/\$defs/")), at, out)
            "type" -> if (!isA(v, s.getString(k))) out += "$at should be ${s.getString(k)} but is $v"
            "required" -> if (v is JSONObject) s.getJSONArray(k).each { if (!v.has(it.toString())) out += "$at/$it is missing" }
            "properties" -> if (v is JSONObject) { val p = s.getJSONObject(k); for (n in p.keys()) if (v.has(n)) check(v.get(n), p.getJSONObject(n), "$at/$n", out) }
            "additionalProperties" -> if (v is JSONObject) for (n in v.keys()) check(v.get(n), s.getJSONObject(k), "$at/$n", out)
            "items" -> if (v is JSONArray) v.each { check(it, s.getJSONObject(k), "$at[]", out) }
            "enum" -> { var ok = false; s.getJSONArray(k).each { if (it == v) ok = true }; if (!ok) out += "$at can't be $v" }
            "const" -> if (s.get(k) != v) out += "$at should be ${s.get(k)}"
            "pattern" -> if (v is String && !Regex(s.getString(k)).containsMatchIn(v)) out += "$at doesn't look right: $v"
            "minimum" -> if (v is Number && v.toLong() < s.getLong(k)) out += "$at is below ${s.getLong(k)}"
            "allOf" -> s.getJSONArray(k).each { check(v, it as JSONObject, at, out) }
            "if" -> { val test = ArrayList<String>(); check(v, s.getJSONObject(k), at, test); if (test.isEmpty()) check(v, s.getJSONObject("then"), at, out) }
            else -> error("schema keyword $k isn't checked here")
        }
    }

    private fun isA(v: Any?, type: String) = when (type) {
        "object" -> v is JSONObject; "array" -> v is JSONArray; "string" -> v is String; "boolean" -> v is Boolean
        "integer" -> v is Int || v is Long; else -> error("type $type isn't checked here")
    }

    private inline fun JSONArray.each(f: (Any?) -> Unit) { for (i in 0 until length()) f(get(i)) }

    companion object {
        fun load(): LineSchema = LineSchema(JSONObject(file("docs/format/run-record.schema.json").readText()))
        /** Tests run from the module or from the root, depending on who starts them. */
        fun file(path: String): File = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, path) }.first { it.exists() }
    }
}
