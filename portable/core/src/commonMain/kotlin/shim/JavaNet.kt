// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.net

class URISyntaxException(input: String, reason: String) : Exception("$reason: $input")
open class SocketException(m: String? = null) : java.io.IOException(m)
class SocketTimeoutException(m: String? = null) : java.io.IOException(m)
class UnknownHostException(m: String? = null) : java.io.IOException(m)

object URLEncoder {
    fun encode(s: String, cs: String): String = buildString {
        for (b in s.encodeToByteArray()) { val c = b.toInt() and 0xff; val ch = c.toChar()
            if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch in ".-*_") append(ch) else if (ch == ' ') append('+') else append('%').append(c.toString(16).uppercase().padStart(2, '0')) }
    }
}
object URLDecoder {
    fun decode(s: String, cs: String): String {
        val o = java.io.ByteArrayOutputStream(s.length); var i = 0
        while (i < s.length) when (val c = s[i]) {
            '+' -> { o.write(32); i++ }
            '%' -> { val v = if (i + 3 <= s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
                o.write(v ?: throw IllegalArgumentException("Illegal hex characters in escape (%) pattern")); i += 3 }
            else -> { val n = if (c.isHighSurrogate() && i + 1 < s.length) 2 else 1; o.write(s.substring(i, i + n).encodeToByteArray()); i += n }
        }
        return o.toByteArray().decodeToString()
    }
}

/** RFC 2396 as java.net.URI reads it, for the parts the shared code asks about. Refuses what that class refuses. */
class URI(private val text: String) {
    private val s0: String?; val rawAuthority: String?; val rawPath: String?; val rawQuery: String?; val rawFragment: String?; val rawUserInfo: String?; private val h0: String?; val port: Int
    // Null when absent. Typed as the shared code reads them: it checks for null first, then calls them.
    @Suppress("UNCHECKED_CAST") private fun <T> loose(v: String?): T = v as T
    val scheme: String get() = loose(s0)
    val host: String get() = loose(h0)
    init {
        var i = 0
        while (i < text.length) { val c = text[i]
            if (c == '%') { if (i + 3 > text.length || text.substring(i + 1, i + 3).toIntOrNull(16) == null) throw URISyntaxException(text, "Malformed escape pair"); i += 3; continue }
            if (c <= ' ' || c in "\"<>\\^`{|}" || c == '\u007f') throw URISyntaxException(text, "Illegal character at index $i"); i++ }
        val m = Regex("""^(?:([^:/?#]+):)?(?://([^/?#]*))?([^?#]*)(?:\?([^#]*))?(?:#(.*))?$""").matchEntire(text) ?: throw URISyntaxException(text, "Not a URI")
        fun g(n: Int) = m.groups[n]?.value
        s0 = g(1); if (s0 != null && !Regex("[A-Za-z][A-Za-z0-9+.-]*").matches(s0)) throw URISyntaxException(text, "Illegal character in scheme name")
        if (text.startsWith(":")) throw URISyntaxException(text, "Expected scheme name")
        rawAuthority = g(2)?.ifEmpty { null }; rawPath = g(3); rawQuery = g(4); rawFragment = g(5)
        if (s0 != null && g(2) == null && rawPath.isNullOrEmpty() && rawQuery == null) throw URISyntaxException(text, "Expected scheme-specific part")
        val a = rawAuthority; var ui: String? = null; var h: String? = null; var p = -1
        if (a != null) {
            val at = a.lastIndexOf('@'); if (at >= 0) ui = a.substring(0, at)
            val hp = a.substring(at + 1)
            val r = Regex("""^(\[[0-9A-Fa-f:.%a-z]+\]|[A-Za-z0-9.-]+)(?::(\d*))?$""").matchEntire(hp)
            if (r != null && okHost(r.groupValues[1])) { h = r.groupValues[1]; p = r.groupValues[2].toIntOrNull() ?: -1 } else ui = null
        }
        rawUserInfo = ui; h0 = h; port = p
    }
    /** RFC 3986 section 5.2, near enough for following a redirect. */
    fun resolve(s: String): URI {
        val r = URI(s); if (r.s0 != null) return r
        val base = "$scheme:"; if (r.rawAuthority != null) return URI(base + s)
        val pre = base + "//" + (rawAuthority ?: "")
        val q = r.rawQuery?.let { "?$it" } ?: ""; val f = r.rawFragment?.let { "#$it" } ?: ""
        if (r.rawPath.isNullOrEmpty()) return URI(pre + (rawPath ?: "") + (if (r.rawQuery != null) q else rawQuery?.let { "?$it" } ?: "") + f)
        val p = if (r.rawPath.startsWith("/")) r.rawPath else (rawPath ?: "").substringBeforeLast('/', "") + "/" + r.rawPath
        val out = ArrayList<String>(); val seg = p.drop(1).split('/')
        seg.forEachIndexed { i, x -> when (x) { "." -> if (i == seg.lastIndex) out += ""; ".." -> { if (out.isNotEmpty()) out.removeAt(out.size - 1); if (i == seg.lastIndex) out += "" }; else -> out += x } }
        return URI(pre + "/" + out.joinToString("/") + q + f)
    }
    private fun okHost(h: String): Boolean = h.startsWith("[") || h.trimEnd('.').split('.').let { l -> l.all { it.isNotEmpty() && !it.startsWith("-") && !it.endsWith("-") } && (l.last()[0].isLetter() || (l.size == 4 && l.all { x -> x.toIntOrNull() in 0..255 })) }
    private fun un(s: String?) = s?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
    val userInfo get() = un(rawUserInfo)
    val path get() = un(rawPath)
    val query get() = un(rawQuery)
    val fragment get() = un(rawFragment)
    val authority get() = un(rawAuthority)
    val isAbsolute get() = s0 != null
    override fun toString() = text
    companion object { fun create(s: String) = try { URI(s) } catch (e: URISyntaxException) { throw IllegalArgumentException(e.message, e) } }
}
