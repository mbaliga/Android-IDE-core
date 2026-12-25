// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import kotlinx.coroutines.Delay
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.internal.MainDispatcherFactory
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

/**
 * The one thread the shared view models call Main. On Android it is the screen's; here the screen is
 * another program, so it is a plain thread that takes one thing at a time.
 */
@OptIn(InternalCoroutinesApi::class)
class MainThread private constructor(private val now: Boolean, private val on: ScheduledThreadPoolExecutor) : MainCoroutineDispatcher(), Delay {
    override val immediate: MainCoroutineDispatcher by lazy { if (now) this else MainThread(true, on) }
    override fun isDispatchNeeded(context: CoroutineContext) = !now || Thread.currentThread() !== thread
    override fun dispatch(context: CoroutineContext, block: Runnable) = on.execute(block)

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val f = on.schedule({ with(continuation) { resumeUndispatched(Unit) } }, timeMillis, TimeUnit.MILLISECONDS)
        continuation.invokeOnCancellation { f.cancel(false) }
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
        val f = on.schedule(block, timeMillis, TimeUnit.MILLISECONDS)
        return DisposableHandle { f.cancel(false) }
    }

    override fun toString() = "Main"

    companion object {
        @Volatile private var thread: Thread? = null
        val dispatcher: MainCoroutineDispatcher = MainThread(
            false,
            ScheduledThreadPoolExecutor(1) { r -> Thread(r, "main-loop").apply { isDaemon = true; thread = this } }.apply { removeOnCancelPolicy = true },
        )
    }
}

/** How kotlinx.coroutines finds it: named in META-INF/services. */
@InternalCoroutinesApi
class MainThreadFactory : MainDispatcherFactory {
    override val loadPriority get() = 1
    override fun createDispatcher(allFactories: List<MainDispatcherFactory>): MainCoroutineDispatcher = MainThread.dispatcher
}
