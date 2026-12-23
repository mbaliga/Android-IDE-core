// SPDX-License-Identifier: GPL-3.0-or-later
package androidx.lifecycle

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

abstract class ViewModel {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    protected open fun onCleared() {}
    fun close() { scope.cancel(); onCleared() }
}
val ViewModel.viewModelScope: CoroutineScope get() = scope

class ViewModelProvider { fun interface Factory { fun make(app: Any): ViewModel }; object AndroidViewModelFactory { object Key; val APPLICATION_KEY = Key } }
