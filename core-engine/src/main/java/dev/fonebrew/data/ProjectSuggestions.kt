// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.agent.AgentRepo
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.project.DraftJournal
import dev.fonebrew.domain.project.ProjectAgentRepo
import dev.fonebrew.domain.project.ProjectEditApplier
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.SuggestedChanges
import dev.fonebrew.domain.record.AgentRunRecording
import dev.fonebrew.domain.record.RunEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The agent suggesting changes to the projects on this phone. A run and what it suggested live as long as
 * the app does, and the suggestion longer: each project keeps its own on disk until the person has dealt
 * with it. One run at a time, for they would all want the same model.
 *
 * Used from the main thread only.
 */
class ProjectSuggestions(
    private val scope: CoroutineScope,
    private val run: suspend (AgentRepo, ProjectRecord, AgentWork.Ask, CancelToken, AgentObserver) -> Result<AgentRepoRunner.Proposal>,
    private val jobs: BackgroundJobs,
    private val workspaceOf: (ProjectRecord) -> ProjectWorkspace,
    private val journalOf: (ProjectRecord) -> DraftJournal,
    private val keptOf: (ProjectRecord) -> dev.fonebrew.data.project.SuggestionFile?,
    /** Adds what was written, and the yes to it, to the record of the run. */
    private val recordApplied: (recordId: String?, approved: ChangeSet, what: List<RunEvent>) -> Unit,
    private val keepAlive: (Boolean) -> Unit = {},
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val made = HashMap<String, AgentWork>()
    private val writing = HashSet<String>()

    private val _running = MutableStateFlow<ProjectRecord?>(null)
    /** The project a run is going on. */
    val running: StateFlow<ProjectRecord?> = _running.asStateFlow()

    /** The run on [project] and what it suggested, also from before the app was closed. */
    fun of(project: ProjectRecord): AgentWork = made.getOrPut(project.id) {
        AgentWork(
            scope,
            run = { ask, cancel, observer -> run(onIo(ProjectAgentRepo(workspaceOf(project))), project, ask, cancel, observer) },
            jobs, AgentReviewHolder(),
            keepAlive = { on -> _running.value = project.takeIf { on }; keepAlive(on) },
            kept = keptOf(project), kind = "agent-suggest", title = "Agent on ${project.name}", io = io,
        )
    }

    /** False when a run is already going, on this project or another. */
    fun start(project: ProjectRecord, objective: String, modelId: String, onDevice: Boolean, budgets: AgentBudgets): Boolean =
        _running.value == null && of(project).start(AgentWork.Ask(objective, emptyList(), modelId, onDevice, budgets, from = project.id))

    /** Writes [approved] into [project]. A file that no longer reads as the agent read it is left alone, and its change goes on waiting. */
    fun write(project: ProjectRecord, approved: ChangeSet) {
        val work = of(project)
        if (!work.state.value.waiting || !writing.add(project.id)) return
        val recordId = work.state.value.proposal?.recordId
        scope.launch {
            try {
                val results = withContext(io) { ProjectEditApplier(workspaceOf(project), journalOf(project)).apply(approved) }
                val done = results.filterIsInstance<ProjectEditApplier.Result.Applied>().mapTo(HashSet()) { it.path }
                withContext(io) { recordApplied(recordId, approved, AgentRunRecording.written(approved).filter { it.path in done }) }
                work.wrote(SuggestedChanges.left(approved, results), SuggestedChanges.said(results))
            } finally {
                writing -= project.id
            }
        }
    }

    /** [project] was deleted. */
    fun forget(project: ProjectRecord) { made.remove(project.id)?.forget() }

    /** Reading a tree and a file is disk work; the run itself is on the main thread, as the app's other runs are. */
    private fun onIo(repo: AgentRepo) = object : AgentRepo {
        override suspend fun list(path: String) = withContext(io) { repo.list(path) }
        override suspend fun read(path: String) = withContext(io) { repo.read(path) }
    }
}
