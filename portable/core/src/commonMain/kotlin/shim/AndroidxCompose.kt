// SPDX-License-Identifier: GPL-3.0-or-later
package androidx.compose.runtime

import kotlin.reflect.KProperty
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Goes up by one each time any [mutableStateOf] value changes; a screen that reads such values watches this. */
object Snapshots { private val n = MutableStateFlow(0L); val changes: StateFlow<Long> = n.asStateFlow(); internal fun changed() = n.update { it + 1 } }

interface State<out T> { val value: T }
interface MutableState<T> : State<T> { override var value: T }

private class Held<T>(v: T) : MutableState<T> { private val f = MutableStateFlow(v); override var value: T get() = f.value; set(x) { if (f.value != x) { f.value = x; Snapshots.changed() } } }

fun <T> mutableStateOf(v: T): MutableState<T> = Held(v)
operator fun <T> State<T>.getValue(t: Any?, p: KProperty<*>): T = value
operator fun <T> MutableState<T>.setValue(t: Any?, p: KProperty<*>, v: T) { value = v }
