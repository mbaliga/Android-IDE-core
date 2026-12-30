package dev.fonebrew.ui.develop.project

import dev.fonebrew.data.project.GitAccessStore
import dev.fonebrew.data.project.ProjectPlaceStore
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.data.project.ProjectRegistry
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.client.CloneOptions
import dev.fonebrew.domain.net.ProjectTrouble
import dev.fonebrew.domain.gitcore.client.TransferEvent
import dev.fonebrew.domain.project.BranchList
import dev.fonebrew.domain.project.ConflictSnapshot
import dev.fonebrew.domain.project.DocumentSession
import dev.fonebrew.domain.project.DraftJournal
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.domain.project.ProjectEvent
import dev.fonebrew.domain.project.FileAnswer
import dev.fonebrew.domain.project.ProjectFiles
import dev.fonebrew.domain.project.ProjectGit
import dev.fonebrew.domain.project.ProjectPart
import dev.fonebrew.domain.project.ProjectPlace
import dev.fonebrew.domain.project.ProjectStatus
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.PullResult
import dev.fonebrew.domain.project.ResolveChoice
import dev.fonebrew.domain.project.Trashed
import dev.fonebrew.domain.workspace.files.UndoToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    private val filesOf: (ProjectRecord) -> ProjectFiles,
    /** Told when a project has been deleted, so nothing goes on speaking of it. */
    private val whenGone: (ProjectRecord) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    /** Whether the agent is at work on this project, which would lose its place if the files moved under it. */
    private val agentOn: (projectId: String) -> Boolean = { false },
    /** Keeps the app alive while a clone, a push or a big file is on its way and the person has gone elsewhere. */
    private val hold: (Boolean) -> Unit = {},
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
    /** What is running right now ("Cloning"), or null when idle. */
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun clearMessage() { _message.value = null }

    /** Goes up each time files were made, moved or deleted here, so a list of them is read again. */
    private val _filesChanged = MutableStateFlow(0)
    val filesChanged: StateFlow<Int> = _filesChanged.asStateFlow()

    private val _justDeleted = MutableStateFlow<Pair<String, UndoToken>?>(null)
    /** The last thing sent to the trash, while it can still be taken back with one tap. */
    val justDeleted: StateFlow<Pair<String, UndoToken>?> = _justDeleted.asStateFlow()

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
        // A project can go without a word to this screen; it must not go on showing one that isn't there.
        scope.launch { registry.projects.collect { left -> _selected.value?.let { open -> if (left.none { it.id == open.id }) close() } } }
    }

    fun open(p: ProjectRecord, part: ProjectPart = if (p.name == PracticeProject.NAME) ProjectPart.AGENT else ProjectPart.FILES) {
        leaveFile(tell = true)
        _justDeleted.value = null
        show(p, ProjectPlace(p.id, part))
    }

    private fun show(p: ProjectRecord, at: ProjectPlace) {
        workspace = workspaceOf(p)
        moveTo(at)
        _status.value = null; _branches.value = null; _conflicts.value = null
        _selected.value = p
        refresh()
        scope.launch { if (runCatching { git.clearHalfMade(path(p)) }.getOrDefault(false)) refresh() }
    }

    fun close() {
        leaveFile(tell = true)
        _selected.value = null; _status.value = null; _branches.value = null; _conflicts.value = null
        moveTo(null); workspace = null; _justDeleted.value = null
    }

    private fun moveTo(at: ProjectPlace?) { if (_place.value != at) { _place.value = at; places.save(at) } }
    fun showPart(part: ProjectPart) { _place.value?.let { moveTo(it.copy(part = part)) } }
    fun showFolder(folder: String) { _place.value?.let { moveTo(it.copy(folder = folder)) } }

    // ------------------------------------------------------------------ the open file

    fun openFile(spot: FileSpot) {
        val p = _selected.value ?: return
        leaveFile(tell = true)
        file = OpenFile(spot, try { DocumentSession.open(workspace ?: return, spot.path, draftsOf(p)) } catch (e: Exception) { _message.value = describe(e); return })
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
        if (f.notKept) _message.value = "There was no room on this phone to keep what you hadn't saved in ${f.spot.path}."
        else if (tell && f.unsaved) _message.value = "What you hadn't saved in ${f.spot.path} is kept. Open it again to go on."
        file = null
    }

    fun refresh() {
        val p = _selected.value ?: return
        scope.launch {
            runCatching { refreshNow(p) }.onFailure { if (_selected.value?.id == p.id) _message.value = describe(it) }
        }
    }

    // ------------------------------------------------------------------ files by hand

    fun forgetDeleted() { _justDeleted.value = null }

    fun newFile(folder: String, name: String) = files({ it.newFile(folder, name) }) { openFile(FileSpot(it.path, 0, 0, 0)) }
    fun newFolder(folder: String, name: String) = files({ it.newFolder(folder, name) }) { showFolder(it.path) }
    fun rename(path: String, name: String) = files({ it.rename(path, name) })

    /** To the trash, then [done]. When it doesn't fit there nothing happens yet: [tooBig] asks whether it should go for good. */
    fun trash(path: String, tooBig: (words: String) -> Unit, done: () -> Unit) = files(
        { it.delete(path) },
        refused = { if (it.tooBig) tooBig(it.words) else { _message.value = it.words; done() } },
    ) { d -> d.token?.let { _justDeleted.value = path.substringAfterLast('/') to it }; done() }

    fun deleteForGood(path: String) = files({ it.deleteForGood(path) })
    fun putBack(token: UndoToken) = files({ it.putBack(token) }) { if (_justDeleted.value?.second == token) _justDeleted.value = null; _message.value = "${it.path} is back." }

    suspend fun trashed(): List<Trashed> = _selected.value?.let { p -> withContext(Dispatchers.IO) { filesOf(p).trashed() } }.orEmpty()

    fun emptyTrash() {
        val p = _selected.value ?: return
        scope.launch {
            withContext(Dispatchers.IO) { filesOf(p).emptyTrash() }
            _justDeleted.value = null; _filesChanged.value++
        }
    }

    private fun files(act: (ProjectFiles) -> FileAnswer, refused: (FileAnswer.No) -> Unit = { _message.value = it.words }, done: (FileAnswer.Done) -> Unit = {}) {
        val p = _selected.value ?: return
        scope.launch {
            val r = withContext(Dispatchers.IO) { filesOf(p).run(act) }
            if (_selected.value?.id != p.id) return@launch
            when (r) {
                is FileAnswer.No -> refused(r)
                is FileAnswer.Done -> { _message.value = null; done(r); _filesChanged.value++; refresh() }
            }
        }
    }

    // ------------------------------------------------------------------ clone

    /** Takes away what was made of [rec] so far, but never through a link in it, which may lead to another project. */
    private suspend fun dropHalf(rec: ProjectRecord) = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { dev.fonebrew.domain.workspace.files.Trash.gone(registry.makingOf(rec)) }

    fun clone(url: String, name: String?) {
        val u = url.trim()
        if (u.isEmpty()) { _message.value = "Enter the repository address first."; return }
        val rec = try { registry.reserve(name?.takeIf { it.isNotBlank() } ?: ProjectRegistry.nameFromUrl(u), u) } catch (e: IllegalArgumentException) {
            _message.value = e.message; return
        }
        launch("Cloning ${rec.name}") {
            // The projects inside it come after it, so it stays marked as half made until they are here too.
            val dir = registry.makingOf(rec)
            dir.parentFile?.mkdirs()
            val missing = LinkedHashMap<String, String>()
            try {
                git.clone(u, dir.absolutePath, CloneOptions()).collect { ev ->
                    _progress.value = when (ev) {
                        is ProjectEvent.Transfer -> transferText(ev.event)
                        is ProjectEvent.Submodule -> "submodule ${ev.path}: ${ev.note}"
                        is ProjectEvent.PartMissing -> { missing[ev.path ?: "a project inside it"] = ev.why; null }
                        ProjectEvent.Done -> null
                    }
                }
                registry.finish(rec)
                open(rec)
                _message.value = "Cloned ${rec.name}." + if (missing.isEmpty()) "" else " " + notHere(missing)
            } catch (e: Throwable) {
                // The engine removes its own staging folder; this covers the projects inside.
                dropHalf(rec); throw e
            } finally { _progress.value = null }
        }
    }

    /** Starts a project here, with no network: the [files] for it and one first commit in the person's own name. */
    fun createNew(name: String, files: (name: String) -> Map<String, ByteArray>, opened: () -> Unit = {}) {
        val who = identity
        if (who == null) { _message.value = "Set your name and email under Git access first. Each commit carries them."; return }
        if (registry.projects.value.any { it.name.equals(name.trim(), ignoreCase = true) }) { _message.value = "There is already a project called ${name.trim()}."; return }
        val rec = registry.reserve(name, null)
        launch("Starting ${rec.name}") {
            val dir = registry.makingOf(rec)
            try {
                withContext(Dispatchers.IO) {
                    dir.mkdirs()
                    files(rec.name).forEach { (p, bytes) -> java.io.File(dir, p).also { it.parentFile?.mkdirs() }.writeBytes(bytes) }
                }
                git.initWithCommit(dir.absolutePath, "Start ${rec.name}", who)
                registry.finish(rec)
                open(rec); opened()
            } catch (e: Throwable) { dropHalf(rec); throw e }
        }
    }

    // ------------------------------------------------------------------ to a file and back

    /** Everything in [p], its history too, in one zip: for a project that was never pushed there is no other way out. */
    /** [undo] takes away a file that was only half written. */
    fun saveToFile(p: ProjectRecord, undo: () -> Unit = {}, open: () -> java.io.OutputStream?) {
        launch("Saving ${p.name}") {
            // Words in the editor that aren't saved yet belong to the project as much as the rest.
            if (_selected.value?.id == p.id) file?.keep(now())
            val unsaved = draftsOf(p).paths().size
            val done = try {
                withContext(Dispatchers.IO) {
                    val out = open() ?: throw java.io.IOException("That place couldn't be opened.")
                    dev.fonebrew.domain.project.ProjectZip.write(registry.directoryOf(p), p.name, out) { ensureActive() }
                }
            } catch (t: Throwable) { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { undo() }; throw t }
            _message.value = listOfNotNull(
                "Saved ${p.name} and its history to a file.",
                if (unsaved == 0) null else if (unsaved == 1) "What you hadn't saved in 1 file isn't in it." else "What you hadn't saved in $unsaved files isn't in it.",
                if (done.links == 0) null else if (done.links == 1) "1 link to another place was left out." else "${done.links} links to other places were left out.",
            ).joinToString(" ")
        }
    }

    /** Brings in a project from a zip: one saved here, or one downloaded from a Git host's page. */
    fun openFromFile(open: () -> java.io.InputStream?) {
        launch("Opening the project") {
            val rec0 = registry.reserve("project", null)
            val dir = registry.makingOf(rec0)
            try {
                val name = withContext(Dispatchers.IO) {
                    dir.parentFile?.mkdirs()
                    val from = open() ?: throw java.io.IOException("That file couldn't be opened.")
                    dev.fonebrew.domain.project.ProjectZip.read(from, dir) { ensureActive() }
                }
                val taken = registry.projects.value.mapTo(HashSet()) { it.name.lowercase() }
                val free = (sequenceOf(name) + generateSequence(2) { it + 1 }.map { "$name $it" }).first { it.lowercase() !in taken }
                if (!java.io.File(dir, ".git").exists()) {
                    val who = identity ?: throw IllegalArgumentException("Set your name and email under Git access first. This zip has no history, so the project starts with a commit of yours.")
                    git.initWithCommit(dir.absolutePath, "Start $free", who)
                }
                val address = git.address(dir.absolutePath)?.takeIf { runCatching { ProjectRegistry.checkAddress(it) }.isSuccess }
                val rec = rec0.copy(name = free.take(80), remoteUrl = address)
                registry.finish(rec)
                open(rec)
                _message.value = "$free is here."
            } catch (e: Throwable) { dropHalf(rec0); throw e }
        }
    }

    /** What would go with [p] and is nowhere else, in a sentence. */
    suspend fun onlyHere(p: ProjectRecord): String =
        dev.fonebrew.domain.project.OnlyHere.say(p.remoteUrl == null, runCatching { git.status(path(p)) }.getOrNull())

    /** What has changed in [file], put up for the next commit ([staged]) or not yet; a sentence when it can't be shown. */
    suspend fun changeOf(file: String, staged: Boolean): dev.fonebrew.domain.project.SeenChange {
        val p = _selected.value ?: return dev.fonebrew.domain.project.SeenChange.NoLines("The project is closed.")
        return try { git.changeOf(path(p), file, staged) }
        catch (c: CancellationException) { throw c }
        catch (t: Throwable) { dev.fonebrew.domain.project.SeenChange.NoLines(describe(t)) }
    }

    fun delete(p: ProjectRecord) {
        if (agentOn(p.id)) { _message.value = "The agent is working on ${p.name}. Stop it first."; return }
        launch("Deleting ${p.name}") {
            if (_selected.value?.id == p.id) close()
            withContext(Dispatchers.IO) { registry.remove(p.id) }
            keepCommitWords(p.id, "")
            whenGone(p)
            _message.value = "Deleted ${p.name} from this phone."
        }
    }

    // ------------------------------------------------------------------ changes

    fun stage(paths: List<String>) = move("Staging") { git.stage(it, paths) }
    fun unstage(paths: List<String>) = move("Unstaging") { git.unstage(it, paths) }
    fun discard(paths: List<String>) = move("Discarding") { git.discard(it, paths) }

    /** For what would change the branch or its commits while the agent counts on them. */
    private fun move(label: String, body: suspend (path: String) -> Unit) {
        if (_selected.value?.let { agentOn(it.id) } == true) { _message.value = AGENT_HERE; return }
        act(label, body)
    }

    private val _commitWords = MutableStateFlow<Map<String, String>>(emptyMap())
    /** What was typed for each project's next commit, by its id, so that looking at a file first doesn't lose it. */
    val commitWords: StateFlow<Map<String, String>> = _commitWords.asStateFlow()
    fun keepCommitWords(projectId: String, words: String) = _commitWords.update { if (words.isEmpty()) it - projectId else it + (projectId to words) }

    /** Once it is committed, and only then, the words go: a refused commit leaves them where they were written. */
    fun commit(message: String) {
        val p = _selected.value ?: return
        val who = identity
        if (who == null) { _message.value = "Set your name and email under Git access first. Each commit carries them."; return }
        move("Committing") { _message.value = "Committed ${git.commit(it, message, who).take(10)}."; keepCommitWords(p.id, "") }
    }

    // ------------------------------------------------------------------ branches / network

    fun checkout(branch: String) = move("Switching to $branch") { git.checkout(it, branch); alsoInner(it) }
    fun openRemote(remoteBranch: String) = move("Opening ${remoteBranch.substringAfter('/')}") { git.openRemote(it, remoteBranch); alsoInner(it) }

    /** Joins [branch] into [into], or into the open branch. */
    fun bringIn(branch: String, into: String? = null) { if (canJoin()) move("Joining $branch") { p ->
        val here = into ?: _status.value?.branch.orEmpty()
        _message.value = when (val r = git.bringIn(p, branch, into, identity)) {
            PullResult.UpToDate -> "Everything on $branch is in $here already."
            is PullResult.FastForwarded, is PullResult.Merged -> "$branch is in $here now. You're on $here."
            is PullResult.Conflicts -> clash(r.paths.size)
        }
        if (git.operation(p) == null) alsoInner(p)
    } }
    /** Joining two branches makes a commit, and finding out in the middle that it can't leaves the project half joined. */
    private fun canJoin(): Boolean = (identity != null).also { if (!it) _message.value = "Set your name and email under Git access first. Joining their work with yours makes a commit that carries them." }
    private fun clash(n: Int) = "${if (n == 1) "1 file clashes" else "$n files clash"} with yours. Settle that below. Nothing is lost, and you can still go back."

    fun createBranch(name: String) = move("Creating $name") { git.createBranch(it, name.trim()) }
    /** Brings along what couldn't be before, or isn't at the version this project asks for. */
    fun getInner() = act("Getting what is missing") { p -> val left = git.innerFollow(p) { _progress.value = transferText(it) }; _message.value = if (left.isEmpty()) "Everything is here now." else notHere(left) }
    private fun notHere(left: Map<String, String>) = "${left.keys.joinToString()} couldn't be brought to the version this project asks for. ${left.values.first()}"
    /** After a pull or a switch, the projects inside this one go along. */
    private suspend fun alsoInner(p: String) { val left = git.innerFollow(p) { _progress.value = transferText(it) }; if (left.isNotEmpty()) _message.value = listOfNotNull(_message.value, notHere(left)).joinToString(" ") }
    fun fetch() = act("Fetching") { git.fetch(it) { e -> _progress.value = transferText(e) }; _message.value = "Fetched." }
    fun push() = act("Pushing") { git.push(it, onEvent = { e -> _progress.value = transferText(e) }); _message.value = "Pushed." }

    /** Says where a project started on this phone goes, and sends it there the first time. */
    fun sendTo(address: String) {
        val p = _selected.value ?: return
        act("Pushing") { path ->
            val url = address.trim()
            ProjectRegistry.checkAddress(url)
            // Kept only once it has worked, so an address with a slip in it can be typed again.
            git.firstPush(path, url) { e -> _progress.value = transferText(e) }
            p.copy(remoteUrl = url).let { registry.commit(it); if (_selected.value?.id == it.id) _selected.value = it }
            _message.value = "Pushed. From now on this project goes to $url."
        }
    }

    fun pull() {
        if (!canJoin()) return
        move("Pulling") { p ->
            _message.value = when (val r = git.pull(p, identity = identity, onEvent = { e -> _progress.value = transferText(e) })) {
                PullResult.UpToDate -> "Already up to date."
                is PullResult.FastForwarded -> "Up to date with the newest, ${r.head.take(10)}."
                is PullResult.Merged -> "Yours and theirs are joined, ${r.head.take(10)}. Push when you're ready."
                is PullResult.Conflicts -> clash(r.paths.size)
            }
            if (git.operation(p) == null) alsoInner(p)
        }
    }

    // ------------------------------------------------------------------ conflicts

    fun resolveFile(file: String, choice: ResolveChoice) = act("Resolving $file") { git.resolveFile(it, file, choice) }
    fun resolveRegions(file: String, choices: Map<Int, ResolveChoice>) = act("Resolving $file") { git.resolveRegions(it, file, choices) }

    /** For a file that was settled by hand, in the terminal for one. */
    fun keepAsItIs(file: String) = act("Resolving $file") { git.keepAsItIs(it, file) }

    fun continueMerge(message: String?) {
        act("Finishing") { _message.value = "Joined and committed, ${git.continueOperation(it, message, identity).take(10)}. Push when you're ready."; alsoInner(it) }
    }

    fun abortMerge(discardLocalChanges: Boolean) {
        act("Going back") { git.abortOperation(it, discardLocalChanges); _message.value = "Your files are back as they were." }
    }

    // ------------------------------------------------------------------ plumbing

    private fun act(label: String, body: suspend (path: String) -> Unit) {
        val p = _selected.value ?: return
        launch(label) { body(path(p)); refreshNow(p) }
    }

    private suspend fun refreshNow(p: ProjectRecord) {
        val s = git.status(path(p)); val b = git.branches(path(p)); val c = if (s.operation != null) git.conflicts(path(p)) else null
        // Another project may have been opened meanwhile, and what is shown is acted on.
        if (_selected.value?.id == p.id) { _status.value = s; _branches.value = b; _conflicts.value = c }
    }

    private fun launch(label: String, body: suspend () -> Unit) {
        if (_busy.value != null) { _message.value = "Wait for \"${_busy.value}\" to finish."; return }
        _busy.value = label; _message.value = null
        hold(true)
        job = scope.launch {
            try { body() }
            catch (c: CancellationException) {
                // It may have been stopped after the branch changed, and what is shown is acted on.
                withContext(kotlinx.coroutines.NonCancellable) { _selected.value?.let { runCatching { refreshNow(it) } } }
                _message.value = "Cancelled."; throw c
            }
            catch (t: Throwable) { _message.value = describe(t); _selected.value?.let { runCatching { refreshNow(it) } } }
            finally { _busy.value = null; _progress.value = null; hold(false) }
        }
    }

    fun cancel() { job?.cancel() }

    companion object {
        const val AGENT_HERE = "The agent is working here. Wait for it, or stop it under Agent first."
        /** A failure in plain words. Never includes URLs with userinfo, tokens or stack frames. */
        fun describe(t: Throwable): String = ProjectTrouble.of(t)

        fun transferText(e: TransferEvent): String = e.toString().substringBefore('(').ifBlank { "working" } + when (e) {
            is TransferEvent.Receiving -> " ${e.bytes / 1024} KB"
            else -> ""
        }
    }
}
