// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.util

import dev.fonebrew.portable.Host

class Locale(val language: String, val country: String = "", val variant: String = "") {
    fun toLanguageTag(): String = if (language.isEmpty()) "und" else if (country.isEmpty()) language else "$language-$country"
    override fun toString() = if (country.isEmpty()) language else "${language}_$country"
    override fun equals(other: Any?) = other is Locale && other.language == language && other.country == country
    override fun hashCode() = language.hashCode() * 31 + country.hashCode()
    companion object {
        val ROOT = Locale("")
        val ENGLISH = Locale("en")
        val US = Locale("en", "US")
        val UK = Locale("en", "GB")
        val JAPANESE = Locale("ja")
        fun getDefault(): Locale = forLanguageTag(Host.localeTag())
        fun forLanguageTag(tag: String): Locale {
            val p = tag.replace('_', '-').split('-')
            return Locale(p[0].lowercase().takeIf { it != "und" } ?: "", p.drop(1).firstOrNull { it.length == 2 }?.uppercase() ?: "")
        }
    }
}

class UUID(val mostSignificantBits: Long, val leastSignificantBits: Long) {
    override fun toString(): String {
        val h = mostSignificantBits.toULong().toString(16).padStart(16, '0') + leastSignificantBits.toULong().toString(16).padStart(16, '0')
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"
    }
    override fun equals(other: Any?) = other is UUID && other.toString() == toString()
    override fun hashCode() = toString().hashCode()
    companion object {
        fun randomUUID(): UUID = of(Host.random(16), 4)
        fun nameUUIDFromBytes(name: ByteArray): UUID = of(java.security.MessageDigest.getInstance("MD5").digest(name), 3)
        fun fromString(s: String): UUID {
            val p = s.split('-'); require(p.size == 5) { "Invalid UUID string: $s" }
            val h = p[0].padStart(8, '0') + p[1].padStart(4, '0') + p[2].padStart(4, '0') + p[3].padStart(4, '0') + p[4].padStart(12, '0')
            return UUID(h.substring(0, 16).toULong(16).toLong(), h.substring(16).toULong(16).toLong())
        }
        private fun of(b: ByteArray, version: Int): UUID {
            b[6] = ((b[6].toInt() and 0x0f) or (version shl 4)).toByte(); b[8] = ((b[8].toInt() and 0x3f) or 0x80).toByte()
            var m = 0L; var l = 0L
            for (i in 0..7) m = (m shl 8) or (b[i].toLong() and 0xff)
            for (i in 8..15) l = (l shl 8) or (b[i].toLong() and 0xff)
            return UUID(m, l)
        }
    }
}

@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
object Base64 {
    class Encoder(private val b: kotlin.io.encoding.Base64, private val pad: Boolean = true) {
        fun encodeToString(d: ByteArray): String = b.encode(d).let { if (pad) it else it.trimEnd('=') }
        fun encode(d: ByteArray): ByteArray = encodeToString(d).encodeToByteArray()
        fun withoutPadding() = Encoder(b, false)
    }
    class Decoder(private val b: kotlin.io.encoding.Base64, private val lines: Boolean = false) {
        fun decode(s: String): ByteArray {
            val t = if (lines) s.filterNot { it == '\n' || it == '\r' } else s
            return b.withPadding(kotlin.io.encoding.Base64.PaddingOption.PRESENT_OPTIONAL).decode(t)
        }
        fun decode(b: ByteArray): ByteArray = decode(b.decodeToString())
    }
    fun getEncoder() = Encoder(kotlin.io.encoding.Base64.Default)
    fun getDecoder() = Decoder(kotlin.io.encoding.Base64.Default)
    fun getMimeDecoder() = Decoder(kotlin.io.encoding.Base64.Default, true)
    fun getUrlEncoder() = Encoder(kotlin.io.encoding.Base64.UrlSafe)
    fun getUrlDecoder() = Decoder(kotlin.io.encoding.Base64.UrlSafe)
}

