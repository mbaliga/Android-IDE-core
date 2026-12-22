// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package kotlinx.coroutines.channels

/** The buffer is unlimited wherever the shared code uses this, so it never has to wait. */
fun <E> SendChannel<E>.trySendBlocking(element: E): ChannelResult<Unit> = trySend(element)
