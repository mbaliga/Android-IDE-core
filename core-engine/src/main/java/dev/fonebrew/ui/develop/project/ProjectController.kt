package dev.fonebrew.ui.develop.project

import dev.fonebrew.data.project.GitAccessStore
import dev.fonebrew.data.project.ProjectPlaceStore
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.data.project.ProjectRegistry
import dev.fonebrew.domain.gitcore.GitException
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.client.CloneOptions
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.TransferEvent
import dev.fonebrew.domain.project.BranchList
import dev.fonebrew.domain.project.ConflictSnapshot
import dev.fonebrew.domain.project.DocumentSession
import dev.fonebrew.domain.project.DraftJournal
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.domain.project.ProjectEvent
import dev.fonebrew.domain.project.ProjectGit
import dev.fonebrew.domain.project.ProjectPart
import dev.fonebrew.domain.project.ProjectPlace
import dev.fonebrew.domain.project.ProjectStatus
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.PullResult
import dev.fonebrew.domain.project.ResolveChoice
import dev.fonebrew.domain.project.WorkspaceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State and actions behind Develop → Project. It lives as long as the app does, so leaving the tab or the room
 * keeps the project, the open file and a clone under way; where it was is also written down ([places]), for
 * when Android closes the app. UI-framework-free: composables observe the flows and
 * call these methods; each long operation runs once at a time ([busy]) and reports a plain-language
 * [message] (a failure is words, never a stack trace, and never contains a credential).
 */
