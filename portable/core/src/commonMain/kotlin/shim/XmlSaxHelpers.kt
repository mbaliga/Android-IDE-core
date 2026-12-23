// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")
package org.xml.sax.helpers
import org.xml.sax.Attributes
open class DefaultHandler {
    open fun startDocument() {}
    open fun endDocument() {}
    open fun startElement(uri: String?, local: String?, q: String, a: Attributes) {}
    open fun endElement(uri: String?, local: String?, q: String) {}
    open fun characters(ch: CharArray, start: Int, length: Int) {}
}
