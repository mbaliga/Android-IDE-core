// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")
package kotlin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO as RealIO
actual typealias Volatile = kotlin.concurrent.Volatile
actual val Dispatchers.IO: CoroutineDispatcher get() = Dispatchers.RealIO
