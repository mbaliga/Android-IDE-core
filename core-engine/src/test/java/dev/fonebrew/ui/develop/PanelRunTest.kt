// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop

import dev.fonebrew.contracts.execution.CancellationMode
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionHandle
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.Heartbeat
import dev.fonebrew.domain.execution.Launch
import dev.fonebrew.domain.execution.RunTarget
import dev.fonebrew.domain.execution.WriteBackState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class PanelRunTest {
    private val at = Instant.EPOCH
    private val handle = ExecutionHandle("h", "r", "termux", ExecutionState.RUNNING, at, Heartbeat(null), CancellationMode.COOPERATIVE)
    private fun says(vararg events: ExecutionEvent) = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ExecutionProvider::class.java)) { _, m, _ ->
        if (m.name == "observe") flowOf(*events) else error(m.name)
    } as ExecutionProvider

    @Test fun `what became of the files is still heard after the run has ended`() = runTest(UnconfinedTestDispatcher()) {
        val run = PanelRun(backgroundScope) {}
        val files = MutableStateFlow<WriteBackState>(WriteBackState.Pending)
        run.follow(Launch.Started(handle, says(ExecutionEvent.OutputChunk("h", at, "hi"))), RunTarget.Termux, "ls", files)
        assertFalse(run.busy); assertEquals("hi", run.output); assertEquals(WriteBackState.Pending, run.writeBack)
        val gone = WriteBackState.Failed("Termux didn't answer")
        files.value = gone
        assertEquals(gone, run.writeBack)
    }

    @Test fun `a new run hears nothing of the files of the one before`() = runTest(UnconfinedTestDispatcher()) {
        val run = PanelRun(backgroundScope) {}
        val files = MutableStateFlow<WriteBackState>(WriteBackState.Pending)
        run.follow(Launch.Started(handle, says()), RunTarget.Termux, "ls", files)
        run.clear(); files.value = WriteBackState.Failed("late")
        assertNull(run.writeBack)
    }
}
