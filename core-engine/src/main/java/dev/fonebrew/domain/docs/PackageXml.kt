package dev.fonebrew.domain.docs

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.File
import java.io.StringReader
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

/**
 * The zip-and-XML packaging that Word, PowerPoint, Excel, OpenDocument and EPUB files share.
 * Files arrive from anywhere, so every part is size-capped as it is unpacked (a small zip can hold
 * a very large file) and the XML parser is never allowed to fetch or expand an outside entity.
 */
internal class DocPackage(file: File) : java.io.Closeable {
    private val zip = ZipFile(file)
    private var unpacked = 0L

    val names: List<String> = zip.entries().asSequence().map { it.name }.toList()

    fun has(name: String): Boolean = zip.getEntry(name) != null

    fun bytes(name: String): ByteArray? {
        val entry = zip.getEntry(name) ?: return null
        val out = java.io.ByteArrayOutputStream()
        zip.getInputStream(entry).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                unpacked += n
                if (out.size() + n > MAX_PART || unpacked > MAX_TOTAL) {
                    throw UnreadableDocument("That file unpacks to more text than this phone can hold.")
                }
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    fun parse(name: String, handler: DefaultHandler): Boolean {
        val bytes = bytes(name) ?: return false
        parseXml(bytes, handler)
        return true
    }

    /** Relationship id to target path, resolved against the part that owns the relationships. */
    fun relationships(part: String): Map<String, String> {
        val dir = part.substringBeforeLast('/', "")
        val rels = (if (dir.isEmpty()) "" else "$dir/") + "_rels/" + part.substringAfterLast('/') + ".rels"
        val out = LinkedHashMap<String, String>()
        parse(rels, object : DefaultHandler() {
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                if (tag(q) != "Relationship" || a.getValue("TargetMode") == "External") return
                out[a.getValue("Id") ?: return] = resolve(dir, a.getValue("Target") ?: return)
            }
        })
        return out
    }

    override fun close() = zip.close()

    companion object {
        const val MAX_PART = 48 * 1024 * 1024
        const val MAX_TOTAL = 160L * 1024 * 1024

        /** `w:p` to `p`: these formats are told apart by element name, not by prefix. */
        fun tag(qName: String): String = qName.substringAfterLast(':')

        fun attr(a: Attributes, name: String): String? {
            for (i in 0 until a.length) if (tag(a.getQName(i)) == name) return a.getValue(i)
            return null
        }

        fun resolve(dir: String, target: String): String {
            if (target.startsWith("/")) return target.removePrefix("/")
            val parts = ArrayDeque(dir.split('/').filter { it.isNotEmpty() })
            for (p in target.split('/')) when (p) {
                "", "." -> Unit
                ".." -> parts.removeLastOrNull()
                else -> parts.addLast(p)
            }
            return parts.joinToString("/")
        }

        fun parseXml(bytes: ByteArray, handler: DefaultHandler) {
            // None of these formats needs an entity declaration, and a hostile file does.
            val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
            if (head.contains("<!ENTITY", ignoreCase = true)) {
                throw UnreadableDocument("That file is not put together the way it should be, so it was not opened.")
            }
            val factory = SAXParserFactory.newInstance()
            for ((feature, on) in listOf(
                "http://xml.org/sax/features/external-general-entities" to false,
                "http://xml.org/sax/features/external-parameter-entities" to false,
                "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
            )) runCatching { factory.setFeature(feature, on) }
            val reader = factory.newSAXParser().xmlReader
            reader.setEntityResolver { _, _ -> InputSource(StringReader("")) }
            reader.contentHandler = handler
            reader.errorHandler = handler
            reader.parse(InputSource(ByteArrayInputStream(bytes)))
        }
    }
}
