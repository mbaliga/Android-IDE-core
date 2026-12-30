// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.execution

import dev.fonebrew.domain.runtime.termux.WorkspaceMirror

/** A Termux run whose files are not back yet, with all it takes to bring them back after the app was closed. */
data class AwayRun(val handleId: String, val token: String, val projectId: String, val command: String, val startedAtMs: Long, val mirrored: WorkspaceMirror.Mirrored)

/** Remembers those runs for as long as their files are away. */
interface AwayRuns {
    fun put(run: AwayRun)
    fun remove(handleId: String)
    fun all(): List<AwayRun>

    object None : AwayRuns {
        override fun put(run: AwayRun) = Unit
        override fun remove(handleId: String) = Unit
        override fun all(): List<AwayRun> = emptyList()
    }
}
