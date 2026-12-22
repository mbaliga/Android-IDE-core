// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "EXTENSION_SHADOWED_BY_MEMBER")

package kotlin.collections

fun <K : Comparable<K>, V> Map<out K, V>.toSortedMap(): java.util.TreeMap<K, V> = java.util.TreeMap<K, V>().also { it.putAll(this) }
fun <K, V> Map<out K, V>.toSortedMap(c: Comparator<in K>): java.util.TreeMap<K, V> = java.util.TreeMap<K, V>(c).also { it.putAll(this) }
fun <T : Comparable<T>> Iterable<T>.toSortedSet(): java.util.TreeSet<T> = java.util.TreeSet<T>().also { it.addAll(this) }
fun <T> Iterable<T>.toSortedSet(c: Comparator<in T>): java.util.TreeSet<T> = java.util.TreeSet(c).also { it.addAll(this) }
fun <T : Comparable<T>> sortedSetOf(vararg e: T): java.util.TreeSet<T> = e.toList().toSortedSet()
fun <K : Comparable<K>, V> sortedMapOf(vararg e: Pair<K, V>): java.util.TreeMap<K, V> = e.toMap().toSortedMap()

fun <K, V> Map<out K, V>.getOrDefault(key: K, default: V): V = @Suppress("UNCHECKED_CAST") if ((this as Map<K, V>).containsKey(key)) this[key] as V else default
fun <K, V> MutableMap<K, V>.putIfAbsent(key: K, value: V): V? { val old = this[key]; if (old == null) this[key] = value; return old }
fun <K, V> MutableMap<K, V>.computeIfAbsent(key: K, f: (K) -> V): V = this[key] ?: f(key).also { this[key] = it }
fun <K, V> MutableMap<K, V>.compute(key: K, f: (K, V?) -> V?): V? { val v = f(key, this[key]); if (v == null) remove(key) else this[key] = v; return v }
fun <K, V> MutableMap<K, V>.computeIfPresent(key: K, f: (K, V) -> V?): V? { val old = this[key] ?: return null; val v = f(key, old); if (v == null) remove(key) else this[key] = v; return v }
fun <K, V : Any> MutableMap<K, V>.merge(key: K, value: V, f: (V, V) -> V?): V? { val old = this[key]; val v = if (old == null) value else f(old, value); if (v == null) remove(key) else this[key] = v; return v }
fun <K, V> MutableMap<K, V>.remove(key: K, value: V): Boolean = if (containsKey(key) && this[key] == value) { remove(key); true } else false
fun <T> MutableCollection<T>.removeIf(f: (T) -> Boolean): Boolean { val it = iterator(); var any = false; while (it.hasNext()) if (f(it.next())) { it.remove(); any = true }; return any }
