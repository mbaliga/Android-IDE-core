package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleSegmentedMeter
import com.asystemofcells.hyle.cells.HyleStatusLabel
import dev.fonebrew.ui.components.RunStatusSpecs
import dev.fonebrew.domain.agent.AgentRunLog
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.agent.SessionOutcome
import dev.fonebrew.domain.agent.StepLogPresenter

/**
 * The step log as plain, glyph-and-label text (never colour alone). Pure rendering lives in
 * [StepLogPresenter]; this only lays the lines out. Used live during a run and again, from the
 * kept [AgentRunLog], on the review screen. How a run ended is a Hyle status (glyph + word, from
 * [RunStatusSpecs]) over the reason's own sentence; tokens against the cap are a [HyleSegmentedMeter]
 * (striped, "AMOUNT NOT KNOWN", when the engine reported no usage); an on-device run shows no money figure.
 */
@Composable
fun AgentRunLogView(
    engine: EngineBadge,
    seedNotes: List<String>,
    steps: List<AgentStep>,
    totals: RunTotals,
    stop: SessionOutcome?,
    format: (Long) -> String,
    tokenBudget: Long? = null,
) {
    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
        Text(StepLogPresenter.header(engine), style = MaterialTheme.typography.labelMedium)
        seedNotes.forEach { Hint("Context: $it") }
        steps.forEach { s -> StepLogPresenter.step(s).forEach { Hint(it) } }
        stop?.let {
            HyleStatusLabel(RunStatusSpecs.forStop(it.stop), live = true)
            Hint("${it.stop.label}: ${it.stopDetail}")
        }
        tokenBudget?.let { b ->
            val m = AgentMeter.plan(totals, b)
            HyleSegmentedMeter(m.done, m.total, m.twin, mode = m.mode)
        }
        Hint(StepLogPresenter.tokens(totals) + " | " + AgentMeter.costLine(totals, engine.cloud, format))
    }
}

@Composable
fun AgentRunLogView(log: AgentRunLog, format: (Long) -> String, tokenBudget: Long? = null) =
    AgentRunLogView(log.engine, log.seedNotes, log.outcome.steps, log.outcome.totals, log.outcome, format, tokenBudget)
