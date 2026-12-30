package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fonebrew.data.AgentRepoRunner
import dev.fonebrew.domain.agent.DispatchPlanner
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.agent.PublishChoice
import dev.fonebrew.domain.agent.PublishPlanner
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.git.CiState
import dev.fonebrew.domain.git.GitHost
import kotlinx.coroutines.launch

/**
 * Where the approved change goes. Nothing is selected by default and nothing is sent until the
 * user picks an option and taps the explicit button; the plan is built only by [PublishPlanner]
 * from a non-empty approved set. After publishing: an explicit Check CI (ONE request per tap, no
 * polling) and an explicit Run workflow that names the workflow and asks for confirmation. Host
 * behaviour is owner-verified.
 */
@Composable
fun AgentPublishSheet(
    runner: AgentRepoRunner,
    host: GitHost,
    approved: ChangeSet,
    objective: String,
    engine: EngineBadge,
    summary: String?,
    /** The run these changes came from, so what becomes of them is on its record. */
    recordId: String? = null,
    /** They are where they were sent, so they no longer wait for anybody. */
    onSent: () -> Unit,
    /** Some of them are, and only these still wait. */
    onSentPart: (ChangeSet) -> Unit,
    /** Nothing was sent, and the changes go on waiting. */
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val app = (androidx.compose.ui.platform.LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container
    val model = remember(host, objective) { PublishPlanner.sheet(host, objective, java.util.UUID.randomUUID().toString().take(6)) }
    var choice by remember { mutableStateOf<PublishChoice?>(null) }
    // One at a time, also after this page was left and opened again.
    val work = app.publishWork
    var busy by work::busy
    val sent = work.result?.takeIf { it.of === approved }
    val error = sent?.error; val outcome = sent?.outcome
    var branchName by remember { mutableStateOf(sent?.branch ?: model.suggestedBranch) }
    var ci by remember { mutableStateOf<CiState?>(null) }
    var ciNote by remember { mutableStateOf<String?>(null) }
    var workflow by remember { mutableStateOf("") }
    var confirmText by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<dev.fonebrew.domain.agent.DispatchRequest?>(null) }
    var workflowNote by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth()) {
        Text("Where should this change go?", style = MaterialTheme.typography.titleSmall)
        Hint((if (approved.effective.size == 1) "1 changed file" else "${approved.effective.size} changed files") + " for ${dev.fonebrew.domain.git.AgentTarget.label(host)}. Nothing is sent until you press Publish.")
        val done = outcome != null
        Spacer(Modifier.height(6.dp))
        WayOn(model.direct.title, model.direct.detail, choice is PublishChoice.Direct, enabled = !busy && !done) { choice = PublishChoice.Direct }
        WayOn(model.branchPr.title, model.branchPr.detail, choice is PublishChoice.BranchAndPr, enabled = !busy && !done) { choice = PublishChoice.BranchAndPr(branchName) }
        if (choice is PublishChoice.BranchAndPr) {
            com.asystemofcells.hyle.cells.HyleField(
                branchName, { branchName = it; choice = PublishChoice.BranchAndPr(it) },
                label = "New branch name (base: ${model.baseBranch})", modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(6.dp))
        val plan = PublishPlanner.plan(choice, approved, host)
        (plan as? PublishPlanner.PlanResult.NotReady)?.let { if (choice != null) Hint(it.reason) }
        (plan as? PublishPlanner.PlanResult.Ready)?.let { Hint("Will do: " + it.plan.describe()) }
        if (!done) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WireButton(
                    if (busy) "Publishing" else "Publish",
                    enabled = !busy && plan is PublishPlanner.PlanResult.Ready,
                    onClick = {
                        val p = (plan as PublishPlanner.PlanResult.Ready).plan
                        val before = sent?.branch
                        busy = true; work.result = null
                        // Not this page's own: a branch without its commit is what leaving in the middle would make.
                        app.workScope.launch {
                            try {
                                runner.publish(p, PublishPlanner.commitMessage(objective), engine, summary, recordId, before).fold(
                                    { work.result = Published(approved, it, null); onSent() },
                                    { e ->
                                        val half = e as? dev.fonebrew.data.AgentPublisher.HalfSent
                                        val some = half?.arrived?.isEmpty == false
                                        val left = if (some) half!!.left else approved
                                        work.result = Published(left, null, "${if (some) "Only a part of it was published." else "It was not published."} ${e.message}", if (half?.made == true) half.branch else before)
                                        if (some) onSentPart(left)
                                    },
                                )
                            } finally { busy = false }
                        }
                    },
                )
                WireButton("Back", enabled = !busy, onClick = onBack)
            }
        }
        error?.let { Hint(it) }
        outcome?.let { o ->
            Spacer(Modifier.height(6.dp))
            Text(if (o.allThere) "It is all on ${o.branch} already" else "Published to ${o.branch}", style = MaterialTheme.typography.labelMedium)
            if (o.allThere) Hint("Every file reads that way there, so no commit was made.")
            else Hint((if (o.commitIds.size == 1) "Commit " else "Commits ") + o.commitIds.joinToString(", ") { it.take(10) })
            o.pullRequest?.let { Hint("Pull request ${it.number}${if (it.draft) ", a draft" else ""}: ${it.htmlUrl}") }
            o.pullRequestProblem?.let { Hint(it) }
            Spacer(Modifier.height(6.dp))
            WireButton("Look at its checks", enabled = !busy && o.headSha != null, onClick = {
                val sha = o.headSha ?: return@WireButton
                busy = true; ciNote = null
                scope.launch {
                    try {
                        runner.checkCi(host, sha).fold(
                            { ci = it }, { ciNote = "Its checks couldn't be read. ${it.message}" },
                        )
                    } finally { busy = false }
                }
            })
            ci?.let { Hint("${it.glyph} ${it.label}" + if (it.failingNames.isNotEmpty()) ". Failing: " + it.failingNames.joinToString(", ") else "") }
            ciNote?.let { Hint(it) }
            Hint("The app asks your Git host only when you press this.")
            Spacer(Modifier.height(6.dp))
            com.asystemofcells.hyle.cells.HyleField(workflow, { workflow = it }, label = "Workflow to run there", placeholder = "ci.yml", modifier = Modifier.fillMaxWidth())
            WireButton("Run it", enabled = !busy && workflow.isNotBlank(), onClick = {
                when (val r = DispatchPlanner.prepare(host, workflow, o.branch)) {
                    is DispatchPlanner.Result.Ready -> { pending = r.request; confirmText = r.request.confirmationText }
                    is DispatchPlanner.Result.Invalid -> workflowNote = r.reason
                }
            })
            workflowNote?.let { Hint(it) }
            confirmText?.let { t ->
                AskSheet("Run this on your Git host?", t, "Run it", {
                    val req = pending ?: return@AskSheet
                    confirmText = null; pending = null; busy = true
                    scope.launch {
                        try {
                            runner.runWorkflow(req, confirmed = true).fold(
                                { workflowNote = "${req.workflow} was asked to run on ${req.ref}. Look at its checks to follow it." },
                                { workflowNote = "It was not started. ${it.message}" },
                            )
                        } finally { busy = false }
                    }
                }, { confirmText = null; pending = null })
            }
            Spacer(Modifier.height(6.dp))
            WireButton("Done", onClick = { work.result = null; onDone() })
        }
    }
}
