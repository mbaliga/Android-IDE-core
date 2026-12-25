// SPDX-License-Identifier: GPL-3.0-or-later
// The few names of androidx.lifecycle that the shared view models are written against.
package androidx.lifecycle

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

abstract class ViewModel {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    protected open fun onCleared() {}
    fun clear() { scope.cancel(); onCleared() }
}

val ViewModel.viewModelScope: CoroutineScope get() = scope

class ViewModelProvider {
    interface Factory { fun make(from: androidx.lifecycle.viewmodel.CreationExtras): ViewModel }
    class AndroidViewModelFactory { companion object { val APPLICATION_KEY = "application" } }
}
