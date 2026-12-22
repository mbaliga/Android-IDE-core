// SPDX-License-Identifier: GPL-3.0-or-later
// What Kotlin for iPhone brings itself, under the same names, and Kotlin for Node does not.
@file:Suppress("unused", "PackageDirectoryMismatch", "EXTENSION_SHADOWED_BY_MEMBER")

package kotlinx.coroutines.channels

/** The buffer is unlimited wherever the shared code uses this, so it never has to wait. */
fun <E> SendChannel<E>.trySendBlocking(element: E): ChannelResult<Unit> = trySend(element)
