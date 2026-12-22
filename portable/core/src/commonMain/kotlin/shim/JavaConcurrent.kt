// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")
@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package java.util.concurrent

/**
 * A map whose writes replace the whole table, so a reader on another thread never sees one half done.
 * Fine for the small registries it holds here.
 */
class ConcurrentHashMap<K, V>() : AbstractMutableMap<K, V>() {
    constructor(capacity: Int) : this()
    constructor(from: Map<out K, V>) : this() { putAll(from) }
    @kotlin.concurrent.Volatile private var m: Map<K, V> = emptyMap()
    override fun put(key: K, value: V): V? = synchronized(this) { val old = m[key]; m = LinkedHashMap(m).also { it[key] = value }; old }
    override fun remove(key: K): V? = synchronized(this) { val old = m[key]; if (m.containsKey(key)) m = LinkedHashMap(m).also { it.remove(key) }; old }
    override fun clear() { m = emptyMap() }
    override fun get(key: K): V? = m[key]
    override fun containsKey(key: K) = m.containsKey(key)
    override val size: Int get() = m.size
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() {
        val snap = m
        return object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
            override val size get() = snap.size
            override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = throw UnsupportedOperationException()
            override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> {
                val it = LinkedHashMap(snap).entries.iterator()
                return object : MutableIterator<MutableMap.MutableEntry<K, V>> {
                    private var last: K? = null
                    override fun hasNext() = it.hasNext()
                    override fun next(): MutableMap.MutableEntry<K, V> = it.next().also { e -> last = e.key }
                    @Suppress("UNCHECKED_CAST") override fun remove() { this@ConcurrentHashMap.remove(last as K) }
                }
            }
        }
    }
    companion object { fun <T> newKeySet(): MutableSet<T> = KeySet() }
    private class KeySet<T>(private val of: ConcurrentHashMap<T, Boolean> = ConcurrentHashMap()) : AbstractMutableSet<T>() {
        override val size get() = of.size
        override fun add(element: T) = of.put(element, true) == null
        override fun remove(element: T) = of.remove(element) != null
        override fun contains(element: T) = of.containsKey(element)
        override fun iterator(): MutableIterator<T> = of.keys.iterator()
    }
}

class CopyOnWriteArrayList<T> : AbstractMutableList<T>() {
    @kotlin.concurrent.Volatile private var l: List<T> = emptyList()
    override val size get() = l.size
    override fun get(index: Int) = l[index]
    override fun add(index: Int, element: T) = synchronized(this) { l = ArrayList(l).also { it.add(index, element) } }
    override fun removeAt(index: Int): T = synchronized(this) { val n = ArrayList(l); val t = n.removeAt(index); l = n; t }
    override fun set(index: Int, element: T): T = synchronized(this) { val n = ArrayList(l); val t = n.set(index, element); l = n; t }
    override fun iterator(): MutableIterator<T> = ArrayList(l).iterator()
}

class ThreadLocalRandom private constructor() {
    fun nextInt(bound: Int): Int = kotlin.random.Random.nextInt(bound)
    companion object { private val one = ThreadLocalRandom(); fun current() = one }
}

enum class TimeUnit(private val ns: Long) {
    NANOSECONDS(1), MICROSECONDS(1_000), MILLISECONDS(1_000_000), SECONDS(1_000_000_000), MINUTES(60_000_000_000), HOURS(3_600_000_000_000), DAYS(86_400_000_000_000);
    fun toNanos(n: Long) = n * ns
    fun toMillis(n: Long) = if (ns >= 1_000_000) n * (ns / 1_000_000) else n * ns / 1_000_000
    fun toSeconds(n: Long) = if (ns >= 1_000_000_000) n * (ns / 1_000_000_000) else toNanos(n) / 1_000_000_000
}
