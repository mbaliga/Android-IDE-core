// SPDX-License-Identifier: GPL-3.0-or-later
package java.util.concurrent.locks

import dev.fonebrew.portable.HostLock

class ReentrantLock { private val l = HostLock(); fun lock() = l.lock(); fun unlock() = l.unlock() }
/** Readers take turns here too: what it guards is short. */
class ReentrantReadWriteLock { private val l = HostLock(); fun lock() = l.lock(); fun unlock() = l.unlock() }
