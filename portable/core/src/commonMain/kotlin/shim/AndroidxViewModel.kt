// SPDX-License-Identifier: GPL-3.0-or-later
package androidx.lifecycle.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

class Making(private val app: Any) { operator fun get(k: ViewModelProvider.AndroidViewModelFactory.Key): Any = app }
class Makers { internal var make: (Making.() -> ViewModel)? = null; fun initializer(f: Making.() -> ViewModel) { make = f } }
fun viewModelFactory(f: Makers.() -> Unit): ViewModelProvider.Factory { val m = Makers().apply(f); return ViewModelProvider.Factory { app -> m.make!!(Making(app)) } }
/** Here only so that the import resolves; inside [viewModelFactory] the one on [Makers] is meant. */
fun initializer() {}