class ProjectController(
    private val scope: CoroutineScope,
    private val registry: ProjectRegistry,
    private val git: ProjectGit,
    private val access: GitAccessStore,
    private val workspaceOf: (ProjectRecord) -> ProjectWorkspace,
    private val draftsOf: (ProjectRecord) -> DraftJournal,
    private val places: ProjectPlaceStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val projects: StateFlow<List<ProjectRecord>> get() = registry.projects

    private val _selected = MutableStateFlow<ProjectRecord?>(null)
    val selected: StateFlow<ProjectRecord?> = _selected.asStateFlow()

    private val _status = MutableStateFlow<ProjectStatus?>(null)
    val status: StateFlow<ProjectStatus?> = _status.asStateFlow()

    private val _branches = MutableStateFlow<BranchList?>(null)
    val branches: StateFlow<BranchList?> = _branches.asStateFlow()

    private val _conflicts = MutableStateFlow<ConflictSnapshot?>(null)
    val conflicts: StateFlow<ConflictSnapshot?> = _conflicts.asStateFlow()

    private val _busy = MutableStateFlow<String?>(null)
    /** What is running right now ("Cloning…"), or null when idle. */
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun clearMessage() { _message.value = null }

    private val _progress = MutableStateFlow<String?>(null)
    val progress: StateFlow<String?> = _progress.asStateFlow()

    private var job: Job? = null

    fun path(p: ProjectRecord): String = registry.directoryOf(p).absolutePath
    val identity: Identity? get() = access.identity()

    // ------------------------------------------------------------------ selection

    private val _place = MutableStateFlow<ProjectPlace?>(null)
    /** Where in the open project the screen is; null when none is open. */
    val place: StateFlow<ProjectPlace?> = _place.asStateFlow()

    /** The open project's files, for reading and editing. Null when none is open. */
    var workspace: ProjectWorkspace? = null
        private set
    private var file: OpenFile? = null

    init {
        places.load()?.let { was ->
            val p = registry.find(was.projectId)
            if (p == null) places.save(null)
            else runCatching { was.stillThere(workspaceOf(p)) { draftsOf(p).get(it) != null } }.getOrNull()?.let { show(p, it) }
        }
    }

    fun open(p: ProjectRecord, part: ProjectPart = if (p.name == PracticeProject.NAME) ProjectPart.AGENT else ProjectPart.FILES) {
        leaveFile(tell = true)
        show(p, ProjectPlace(p.id, part))
    }

    private fun show(p: ProjectRecord, at: ProjectPlace) {
        workspace = workspaceOf(p)
        moveTo(at)
        _status.value = null; _branches.value = null; _conflicts.value = null
        _selected.value = p
        refresh()
    }

    fun close() {
        leaveFile(tell = true)
        _selected.value = null; _status.value = null; _branches.value = null; _conflicts.value = null
        moveTo(null); workspace = null
    }

    private fun moveTo(at: ProjectPlace?) { if (_place.value != at) { _place.value = at; places.save(at) } }
    fun showPart(part: ProjectPart) { _place.value?.let { moveTo(it.copy(part = part)) } }
    fun showFolder(folder: String) { _place.value?.let { moveTo(it.copy(folder = folder)) } }

    // ------------------------------------------------------------------ the open file

    fun openFile(spot: FileSpot) {
        val p = _selected.value ?: return
        leaveFile(tell = true)
        file = OpenFile(spot, DocumentSession.open(workspace ?: return, spot.path, draftsOf(p)))
        _place.value?.let { moveTo(it.copy(file = spot.path)) }
    }

    /** What the editor shows. After Android has closed the app it is opened again, with the words that weren't saved. */
    fun currentFile(): OpenFile? {
        val path = _place.value?.file ?: return null
        file?.takeIf { it.spot.path == path }?.let { return it }
        val p = _selected.value ?: return null
        return OpenFile(FileSpot(path, 0, 0, 0), DocumentSession.open(workspace ?: return null, path, draftsOf(p))).also { it.resume(); file = it }
    }

    fun closeFile() {
        leaveFile(tell = false)
        _place.value?.let { moveTo(it.copy(file = null)) }
        refresh()
    }

    private fun leaveFile(tell: Boolean) {
        val f = file ?: return
        f.keep(now())
        if (tell && f.unsaved) _message.value = "What you hadn't saved in ${f.spot.path} is kept. Open it again to go on."
        file = null
    }

    fun refresh() {
        val p = _selected.value ?: return
        scope.launch {
            runCatching {
                _status.value = git.status(path(p))
                _branches.value = git.branches(path(p))
                _conflicts.value = if (_status.value?.operation != null) git.conflicts(path(p)) else null
            }.onFailure { _message.value = describe(it) }
        }
    }

    // ------------------------------------------------------------------ clone

    fun clone(url: String, name: String?) {
        val u = url.trim()
        if (u.isEmpty()) { _message.value = "Enter the repository address first."; return }
        val rec = try { registry.reserve(name?.takeIf { it.isNotBlank() } ?: ProjectRegistry.nameFromUrl(u), u) } catch (e: IllegalArgumentException) {
            _message.value = e.message; return
        }
        launch("Cloning ${rec.name}…") {
            val dir = registry.directoryOf(rec)
            dir.parentFile?.mkdirs()
            try {
                git.clone(u, dir.absolutePath, CloneOptions()).collect { ev ->
                    _progress.value = when (ev) {
                        is ProjectEvent.Transfer -> transferText(ev.event)
                        is ProjectEvent.Submodule -> "submodule ${ev.path}: ${ev.note}"
                        ProjectEvent.Done -> null
                    }
                }
                registry.commit(rec)
                _message.value = "Cloned ${rec.name}."
                open(rec)
            } catch (e: Throwable) {
                // never leave a half clone behind (the engine already removes its staging dir; this covers submodules)
                if (dir.exists()) dir.deleteRecursively()
                throw e
            } finally { _progress.value = null }
        }
    }

    /** Starts a project here, with no network: [files] and one first commit in the person's own name. */
    fun createNew(name: String, files: Map<String, String> = emptyMap(), opened: () -> Unit = {}) {
        val who = identity
        if (who == null) { _message.value = "Set your name and email under Git access first. Each commit carries them."; return }
        if (registry.projects.value.any { it.name.equals(name.trim(), ignoreCase = true) }) { _message.value = "There is already a project called ${name.trim()}."; return }
        val rec = registry.reserve(name, null)
        launch("Starting ${rec.name}") {
            val dir = registry.directoryOf(rec)
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    dir.mkdirs()
                    files.ifEmpty { mapOf("README.md" to "# ${rec.name}\n") }.forEach { (p, text) -> java.io.File(dir, p).also { it.parentFile?.mkdirs() }.writeText(text) }
                }
                git.initWithCommit(dir.absolutePath, "Start ${rec.name}", who)
                registry.commit(rec)
                open(rec); opened()
            } catch (e: Throwable) { dir.deleteRecursively(); throw e }
        }
    }

    fun delete(p: ProjectRecord) {
        launch("Deleting ${p.name}…") {
            if (_selected.value?.id == p.id) close()
            registry.remove(p.id)
            _message.value = "Deleted ${p.name} from this phone."
        }
    }

    // ------------------------------------------------------------------ changes

    fun stage(paths: List<String>) = act("Staging…") { git.stage(it, paths) }
    fun unstage(paths: List<String>) = act("Unstaging…") { git.unstage(it, paths) }
    fun discard(paths: List<String>) = act("Discarding…") { git.discard(it, paths) }

    fun commit(message: String) {
        val who = identity
        if (who == null) { _message.value = "Set your name and email under Git access first - commits are never made under an invented identity."; return }
        act("Committing…") { _message.value = "Committed ${git.commit(it, message, who).take(10)}." }
    }

    // ------------------------------------------------------------------ branches / network

    fun checkout(branch: String) = act("Switching to $branch…") { git.checkout(it, branch) }
    fun createBranch(name: String) = act("Creating $name…") { git.createBranch(it, name.trim()) }
    fun fetch() = act("Fetching…") { git.fetch(it) { e -> _progress.value = transferText(e) }; _message.value = "Fetched." }
    fun push() = act("Pushing…") { git.push(it, onEvent = { e -> _progress.value = transferText(e) }); _message.value = "Pushed." }

    fun pull() {
        act("Pulling…") { p ->
            _message.value = when (val r = git.pull(p, identity = identity, onEvent = { e -> _progress.value = transferText(e) })) {
                PullResult.UpToDate -> "Already up to date."
                is PullResult.FastForwarded -> "Fast-forwarded to ${r.head.take(10)}."
                is PullResult.Merged -> "Merged cleanly as ${r.head.take(10)}. Push when you are ready."
                is PullResult.Conflicts -> "Merge stopped: ${if (r.paths.size == 1) "1 file clashes" else "${r.paths.size} files clash"}. Resolve them below - nothing is lost, and you can abort."
            }
        }
    }

    // ------------------------------------------------------------------ conflicts

    fun resolveFile(file: String, choice: ResolveChoice) = act("Resolving $file…") { git.resolveFile(it, file, choice) }
    fun resolveRegions(file: String, choices: Map<Int, ResolveChoice>) = act("Resolving $file…") { git.resolveRegions(it, file, choices) }

    fun continueMerge(message: String?) {
        act("Finishing the merge…") { _message.value = "Merge committed as ${git.continueOperation(it, message, identity).take(10)}. Push when you are ready." }
    }

    fun abortMerge(discardLocalChanges: Boolean) {
        act("Aborting the merge…") { git.abortOperation(it, discardLocalChanges); _message.value = "Merge abandoned; your files are back as they were." }
    }

    // ------------------------------------------------------------------ plumbing

    private fun act(label: String, body: suspend (path: String) -> Unit) {
        val p = _selected.value ?: return
        launch(label) { body(path(p)); refreshNow(p) }
    }

    private suspend fun refreshNow(p: ProjectRecord) {
        _status.value = git.status(path(p))
        _branches.value = git.branches(path(p))
        _conflicts.value = if (_status.value?.operation != null) git.conflicts(path(p)) else null
    }

    private fun launch(label: String, body: suspend () -> Unit) {
        if (_busy.value != null) { _message.value = "Wait for \"${_busy.value}\" to finish."; return }
        _busy.value = label; _message.value = null
        job = scope.launch {
            try { body() }
            catch (c: CancellationException) { _message.value = "Cancelled."; throw c }
            catch (t: Throwable) { _message.value = describe(t); _selected.value?.let { runCatching { refreshNow(it) } } }
            finally { _busy.value = null; _progress.value = null }
        }
    }

    fun cancel() { job?.cancel() }

    companion object {
        /** A failure in plain words. Never includes URLs with userinfo, tokens or stack frames. */
        fun describe(t: Throwable): String = when (t) {
            is GitClientException -> t.failure.explanation
            is GitException -> t.message ?: "Git could not complete that."
            is WorkspaceException -> t.message ?: "The file operation failed."
            is dev.fonebrew.domain.gitcore.merge.SessionException -> t.message ?: "That conflict could not be resolved."
            else -> "That did not work (${t.javaClass.simpleName})."
        }

        fun transferText(e: TransferEvent): String = e.toString().substringBefore('(').ifBlank { "working" } + when (e) {
            is TransferEvent.Receiving -> " ${e.bytes / 1024} KB"
            else -> ""
        }
    }
}