/** A binary heap with java.util.PriorityQueue's surface as used here. */
class PriorityQueue<T>(private val order: Comparator<in T>) : AbstractMutableCollection<T>() {
    constructor(capacity: Int, order: Comparator<in T>) : this(order)
    private val a = ArrayList<T>()
    override val size get() = a.size
    override fun add(element: T): Boolean {
        a.add(element); var i = a.size - 1
        while (i > 0) { val p = (i - 1) / 2; if (order.compare(a[i], a[p]) >= 0) break; swap(i, p); i = p }
        return true
    }
    fun offer(e: T) = add(e)
    @Suppress("UNCHECKED_CAST") fun peek(): T = a.firstOrNull() as T
    /** Null when empty, though typed as Java leaves it to the caller to know. */
    @Suppress("UNCHECKED_CAST") fun poll(): T {
        if (a.isEmpty()) return null as T
        val top = a[0]; val last = a.removeAt(a.size - 1)
        if (a.isNotEmpty()) { a[0] = last; sink(0) }
        return top
    }
    fun remove(): T = if (a.isEmpty()) throw NoSuchElementException() else poll()
    override fun clear() = a.clear()
    override fun iterator(): MutableIterator<T> = a.iterator()
    private fun sink(from: Int) {
        var i = from
        while (true) {
            var m = i; val l = 2 * i + 1; val r = l + 1
            if (l < a.size && order.compare(a[l], a[m]) < 0) m = l
            if (r < a.size && order.compare(a[r], a[m]) < 0) m = r
            if (m == i) return
            swap(i, m); i = m
        }
    }
    private fun swap(i: Int, j: Int) { val t = a[i]; a[i] = a[j]; a[j] = t }
}

class Currency private constructor(val currencyCode: String, val defaultFractionDigits: Int) {
    /** The sign people in [l]'s country use: a dollar is "$" at home and "US$" elsewhere. */
    fun getSymbol(l: Locale): String = when (currencyCode) {
        "USD" -> if (l.country in setOf("US", "", "IN", "PK", "BR", "MX", "ES", "DE", "FR", "IT", "JP", "GB") || l.country.isEmpty()) "$" else "US$"
        "EUR" -> "€"; "GBP" -> "£"; "INR" -> "₹"; "JPY" -> if (l.language == "ja") "￥" else "¥"; "CNY" -> if (l.language == "zh") "¥" else "CN¥"; "KRW" -> "₩"; "VND" -> "₫"; "ILS" -> "₪"; "PHP" -> "₱"; "NGN" -> "₦"; "UAH" -> "₴"; "TRY" -> "₺"; "BRL" -> "R$"
        "CAD" -> if (l.country == "CA") "$" else "CA$"; "AUD" -> if (l.country == "AU") "$" else "A$"; "MXN" -> if (l.country == "MX") "$" else "MX$"; "NZD" -> if (l.country == "NZ") "$" else "NZ$"; "HKD" -> "HK$"; "TWD" -> "NT$"
        else -> currencyCode
    }
    companion object {
        private val none = setOf("BIF", "CLP", "DJF", "GNF", "ISK", "JPY", "KMF", "KRW", "PYG", "RWF", "UGX", "UYI", "VND", "VUV", "XAF", "XOF", "XPF")
        private val three = setOf("BHD", "IQD", "JOD", "KWD", "LYD", "OMR", "TND")
        private val two = ("AED AFN ALL AMD ANG AOA ARS AUD AWG AZN BAM BBD BDT BGN BMD BND BOB BRL BSD BTN BWP BYN BZD CAD CDF CHF CNY COP CRC CUP CVE CZK DKK DOP DZD EGP ERN ETB EUR FJD FKP " +
            "GBP GEL GHS GIP GMD GTQ GYD HKD HNL HTG HUF IDR ILS INR IRR JMD KES KGS KHR KPW KYD KZT LAK LBP LKR LRD LSL MAD MDL MGA MKD MMK MNT MOP MRU MUR MVR MWK MXN MYR MZN NAD NGN NIO NOK NPR NZD PAB PEN PGK PHP " +
            "PKR PLN QAR RON RSD RUB SAR SBD SCR SDG SEK SGD SHP SLE SOS SRD SSP STN SVC SYP SZL THB TJS TMT TOP TRY TTD TWD TZS UAH USD UYU UZS VED VES WST XCD YER ZAR ZMW ZWG").split(' ').toSet()
        fun getInstance(code: String): Currency = Currency(code, when (code) {
            in two -> 2; in none -> 0; in three -> 3; else -> throw IllegalArgumentException("Unknown currency $code")
        })
    }
}

