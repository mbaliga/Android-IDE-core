// SPDX-License-Identifier: GPL-3.0-or-later
// A small XML reader with SAX and DOM faces. No DTDs, no entities beyond the five and numbers, no network.
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package org.xml.sax

import java.io.ByteArrayInputStream
import java.io.Reader

open class SAXException(m: String?) : Exception(m)
class SAXParseException(m: String?) : SAXException(m)
class InputSource { internal val bytes: ByteArray; constructor(i: java.io.InputStream) { bytes = i.readAllBytes() }; constructor(r: Reader) { bytes = r.readText().encodeToByteArray() } }
class Attributes internal constructor(private val l: List<Pair<String, String>>) {
    val length get() = l.size
    fun getQName(i: Int) = l[i].first
    fun getValue(i: Int) = l[i].second
    fun getValue(q: String): String? = l.firstOrNull { it.first == q }?.second
    fun getLocalName(i: Int) = l[i].first.substringAfter(':')
}

internal object XmlScan {
    interface Sink { fun open(q: String, a: List<Pair<String, String>>); fun close(q: String); fun text(s: String) }
    fun decode(b: ByteArray): String {
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        val head = String(b, 0, minOf(200, b.size), Charsets.ISO_8859_1)
        val enc = Regex("""^\s*<\?xml[^>]*encoding=["']([A-Za-z0-9._-]+)["']""").find(head)?.groupValues?.get(1)
        val cs = enc?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() }?.takeIf { !it.name().startsWith("UTF-16") } ?: Charsets.UTF_8
        return String(b, cs).removePrefix("\uFEFF")
    }
    fun run(x: String, s: Sink) {
        var i = 0; val stack = ArrayList<String>(); var seen = false
        fun bad(m: String): Nothing = throw SAXParseException(m)
        fun find(t: String, at: Int): Int = x.indexOf(t, at).also { if (it < 0) bad("XML document structures must start and end within the same entity.") }
        while (i < x.length) {
            if (x[i] != '<') { val e = x.indexOf('<', i).let { if (it < 0) x.length else it }; val t = x.substring(i, e)
                if (stack.isEmpty()) { if (t.isNotBlank()) bad("Content is not allowed here.") } else s.text(entities(t.replace("\r\n", "\n"))); i = e; continue }
            when {
                x.startsWith("<!--", i) -> i = find("-->", i + 4) + 3
                x.startsWith("<![CDATA[", i) -> { val e = find("]]>", i); s.text(x.substring(i + 9, e)); i = e + 3 }
                x.startsWith("<?", i) -> i = find("?>", i) + 2
                x.startsWith("<!DOCTYPE", i) -> { var d = 0; var j = i; while (true) { if (j >= x.length) bad("unterminated DOCTYPE"); val c = x[j++]; if (c == '[') d++; if (c == ']') d--; if (c == '>' && d == 0) break }; i = j }
                x.startsWith("</", i) -> { val e = find(">", i); val q = x.substring(i + 2, e).trim(); if (stack.isEmpty() || stack.last() != q) bad("The element type \"${stack.lastOrNull()}\" must be terminated by the matching end-tag."); stack.removeAt(stack.size - 1); s.close(q); i = e + 1 }
                else -> {
                    if (stack.isEmpty() && seen) bad("The markup in the document following the root element must be well-formed.")
                    var j = i + 1; while (j < x.length && !x[j].isWhitespace() && x[j] != '>' && x[j] != '/') j++
                    val q = x.substring(i + 1, j); if (q.isEmpty() || !(q[0].isLetter() || q[0] == '_' || q[0] == ':')) bad("The content of elements must consist of well-formed character data or markup.")
                    val a = ArrayList<Pair<String, String>>()
                    while (true) {
                        while (j < x.length && x[j].isWhitespace()) j++
                        if (j >= x.length) bad("unterminated element")
                        if (x[j] == '>' || x[j] == '/') break
                        val eq = x.indexOf('=', j); if (eq < 0) bad("attribute without a value"); val n = x.substring(j, eq).trim()
                        if (n.isEmpty() || n.any { it.isWhitespace() || it == '>' || it == '<' }) bad("attribute without a value")
                        j = eq + 1; while (j < x.length && x[j].isWhitespace()) j++
                        if (j >= x.length || x[j] != '"' && x[j] != '\'') bad("Open quote is expected for attribute \"$n\".")
                        val e = find(x[j].toString(), j + 1); val v = x.substring(j + 1, e); if ('<' in v) bad("The value of attribute \"$n\" must not contain the '<' character.")
                        if (a.any { it.first == n }) bad("Attribute \"$n\" was already specified.")
                        a += n to entities(v.replace('\n', ' ').replace('\t', ' ').replace("\r", "")); j = e + 1
                    }
                    seen = true; s.open(q, a)
                    if (x[j] == '/') { if (j + 1 >= x.length || x[j + 1] != '>') bad("expected '>'"); s.close(q); i = j + 2 } else { stack += q; i = j + 1; if (stack.size > 2000) bad("nested too deeply") }
                }
            }
        }
        if (stack.isNotEmpty()) bad("XML document structures must start and end within the same entity.")
        if (!seen) bad("Premature end of file.")
    }
    private fun entities(t: String): String {
        if ('&' !in t) return t
        return buildString { var i = 0
            while (i < t.length) { val c = t[i]; if (c != '&') { append(c); i++; continue }
                val e = t.indexOf(';', i); if (e < 0) throw SAXParseException("The reference must end with ';'")
                val n = t.substring(i + 1, e)
                when { n == "amp" -> append('&'); n == "lt" -> append('<'); n == "gt" -> append('>'); n == "quot" -> append('"'); n == "apos" -> append('\'')
                    n.startsWith("#") -> { val cp = (if (n.startsWith("#x")) n.drop(2).toIntOrNull(16) else n.drop(1).toIntOrNull()); if (cp == null || cp !in 1..0x10FFFF) throw SAXParseException("bad character reference"); append(Character.toString(cp)) }
                    else -> throw SAXParseException("The entity \"$n\" was referenced, but not declared.") }
                i = e + 1 } }
    }
}

class XMLReader { var contentHandler: org.xml.sax.helpers.DefaultHandler? = null; var errorHandler: org.xml.sax.helpers.DefaultHandler? = null
    fun setEntityResolver(f: (String?, String?) -> InputSource) {}
    fun parse(i: InputSource) { val h = contentHandler!!; h.startDocument()
        XmlScan.run(XmlScan.decode(i.bytes), object : XmlScan.Sink {
            override fun open(q: String, a: List<Pair<String, String>>) = h.startElement("", q.substringAfter(':'), q, Attributes(a))
            override fun close(q: String) = h.endElement("", q.substringAfter(':'), q)
            override fun text(s: String) { val c = s.toCharArray(); h.characters(c, 0, c.size) }
        }); h.endDocument() } }
