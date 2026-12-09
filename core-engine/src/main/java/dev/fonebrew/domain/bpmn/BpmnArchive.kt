package dev.fonebrew.domain.bpmn

import org.w3c.dom.Element
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Serialises a [BpmnGraph] to/from standard BPMN 2.0 XML (the loop interchange
 * format — docs/design/workflow-builder.md §1). Dependency-light on purpose:
 * hand-built XML on write, the JDK/Android `javax.xml` DOM on read (no new
 * library — same minimal-surface stance as `TreeArchive`/`Converters`).
 *
 * A `.bpmn` opens in any BPMN tool; Fonebrew's own data rides in a single
 * `<fonebrew:meta …/>` extension element per node (files written before the rename carry
 * the same element under the legacy `aarso` namespace; [write] never emits it, [read] still accepts it), so the file stays valid-standard.
 */
object BpmnArchive {

    private const val BPMN = "http://www.omg.org/spec/BPMN/20100524/MODEL"
    private const val BPMNDI = "http://www.omg.org/spec/BPMN/20100524/DI"
    private const val DC = "http://www.omg.org/spec/DD/20100524/DC"
    private const val DI = "http://www.omg.org/spec/DD/20100524/DI"
    private const val XSI = "http://www.w3.org/2001/XMLSchema-instance"
    private const val FONEBREW = "https://fonebrew.dev/bpmn"

    /** Pre-rename namespace — read-only, never written. Files and `.floop` packages in the wild carry it. */
    private const val LEGACY_AARSO = "https://aarso.dev/bpmn"

    /** Thrown by [read] for a document this reader refuses outright (a DOCTYPE, so no entity
     *  expansion or external fetch can ever happen while parsing a loop pulled from a Git host or
     *  a package). Callers already treat any [read] failure as "not a loadable loop". */
    class UnsafeBpmnException(message: String) : IllegalArgumentException(message)

