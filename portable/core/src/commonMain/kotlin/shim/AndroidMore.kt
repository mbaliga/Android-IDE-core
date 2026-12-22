// SPDX-License-Identifier: GPL-3.0-or-later
package android.net

import java.net.URLDecoder

class Uri private constructor(private val s: String) {
    val scheme: String? get() = s.substringBefore(':', "").ifEmpty { null }
    val host: String? get() = if ("://" in s) s.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@').substringBefore(':').ifEmpty { null } else null
    val path: String? get() = (if ("://" in s) "/" + s.substringAfter("://").substringAfter('/', "") else s.substringAfter(':')).substringBefore('?').substringBefore('#').let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
    val lastPathSegment: String? get() = path?.trimEnd('/')?.substringAfterLast('/')
    override fun toString() = s
    override fun equals(other: Any?) = other is Uri && other.s == s
    override fun hashCode() = s.hashCode()
    companion object {
        fun parse(s: String) = Uri(s)
        fun fromFile(f: java.io.File) = Uri("file://" + f.path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") })
    }
}