/** Kept as a sorted list: adding in order costs nothing, and lookups are a binary search. */
class TreeMap<K, V>(private val order: Comparator<in K>? = null) : AbstractMutableMap<K, V>() {
    constructor(from: Map<out K, V>) : this() { putAll(from) }
    private inner class E(override val key: K, override var value: V) : MutableMap.MutableEntry<K, V> {
        override fun setValue(newValue: V): V { val o = value; value = newValue; return o }
        override fun equals(other: Any?) = other is Map.Entry<*, *> && other.key == key && other.value == value
        override fun hashCode() = key.hashCode() xor value.hashCode()
        override fun toString() = "$key=$value"
    }
    private val l = ArrayList<E>()
    @Suppress("UNCHECKED_CAST") private fun cmp(a: K, b: K): Int = order?.compare(a, b) ?: (a as Comparable<K>).compareTo(b)
    private fun find(k: K): Int {
        if (l.isNotEmpty() && cmp(l.last().key, k) < 0) return -(l.size + 1)
        var lo = 0; var hi = l.size - 1
        while (lo <= hi) { val m = (lo + hi) ushr 1; val c = cmp(l[m].key, k); if (c < 0) lo = m + 1 else if (c > 0) hi = m - 1 else return m }
        return -(lo + 1)
    }
    override val size get() = l.size
    override fun put(key: K, value: V): V? { val i = find(key); if (i >= 0) return l[i].setValue(value); l.add(-i - 1, E(key, value)); return null }
    override fun get(key: K): V? = find(key).let { if (it >= 0) l[it].value else null }
    override fun containsKey(key: K) = find(key) >= 0
    override fun remove(key: K): V? = find(key).let { if (it >= 0) l.removeAt(it).value else null }
    override fun clear() = l.clear()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> = object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
        override val size get() = l.size
        override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = throw UnsupportedOperationException()
        @Suppress("UNCHECKED_CAST") override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> = l.iterator() as MutableIterator<MutableMap.MutableEntry<K, V>>
    }
    private fun at(i: Int) = l.getOrNull(i)
    private fun from(k: K, inclusive: Boolean) = find(k).let { if (it >= 0) (if (inclusive) it else it + 1) else -it - 1 }
    fun firstKey(): K = l.first().key
    fun lastKey(): K = l.last().key
    fun firstEntry(): Map.Entry<K, V>? = at(0)
    fun lastEntry(): Map.Entry<K, V>? = at(l.size - 1)
    fun floorKey(k: K): K? = at(from(k, false) - 1)?.key
    fun floorEntry(k: K): Map.Entry<K, V>? = at(from(k, false) - 1)
    fun lowerEntry(k: K): Map.Entry<K, V>? = at(from(k, true) - 1)
    fun lowerKey(k: K): K? = at(from(k, true) - 1)?.key
    fun ceilingEntry(k: K): Map.Entry<K, V>? = at(from(k, true))
    fun ceilingKey(k: K): K? = at(from(k, true))?.key
    fun higherEntry(k: K): Map.Entry<K, V>? = at(from(k, false))
    fun higherKey(k: K): K? = at(from(k, false))?.key
    fun tailMap(k: K, inclusive: Boolean = true): Map<K, V> = LinkedHashMap<K, V>().also { m -> for (i in from(k, inclusive) until l.size) m[l[i].key] = l[i].value }
    fun headMap(k: K, inclusive: Boolean = false): Map<K, V> = LinkedHashMap<K, V>().also { m -> for (i in 0 until from(k, !inclusive)) m[l[i].key] = l[i].value }
}
class TreeSet<T>(order: Comparator<in T>? = null) : AbstractMutableSet<T>() {
    constructor(from: Collection<T>) : this() { addAll(from) }
    private val m = TreeMap<T, Boolean>(order)
    override val size get() = m.size
    override fun add(element: T) = m.put(element, true) == null
    override fun remove(element: T) = m.remove(element) != null
    override fun contains(element: T) = m.containsKey(element)
    override fun iterator(): MutableIterator<T> { val it = m.entries.iterator(); return object : MutableIterator<T> { override fun hasNext() = it.hasNext(); override fun next() = it.next().key; override fun remove() = it.remove() } }
    fun first(): T = m.firstKey()
    fun last(): T = m.lastKey()
    fun floor(k: T): T? = m.floorKey(k)
    fun ceiling(k: T): T? = m.ceilingKey(k)
    fun higher(k: T): T? = m.higherKey(k)
    fun lower(k: T): T? = m.lowerKey(k)
}

class TimeZone private constructor(private val z: String) {
    fun getOffset(ms: Long): Int = (Host.zoneOffset(z, ms.floorDiv(1000L)) ?: 0) * 1000
    fun getID() = z
    companion object { fun getDefault() = TimeZone(Host.zoneId()) }
}

object Collections {
    fun <K, V> synchronizedMap(m: MutableMap<K, V>): MutableMap<K, V> = m
    fun <T> synchronizedList(m: MutableList<T>): MutableList<T> = m
    fun <T> unmodifiableList(m: List<T>): List<T> = m
    fun <K, V> unmodifiableMap(m: Map<K, V>): Map<K, V> = m
}

object Arrays {
    fun equals(a: ByteArray, b: ByteArray) = a.contentEquals(b)
    fun hashCode(a: ByteArray) = a.contentHashCode()
    fun fill(a: ByteArray, v: Byte) = a.fill(v)
}