    /**
     * Extension keys ride as XML attribute names on `<fonebrew:meta>`, so each must be an
     * NCName-shaped name. A key with a space, quote, colon or `<` would otherwise produce malformed
     * XML that no reader (this one included) can load back; `xmlns*` would be swallowed as a
     * namespace declaration. Letters/underscore first, then letters, digits, `.`, `-`, `_`.
     */
    fun isValidExtKey(key: String): Boolean {
        if (key.isEmpty() || key.startsWith("xmlns", ignoreCase = true)) return false
        val first = key[0]
        if (!(first == '_' || Character.isLetter(first))) return false
        for (i in 1 until key.length) {
            val c = key[i]
            if (!(Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_')) return false
        }
        return true
    }

    fun write(g: BpmnGraph): String {
        for (n in g.nodes) {
            val bad = n.ext.keys.firstOrNull { !isValidExtKey(it) }
            require(bad == null) { "node '${n.id}' has an extension key that cannot be written as BPMN: \"$bad\"" }
        }
        val s = StringBuilder()
        s.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        s.append("<bpmn:definitions ")
            .append("xmlns:bpmn=\"").append(BPMN).append("\" ")
            .append("xmlns:bpmndi=\"").append(BPMNDI).append("\" ")
            .append("xmlns:dc=\"").append(DC).append("\" ")
            .append("xmlns:di=\"").append(DI).append("\" ")
            .append("xmlns:xsi=\"").append(XSI).append("\" ")
            .append("xmlns:fonebrew=\"").append(FONEBREW).append("\" ")
            .append("id=\"defs_").append(esc(g.id)).append("\" ")
            .append("targetNamespace=\"https://fonebrew.dev/loops\">").append('\n')
        s.append("  <bpmn:process id=\"").append(esc(g.id)).append("\" name=\"").append(esc(g.name))
            .append("\" isExecutable=\"false\">").append('\n')

        for (n in g.nodes) {
            s.append("    <bpmn:").append(n.kind.element).append(" id=\"").append(esc(n.id)).append('"')
            if (n.name.isNotEmpty()) s.append(" name=\"").append(esc(n.name)).append('"')
            s.append('>').append('\n')
            if (n.ext.isNotEmpty()) {
                s.append("      <bpmn:extensionElements><fonebrew:meta")
                for ((k, v) in n.ext) s.append(' ').append(k).append("=\"").append(esc(v)).append('"')
                s.append("/></bpmn:extensionElements>").append('\n')
            }
            for (e in g.incoming(n.id)) s.append("      <bpmn:incoming>").append(esc(e.id)).append("</bpmn:incoming>").append('\n')
            for (e in g.outgoing(n.id)) s.append("      <bpmn:outgoing>").append(esc(e.id)).append("</bpmn:outgoing>").append('\n')
            s.append("    </bpmn:").append(n.kind.element).append('>').append('\n')
        }

        for (e in g.edges) {
            s.append("    <bpmn:sequenceFlow id=\"").append(esc(e.id))
                .append("\" sourceRef=\"").append(esc(e.sourceId))
                .append("\" targetRef=\"").append(esc(e.targetId)).append('"')
            if (e.name != null) s.append(" name=\"").append(esc(e.name)).append('"')
            if (e.condition != null) {
                s.append('>').append('\n')
                s.append("      <bpmn:conditionExpression xsi:type=\"bpmn:tFormalExpression\">")
                    .append(esc(e.condition)).append("</bpmn:conditionExpression>").append('\n')
                s.append("    </bpmn:sequenceFlow>").append('\n')
            } else {
                s.append("/>").append('\n')
            }
        }
        s.append("  </bpmn:process>").append('\n')

        // BPMN-DI: carry each shape's bounds so layout transports.
        s.append("  <bpmndi:BPMNDiagram id=\"diagram_").append(esc(g.id)).append("\">").append('\n')
        s.append("    <bpmndi:BPMNPlane id=\"plane_").append(esc(g.id))
            .append("\" bpmnElement=\"").append(esc(g.id)).append("\">").append('\n')
        for (n in g.nodes) {
            s.append("      <bpmndi:BPMNShape id=\"shape_").append(esc(n.id))
                .append("\" bpmnElement=\"").append(esc(n.id)).append("\">").append('\n')
            s.append("        <dc:Bounds x=\"").append(n.bounds.x).append("\" y=\"").append(n.bounds.y)
                .append("\" width=\"").append(n.bounds.width).append("\" height=\"").append(n.bounds.height)
                .append("\"/>").append('\n')
            s.append("      </bpmndi:BPMNShape>").append('\n')
        }
        for (e in g.edges) {
            s.append("      <bpmndi:BPMNEdge id=\"edge_").append(esc(e.id))
                .append("\" bpmnElement=\"").append(esc(e.id)).append("\"/>").append('\n')
        }
        s.append("    </bpmndi:BPMNPlane>").append('\n')
        s.append("  </bpmndi:BPMNDiagram>").append('\n')
        s.append("</bpmn:definitions>").append('\n')
        return s.toString()
    }

    fun read(xml: String): BpmnGraph {
        // A loop file never needs a DTD. Refusing the DOCTYPE textually works on every platform's
        // parser (Android's DocumentBuilderFactory rejects most of the hardening features below);
        // the features are defence in depth where the platform parser supports them.
        if (xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY")) {
            throw UnsafeBpmnException("BPMN document declares a DOCTYPE or entity; refused (no DTDs or entities are read)")
        }
        val doc = safeFactory().newDocumentBuilder().parse(xml.byteInputStream())
        val process = doc.getElementsByTagNameNS(BPMN, "process").item(0) as Element

        // node bounds from BPMN-DI, keyed by element ref
        val boundsById = HashMap<String, Bounds>()
        val shapes = doc.getElementsByTagNameNS(BPMNDI, "BPMNShape")
        for (i in 0 until shapes.length) {
            val shp = shapes.item(i) as Element
            val b = childNS(shp, DC, "Bounds") ?: continue
            boundsById[shp.getAttribute("bpmnElement")] = Bounds(
                b.getAttribute("x").toDoubleOrNull() ?: 0.0,
                b.getAttribute("y").toDoubleOrNull() ?: 0.0,
                b.getAttribute("width").toDoubleOrNull() ?: 130.0,
                b.getAttribute("height").toDoubleOrNull() ?: 64.0,
            )
        }

        val nodes = ArrayList<BpmnNode>()
        val edges = ArrayList<BpmnEdge>()
        val kids = process.childNodes
        for (i in 0 until kids.length) {
            val c = kids.item(i)
            if (c !is Element || c.namespaceURI != BPMN) continue
            if (c.localName == "sequenceFlow") {
                val cond = childNS(c, BPMN, "conditionExpression")?.textContent?.trim()?.ifEmpty { null }
                edges.add(
                    BpmnEdge(
                        id = c.getAttribute("id"),
                        sourceId = c.getAttribute("sourceRef"),
                        targetId = c.getAttribute("targetRef"),
                        name = c.getAttribute("name").ifEmpty { null },
                        condition = cond,
                    ),
                )
            } else {
                val kind = BpmnNodeKind.fromElement(c.localName) ?: continue
                val ext = LinkedHashMap<String, String>()
                childNS(c, BPMN, "extensionElements")?.let { ee ->
                    (childNS(ee, FONEBREW, "meta") ?: childNS(ee, LEGACY_AARSO, "meta"))?.let { meta ->
                        val attrs = meta.attributes
                        for (j in 0 until attrs.length) {
                            val a = attrs.item(j)
                            if (a.nodeName.startsWith("xmlns")) continue
                            ext[a.localName ?: a.nodeName] = a.nodeValue
                        }
                    }
                }
                nodes.add(
                    BpmnNode(
                        id = c.getAttribute("id"),
                        kind = kind,
                        name = c.getAttribute("name"),
                        bounds = boundsById[c.getAttribute("id")] ?: Bounds(0.0, 0.0),
                        ext = ext,
                    ),
                )
            }
        }
        return BpmnGraph(process.getAttribute("id"), process.getAttribute("name"), nodes, edges)
    }

    /** Namespace-aware factory with DTDs, external entities and XInclude off wherever the platform
     *  parser accepts the setting. Each setting is best-effort (Android's parser throws for unknown
     *  features); the textual DOCTYPE refusal in [read] is the guarantee. */
    private fun safeFactory(): DocumentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        fun feature(name: String, on: Boolean) { try { setFeature(name, on) } catch (_: Exception) { } }
        feature("http://apache.org/xml/features/disallow-doctype-decl", true)
        feature("http://xml.org/sax/features/external-general-entities", false)
        feature("http://xml.org/sax/features/external-parameter-entities", false)
        feature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        feature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        try { isXIncludeAware = false } catch (_: Exception) { }
        try { isExpandEntityReferences = false } catch (_: Exception) { }
    }

    private fun childNS(parent: Element, ns: String, local: String): Element? {
        val kids = parent.childNodes
        for (i in 0 until kids.length) {
            val k = kids.item(i)
            if (k is Element && k.namespaceURI == ns && k.localName == local) return k
        }
        return null
    }

    private fun esc(s: String): String = buildString(s.length) {
        for (ch in s) when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            // Attribute-value normalisation turns a literal newline, CR or tab into a space on
            // read, flattening every multi-line prompt. Character references survive it.
            '\n' -> append("&#10;")
            '\r' -> append("&#13;")
            '\t' -> append("&#9;")
            else -> append(ch)
        }
    }
}
