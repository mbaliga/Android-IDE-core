// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.util.stream

class IntStream(private val v: IntArray) {
    fun toArray(): IntArray = v
    fun forEach(f: (Int) -> Unit) = v.forEach(f)
    fun count(): Long = v.size.toLong()
    fun anyMatch(f: (Int) -> Boolean) = v.any(f)
    fun allMatch(f: (Int) -> Boolean) = v.all(f)
    fun noneMatch(f: (Int) -> Boolean) = v.none(f)
    fun filter(f: (Int) -> Boolean) = IntStream(v.filter(f).toIntArray())
    fun iterator(): Iterator<Int> = v.iterator()
}
