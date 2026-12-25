// SPDX-License-Identifier: GPL-3.0-or-later
package android.net

import java.io.File

class Uri private constructor(val path: String) {
    val lastPathSegment: String? get() = File(path).name
    override fun toString() = "file://$path"
    override fun equals(other: Any?) = other is Uri && other.path == path
    override fun hashCode() = path.hashCode()

    companion object {
        fun fromFile(file: File) = Uri(file.absolutePath)
        fun parse(s: String) = Uri(s.removePrefix("file://"))
    }
}
