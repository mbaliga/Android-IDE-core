package dev.fonebrew.ui.confirm

import com.asystemofcells.hyle.cells.HyleButtonTone
import com.asystemofcells.hyle.cells.HyleConfirmAction
import com.asystemofcells.hyle.cells.HyleConfirmGate
import com.asystemofcells.hyle.cells.HyleConfirmGateKind
import com.asystemofcells.hyle.cells.HyleConfirmSpec
import com.asystemofcells.hyle.cells.HyleMark
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.ui.loops.StagePresenter

/**
 * Compose-free decisions for the confirmations adopted onto Hyle's confirm dialog (lane AD2).
 * Each function returns the [HyleConfirmSpec] a screen hands to `HyleConfirmDialog`; the ordering
 * (safe first, risky last, Back = safe) is Hyle's `planHyleConfirm`, which the tests run over
 * every spec so a bad spec fails here instead of at runtime. Wording is carried over unchanged
 * from the Material dialogs these replace.
 */
object ConfirmSpecs {

    /** Loop-editor node delete (the config sheet's parity path). A node is not history: plain confirm. */
    fun nodeDelete(label: String): HyleConfirmSpec = HyleConfirmSpec(
        title = "Delete “$label”?",
        body = "Removes the node and any edges connected to it. This can't be undone.",
        safe = HyleConfirmAction("Cancel"),
        risky = HyleConfirmAction("Delete", spoken = "Delete node $label"),
        riskyTone = HyleButtonTone.DANGER_OUTLINE,
    )

    /** Stage view delete-with-impact preview: the impact lists are the facts, read before the answers. */
    fun stageDelete(impact: StagePresenter.DeleteImpactPreview): HyleConfirmSpec {
        val facts = buildList {
            if (impact.removedEdgeDescriptions.isNotEmpty()) {
                add("Connections removed:")
                impact.removedEdgeDescriptions.forEach { add("• $it") }
            }
            if (impact.orphanedNodeTitles.isNotEmpty()) {
                add("No longer reachable from Start:")
                impact.orphanedNodeTitles.forEach { add("• $it") }
            }
            if (impact.removedEdgeDescriptions.isEmpty() && impact.orphanedNodeTitles.isEmpty()) {
                add("This stage has no connections yet.")
            }
        }
        return HyleConfirmSpec(
            title = "Delete “${impact.nodeTitle}”?",
            body = "This can't be undone.",
            facts = facts,
            safe = HyleConfirmAction("Cancel"),
            risky = HyleConfirmAction("Delete", spoken = "Delete stage ${impact.nodeTitle}"),
            riskyTone = HyleButtonTone.DANGER_OUTLINE,
        )
    }

    /**
     * Whether deleting [loop] has history that earns the typed-name gate: it has been triggered
     * (not a draft) or has a recorded run. A never-run draft is a plain confirm. A blank name
     * cannot be typed, so it also falls back to the plain confirm.
     */
    fun loopDeleteNeedsTyping(loop: Loop): Boolean =
        loop.name.trim().isNotEmpty() && (loop.state != LoopState.UNUSED || loop.lastRunAt != null)

    /** Loop-list delete (previously immediate; now confirmed, typed when the loop has history). */
    fun loopDelete(loop: Loop): HyleConfirmSpec {
        val shown = loop.name.ifBlank { "Untitled loop" }
        val typed = loopDeleteNeedsTyping(loop)
        return HyleConfirmSpec(
            title = "Delete “$shown”?",
            body = if (typed) {
                "This loop has been run. Deleting it removes the definition from this device. This can't be undone."
            } else {
                "Deleting this draft removes it from this device. This can't be undone."
            },
            safe = HyleConfirmAction("Cancel"),
            risky = HyleConfirmAction("Delete", spoken = "Delete loop $shown"),
            riskyTone = HyleButtonTone.DANGER_OUTLINE,
            gate = if (typed) {
                HyleConfirmGate("Type the loop name to confirm", HyleConfirmGateKind.TYPED, loop.name.trim())
            } else null,
        )
    }

    /** Explicit consent before the free-tier list update reaches the network (a watched action). */
    fun freeTierConsent(sourceUrl: String, enableAuto: Boolean): HyleConfirmSpec = HyleConfirmSpec(
        title = "Go online to update?",
        body = "This connects to the internet and fetches the latest free-tier list from:\n\n" +
            "$sourceUrl\n\n" +
            "Fonebrew is on-device by default; this is the only time it reaches out for this list." +
            if (enableAuto) {
                " Auto-update will then do this each time you open this screen, until you turn it off."
            } else "",
        safe = HyleConfirmAction("Cancel"),
        risky = HyleConfirmAction(
            "Allow",
            spoken = if (enableAuto) "Allow going online and turn on auto-update" else "Allow going online once",
        ),
        riskyTone = HyleButtonTone.WATCHED_OUTLINE,
    )

    /** What the loop run meter shows, decided from the run budget. */
    sealed interface RunMeter {
        /** Step cap known: a segmented meter with its text twin. */
        data class Steps(val done: Int, val total: Int, val twin: String) : RunMeter
        /** Token cap: stays on the budget bar (a fraction, not a count of steps). */
        data class TokenFraction(val fraction: Float) : RunMeter
        object None : RunMeter
    }

    /** Same precedence the budget bar always had: token cap first, then step cap, else nothing. */
    fun runMeter(maxTokens: Long?, maxSteps: Int?, usedTokens: Long, stepsDone: Int): RunMeter = when {
        maxTokens != null && maxTokens > 0 -> RunMeter.TokenFraction(usedTokens.toFloat() / maxTokens)
        maxSteps != null && maxSteps > 0 -> {
            val d = stepsDone.coerceIn(0, maxSteps)
            RunMeter.Steps(d, maxSteps, "$d of $maxSteps steps")
        }
        else -> RunMeter.None
    }

    /** Transient, non-failure notices. Failure is never a snackbar (it keeps the Material one with Retry). */
    data class Notice(val mark: HyleMark, val word: String, val message: String, val actionLabel: String? = null)

    fun verdictMarked(label: String): Notice = Notice(HyleMark.DONE_TICK, "MARKED", "Marked $label", "Undo")
    fun addedToProjects(): Notice = Notice(HyleMark.ADDED_PLUS, "ADDED", "Added to Projects", "Open")
    fun nothingToRead(): Notice =
        Notice(HyleMark.UNAVAILABLE_BARRED_CIRCLE, "UNAVAILABLE", "Nothing to read, or no on-device voice available.")
}
