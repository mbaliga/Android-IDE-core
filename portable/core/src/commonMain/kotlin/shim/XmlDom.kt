// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")
package org.w3c.dom
import org.xml.sax.XmlScan
open class Node(open val nodeValue: String?, val parentNode: Element?) {
    internal val kids = ArrayList<Node>()
    val childNodes: NodeList get() = NodeList(kids)
    open val textContent: String get() = nodeValue ?: kids.joinToString("") { it.textContent }
    open val localName: String? get() = null
    open val namespaceURI: String? get() = null
}
class NodeList internal constructor(private val l: List<Node>) { val length get() = l.size; fun item(i: Int): Node? = l.getOrNull(i) }
class Attr(name: String, v: String, override val namespaceURI: String?) : Node(v, null) { override val nodeValue: String = v; val nodeName = name; val name = name; val value = v; override val localName = name.substringAfter(':') }
class NamedNodeMap internal constructor(private val l: List<Attr>) { val length get() = l.size; fun item(i: Int): Attr = l[i] }
class Element internal constructor(val tagName: String, a: List<Pair<String, String>>, parent: Element?, private val ns: Map<String, String>) : Node(null, parent) {
    val nodeName get() = tagName
    override val localName get() = tagName.substringAfter(':')
    override val namespaceURI get() = ns[if (':' in tagName) tagName.substringBefore(':') else ""]
    private val at = a.map { (k, v) -> Attr(k, v, if (':' in k) ns[k.substringBefore(':')] else null) }
    val attributes get() = NamedNodeMap(at)
    fun hasAttribute(n: String) = at.any { it.name == n }
    fun getAttribute(n: String): String = at.firstOrNull { it.name == n }?.value ?: ""
    fun getAttributeNS(u: String?, l: String): String = at.firstOrNull { it.localName == l && it.namespaceURI == u }?.value ?: ""
    fun getElementsByTagNameNS(u: String, l: String) = NodeList(ArrayList<Node>().also { gather(this, u, l, it) })
    internal companion object { fun gather(n: Node, u: String, l: String, out: MutableList<Node>) { for (k in n.kids) if (k is Element) { if ((u == "*" || k.namespaceURI == u) && k.localName == l) out += k; gather(k, u, l, out) } } }
    internal val scope get() = ns
}
class Document internal constructor() {
    lateinit var documentElement: Element private set
    fun getElementsByTagNameNS(u: String, l: String): NodeList { val out = ArrayList<Node>(); val r = documentElement; if (r.namespaceURI == u && r.localName == l) out += r; Element.gather(r, u, l, out); return NodeList(out) }
    internal val sink = object : XmlScan.Sink {
        private var cur: Element? = null
        override fun open(q: String, a: List<Pair<String, String>>) {
            val ns = HashMap(cur?.scope ?: mapOf("xml" to "http://www.w3.org/XML/1998/namespace"))
            for ((k, v) in a) if (k == "xmlns") ns[""] = v else if (k.startsWith("xmlns:")) ns[k.drop(6)] = v
            val e = Element(q, a, cur, ns); if (cur == null) documentElement = e else cur!!.kids += e; cur = e
        }
        override fun close(q: String) { cur = cur?.parentNode }
        override fun text(s: String) { cur?.let { it.kids += Node(s, it) } }
    }
}
