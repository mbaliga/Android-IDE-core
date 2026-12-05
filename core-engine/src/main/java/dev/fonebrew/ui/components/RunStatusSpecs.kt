package dev.fonebrew.ui.components

import com.asystemofcells.hyle.cells.HyleMark
import com.asystemofcells.hyle.cells.HyleStatusRole
import com.asystemofcells.hyle.cells.HyleStatusSpec
import com.asystemofcells.hyle.cells.HyleStatuses
import dev.fonebrew.domain.agent.StopReason
import dev.fonebrew.domain.loop.AgentStatus
import dev.fonebrew.domain.loop.RunPhase
import dev.fonebrew.domain.loop.RunView

/**
 * Which Hyle status (glyph + word) each run and step state is shown as. Compose-free so the
 * mapping is JVM-tested. The vocabulary is Hyle's (RUNNING, NEEDS YOU, DONE, FAILED, PAUSED) plus
 * one surface-specific word, STOPPED, for a run that ended without finishing and cannot be resumed
 * (the user pressed Stop, or a cap ended it). PAUSED is not used for those: it would promise a resume.
 */
object RunStatusSpecs {
    /** Surface-specific (Hyle's own docs leave STOPPED to the consumer). Its mark is unique in the table. */
    val STOPPED = HyleStatusSpec(HyleMark.STOPPED_ARROW, "STOPPED", role = HyleStatusRole.NEUTRAL)

    /** Every spec this surface can show, for [com.asystemofcells.hyle.cells.checkStatusTable]. */
    val all: List<HyleStatusSpec> = HyleStatuses.all + STOPPED

    fun forAgent(s: AgentStatus): HyleStatusSpec = when (s) {
        AgentStatus.RUNNING -> HyleStatuses.RUNNING
        AgentStatus.DONE -> HyleStatuses.DONE
        AgentStatus.FAILED -> HyleStatuses.FAILED
        AgentStatus.CANCELLED -> STOPPED
    }

    /**
     * The run as a whole. While it runs: RUNNING. Once finished: what the "run" agent row says
     * (failed / stopped), else DONE.
     */
    fun forRun(view: RunView): HyleStatusSpec? = when (view.phase) {
        RunPhase.IDLE -> null
        RunPhase.RUNNING -> HyleStatuses.RUNNING
        RunPhase.FINISHED -> view.agents["run"]?.status?.takeIf { it != AgentStatus.RUNNING }?.let(::forAgent) ?: HyleStatuses.DONE
    }

    /** The run header line without its leading phase word (the status label now says it). */
    fun headerDetail(header: String): String {
        val i = header.indexOf(" · ")
        return if (i < 0) "" else header.substring(i + 3)
    }

    /** Why an agent session ended. The cap stops are STOPPED; the model failing is FAILED. */
    fun forStop(r: StopReason): HyleStatusSpec = when (r) {
        StopReason.FINISHED -> HyleStatuses.DONE
        StopReason.ENGINE_ERROR -> HyleStatuses.FAILED
        StopReason.CANCELLED, StopReason.STEP_LIMIT, StopReason.TOKEN_LIMIT,
        StopReason.BYTE_LIMIT, StopReason.MALFORMED_LIMIT -> STOPPED
    }
}
