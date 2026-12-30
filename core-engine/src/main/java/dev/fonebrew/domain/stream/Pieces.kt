// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.stream

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow

/**
 * An answer that arrives in pieces from a thread of its own, read by a screen that may be slower. Every
 * piece waits its turn: a plain [callbackFlow] holds 64 and throws away what comes after, so an answer
 * would have holes in it that nobody is told about. An answer is text and has an end, so what waits stays
 * small, and the side that writes is never held up, which also means that stopping can't get stuck on it.
 */
fun <T> pieces(from: suspend ProducerScope<T>.() -> Unit): Flow<T> = callbackFlow(from).buffer(Channel.UNLIMITED)
