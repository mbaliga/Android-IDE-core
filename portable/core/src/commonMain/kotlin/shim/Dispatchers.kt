// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package kotlin

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** Visible without an import, as it is on the JVM. */
expect val Dispatchers.IO: CoroutineDispatcher

/** A map that moves an entry to the end each time it is read, so the first one is the least used. */
class AccessOrderMap<K, V> : AbstractMutableMap<K, V>() {
    private val m = LinkedHashMap<K, V>()
    override val size get() = m.size
    override val entries get() = m.entries
    override fun containsKey(key: K) = m.containsKey(key)
    override fun get(key: K): V? { if (!m.containsKey(key)) return null; val v = m.remove(key); @Suppress("UNCHECKED_CAST") m.put(key, v as V); return v }
    override fun put(key: K, value: V): V? { val o = m.remove(key); m[key] = value; return o }
    override fun remove(key: K): V? = m.remove(key)
    override fun clear() = m.clear()
}
