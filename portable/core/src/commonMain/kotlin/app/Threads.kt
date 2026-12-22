// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.portable

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** One thing after another, off the thread that draws. */
@OptIn(ExperimentalCoroutinesApi::class)
class OneAtATime {
    private val line = Dispatchers.IO.limitedParallelism(1); private val scope = CoroutineScope(SupervisorJob() + line)
    fun execute(f: () -> Unit) { scope.launch { f() } }
    fun asCoroutineDispatcher(): CoroutineDispatcher = line
}

/** Keeps the last [most] things that were asked for. */
open class Recent<K, V>(private val most: Int) : AbstractMutableMap<K, V>() {
    private val m = AccessOrderMap<K, V>()
    override val size get() = m.size
    override val entries get() = m.entries
    override fun containsKey(key: K) = m.containsKey(key)
    override fun get(key: K): V? = m[key]
    override fun put(key: K, value: V): V? { val o = m.put(key, value); while (m.size > most) m.remove(m.keys.first()); return o }
    override fun remove(key: K): V? = m.remove(key)
}
