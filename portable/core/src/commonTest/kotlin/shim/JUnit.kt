// SPDX-License-Identifier: GPL-3.0-or-later
// Enough of JUnit 4 for the app's own domain tests to run on the iPhone's compiler as they are.
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package org.junit

typealias Test = kotlin.test.Test
typealias Before = kotlin.test.BeforeTest
typealias After = kotlin.test.AfterTest
typealias Ignore = kotlin.test.Ignore
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY_GETTER) annotation class Rule

object Assert {
    private fun f(m: String?, d: String): Nothing = throw AssertionError(if (m == null) d else "$m $d")
    private fun same(a: Any?, b: Any?): Boolean = if (a is Number && b is Number && a::class == b::class) a == b else a == b
    fun assertEquals(e: Any?, a: Any?) = assertEquals(null, e, a)
    fun assertEquals(m: String?, e: Any?, a: Any?) { if (!same(e, a)) f(m, "expected:<$e> but was:<$a>") }
    fun assertEquals(e: Long, a: Long) = assertEquals(null, e, a)
    fun assertEquals(m: String?, e: Long, a: Long) { if (e != a) f(m, "expected:<$e> but was:<$a>") }
    fun assertEquals(e: Double, a: Double, d: Double) = assertEquals(null, e, a, d)
    fun assertEquals(m: String?, e: Double, a: Double, d: Double) { if (e != a && !(kotlin.math.abs(e - a) <= d) && !(e.isNaN() && a.isNaN())) f(m, "expected:<$e> but was:<$a>") }
    fun assertEquals(e: Float, a: Float, d: Float) = assertEquals(null, e.toDouble(), a.toDouble(), d.toDouble())
    fun assertEquals(m: String?, e: Float, a: Float, d: Float) = assertEquals(m, e.toDouble(), a.toDouble(), d.toDouble())
    fun assertNotEquals(e: Any?, a: Any?) { if (same(e, a)) f(null, "Values should be different. Actual: $a") }
    fun assertNotEquals(m: String?, e: Any?, a: Any?) { if (same(e, a)) f(m, "Values should be different. Actual: $a") }
    fun assertTrue(c: Boolean) { if (!c) f(null, "expected true") }
    fun assertTrue(m: String?, c: Boolean) { if (!c) f(m, "") }
    fun assertFalse(c: Boolean) { if (c) f(null, "expected false") }
    fun assertFalse(m: String?, c: Boolean) { if (c) f(m, "") }
    fun assertNull(a: Any?) { if (a != null) f(null, "expected null, but was:<$a>") }
    fun assertNull(m: String?, a: Any?) { if (a != null) f(m, "expected null, but was:<$a>") }
    fun assertNotNull(a: Any?) { if (a == null) f(null, "expected not null") }
    fun assertNotNull(m: String?, a: Any?) { if (a == null) f(m, "expected not null") }
    fun assertSame(e: Any?, a: Any?) { if (e !== a) f(null, "expected same:<$e> was not:<$a>") }
    fun assertSame(m: String?, e: Any?, a: Any?) { if (e !== a) f(m, "expected same:<$e> was not:<$a>") }
    fun assertNotSame(e: Any?, a: Any?) { if (e === a) f(null, "expected not same") }
    fun assertNotSame(m: String?, e: Any?, a: Any?) { if (e === a) f(m, "expected not same") }
    fun assertArrayEquals(e: ByteArray?, a: ByteArray?) { if (!(e contentEquals a)) f(null, "arrays differ") }
    fun assertArrayEquals(m: String?, e: ByteArray?, a: ByteArray?) { if (!(e contentEquals a)) f(m, "arrays differ") }
    fun assertArrayEquals(e: IntArray?, a: IntArray?) { if (!(e contentEquals a)) f(null, "arrays differ") }
    fun assertArrayEquals(e: LongArray?, a: LongArray?) { if (!(e contentEquals a)) f(null, "arrays differ") }
    fun assertArrayEquals(e: BooleanArray?, a: BooleanArray?) { if (!(e contentEquals a)) f(null, "arrays differ") }
    fun assertArrayEquals(e: Array<*>?, a: Array<*>?) { if (!(e contentDeepEquals a)) f(null, "arrays differ") }
    fun assertArrayEquals(m: String?, e: Array<*>?, a: Array<*>?) { if (!(e contentDeepEquals a)) f(m, "arrays differ") }
    fun assertArrayEquals(e: FloatArray, a: FloatArray, d: Float) { if (e.size != a.size) f(null, "array lengths differ"); e.indices.forEach { assertEquals("at $it", e[it], a[it], d) } }
    fun fail(): Nothing = f(null, "failed")
    fun fail(m: String?): Nothing = f(m, "")
    inline fun <reified T : Throwable> assertThrows(type: JavaType<T>, block: () -> Unit): T {
        try { block() } catch (e: Throwable) { if (e is T) return e; throw AssertionError("expected ${type.simpleName} but got $e") }
        throw AssertionError("expected ${type.simpleName} to be thrown")
    }
    inline fun <reified T : Throwable> assertThrows(m: String?, type: JavaType<T>, block: () -> Unit): T = assertThrows(type, block)
}
object Assume {
    /** A test that can't run here ends early instead of failing. */
    class Skipped(m: String?) : Throwable(m)
    fun assumeTrue(c: Boolean) { if (!c) throw Skipped(null) }
    fun assumeTrue(m: String?, c: Boolean) { if (!c) throw Skipped(m) }
}
