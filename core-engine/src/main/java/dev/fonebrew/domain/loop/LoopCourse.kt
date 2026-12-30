// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.drift.CourseGate
import dev.fonebrew.domain.drift.DriftSign
import dev.fonebrew.domain.drift.LoopWatcher
import dev.fonebrew.domain.drift.OnTaskJudge
import dev.fonebrew.domain.drift.SignKind
import dev.fonebrew.domain.record.CheckResult
import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.Words
import kotlinx.coroutines.CancellationException

/**
 * Keeps a loop's run on its course: looks at each answer, asks the person through [gate] when something is
 * wrong, and writes both down with [note]. With nobody there, the gate says no and the run ends.
 */
class LoopCourse(
    private val objective: String,
    private val gate: CourseGate,
    private val note: (RunEvent) -> Unit,
    /** A model on this phone that is asked now and then; null when the person hasn't turned that on. */
    private val judge: suspend () -> OnTaskJudge? = { null },
    private val watcher: LoopWatcher = LoopWatcher(),
    private val judgeEvery: Int = 5,
) {
    private val lately = ArrayList<String>()

    /** Why the run should end after [step], or null when it may go on. */
    suspend fun after(step: GraphStep, name: String): String? {
        val n = step.index + 1
        lately += "$name: ${step.output.replace('\n', ' ').take(140)}"
        // Several asked the same thing side by side, or for a set number of rounds, are meant to end up saying the same.
        val signs = listOfNotNull(if (step.planned) null else watcher.see(n, step.nodeId, name, step.output), if (lately.size % judgeEvery == 0) offTask(n) else null)
        for (sign in signs) {
            val goOn = gate.mayGoOn(sign)
            note(RunEvent.Check("course", if (goOn) CheckResult.WARNING else CheckResult.STOPPED, Words.of("${sign.kind.label}. ${sign.detail}"), step = n))
            if (!goOn) return sign.detail
        }
        return null
    }

    private suspend fun offTask(n: Int): DriftSign? {
        val judge = judge() ?: return null
        val o = try { judge.ask(objective, lately.takeLast(judgeEvery)) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        note(RunEvent.Check("on task", if (o == null) CheckResult.NOT_RUN else if (o.onTask) CheckResult.OK else CheckResult.WARNING, by = o?.by, step = n))
        return if (o == null || o.onTask) null else DriftSign(SignKind.OFF_TASK, n, "${o.by} thinks the last steps have left what you asked for")
    }
}
