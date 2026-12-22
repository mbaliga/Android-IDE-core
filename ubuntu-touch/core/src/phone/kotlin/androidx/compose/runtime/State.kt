// SPDX-License-Identifier: GPL-3.0-or-later
// LoopRunState keeps its state in Compose's holders so a Compose screen can read them. Here they are plain
// fields that say when they change.
package androidx.compose.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.reflect.KProperty

class MutableState<T>(@Volatile private var held: T) {
    var value: T
        get() = held
        set(v) { if (held != v) { held = v; Changes.count.update { it + 1 } } }
}

object Changes {
    internal val count = MutableStateFlow(0L)
    /** Goes up whenever any holder changes. */
    val seen: StateFlow<Long> = count.asStateFlow()
}

fun <T> mutableStateOf(value: T) = MutableState(value)
operator fun <T> MutableState<T>.getValue(owner: Any?, property: KProperty<*>): T = value
operator fun <T> MutableState<T>.setValue(owner: Any?, property: KProperty<*>, v: T) { value = v }
