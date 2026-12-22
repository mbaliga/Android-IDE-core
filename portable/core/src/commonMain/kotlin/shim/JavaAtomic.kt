// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")
@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package java.util.concurrent.atomic


class AtomicInteger(v: Int = 0) {
    private val a = kotlin.concurrent.atomics.AtomicInt(v)
    fun get() = a.load()
    fun set(v: Int) = a.store(v)
    fun incrementAndGet() = a.addAndFetch(1)
    fun getAndIncrement() = a.fetchAndAdd(1)
    fun decrementAndGet() = a.addAndFetch(-1)
    fun addAndGet(d: Int) = a.addAndFetch(d)
    fun getAndAdd(d: Int) = a.fetchAndAdd(d)
    fun compareAndSet(e: Int, n: Int) = a.compareAndSet(e, n)
}
class AtomicLong(v: Long = 0) {
    private val a = kotlin.concurrent.atomics.AtomicLong(v)
    fun get() = a.load()
    fun set(v: Long) = a.store(v)
    fun incrementAndGet() = a.addAndFetch(1L)
    fun getAndIncrement() = a.fetchAndAdd(1L)
    fun addAndGet(d: Long) = a.addAndFetch(d)
    fun getAndAdd(d: Long) = a.fetchAndAdd(d)
    fun compareAndSet(e: Long, n: Long) = a.compareAndSet(e, n)
}
class AtomicBoolean(v: Boolean = false) {
    private val a = kotlin.concurrent.atomics.AtomicBoolean(v)
    fun get() = a.load()
    fun set(v: Boolean) = a.store(v)
    fun compareAndSet(e: Boolean, n: Boolean) = a.compareAndSet(e, n)
    fun getAndSet(n: Boolean) = a.exchange(n)
}
class AtomicReference<T>(v: T) {
    private val a = kotlin.concurrent.atomics.AtomicReference(v)
    fun get(): T = a.load()
    fun set(v: T) = a.store(v)
    fun compareAndSet(e: T, n: T) = a.compareAndSet(e, n)
    fun getAndSet(n: T): T = a.exchange(n)
}
