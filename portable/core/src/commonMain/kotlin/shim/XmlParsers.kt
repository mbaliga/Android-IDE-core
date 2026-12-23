// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")
package javax.xml.parsers
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.XmlScan
class SAXParserFactory { var isNamespaceAware = false; fun setFeature(n: String, v: Boolean) {}; fun newSAXParser() = SAXParser(); companion object { fun newInstance() = SAXParserFactory() } }
class SAXParser { val xmlReader = org.xml.sax.XMLReader(); fun parse(i: java.io.InputStream, h: org.xml.sax.helpers.DefaultHandler) { xmlReader.contentHandler = h; xmlReader.parse(org.xml.sax.InputSource(i)) } }
class DocumentBuilderFactory { var isNamespaceAware = false; fun setFeature(n: String, v: Boolean) {}; fun newDocumentBuilder() = DocumentBuilder(); companion object { fun newInstance() = DocumentBuilderFactory() } }
class DocumentBuilder { fun parse(i: java.io.InputStream): Document = Document().also { d -> XmlScan.run(XmlScan.decode(i.readAllBytes()), d.sink) } }
