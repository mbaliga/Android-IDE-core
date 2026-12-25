// SPDX-License-Identifier: GPL-3.0-or-later
package androidx.lifecycle.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

class CreationExtras(private val application: Any) { operator fun get(key: String): Any = application }

class InitializerViewModelFactoryBuilder { internal lateinit var make: CreationExtras.() -> ViewModel }

fun InitializerViewModelFactoryBuilder.initializer(make: CreationExtras.() -> ViewModel) { this.make = make }

fun viewModelFactory(build: InitializerViewModelFactoryBuilder.() -> Unit): ViewModelProvider.Factory {
    val made = InitializerViewModelFactoryBuilder().apply(build)
    return object : ViewModelProvider.Factory { override fun make(from: CreationExtras) = made.make(from) }
}
