// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What a screen shows, now and each time it changes. SwiftUI holds one per room; [watch] always answers on the main thread. */
class Feed<S : Any> internal constructor(private val scope: CoroutineScope, private val source: StateFlow<S>) {
    val now: S get() = source.value
    fun watch(each: (S) -> Unit): Watch = Watch(scope.launch { source.collect { each(it) } })
}

class Watch internal constructor(private val job: Job) { fun stop() = job.cancel() }

/** A line with something to tap, as most lists in the app are made of. */
class UiRow(val id: String, val title: String, val detail: String?, val mark: String = "", val on: Boolean = false, val enabled: Boolean = true)

/** The two places a model can be. Screens show both as a shape and a word, never as a colour alone. */
class UiModel(val id: String, val name: String, val cloud: Boolean, val chosen: Boolean, val runnable: Boolean, val detail: String?)

internal fun <S : Any> kotlinx.coroutines.flow.Flow<S>.feed(scope: CoroutineScope, first: S): Feed<S> = Feed(scope, stateIn(scope, SharingStarted.Eagerly, first))
