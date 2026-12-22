// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")
package kotlin.concurrent

import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.locks.ReentrantReadWriteLock

inline fun <T> ReentrantLock.withLock(f: () -> T): T { lock(); try { return f() } finally { unlock() } }
inline fun <T> ReentrantReadWriteLock.read(f: () -> T): T { lock(); try { return f() } finally { unlock() } }
inline fun <T> ReentrantReadWriteLock.write(f: () -> T): T { lock(); try { return f() } finally { unlock() } }
