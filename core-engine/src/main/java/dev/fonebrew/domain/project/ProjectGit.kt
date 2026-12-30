package dev.fonebrew.domain.project

import dev.fonebrew.domain.gitcore.Change
import dev.fonebrew.domain.gitcore.CommitOptions
import dev.fonebrew.domain.gitcore.FileKind
import dev.fonebrew.domain.gitcore.FileMode
import dev.fonebrew.domain.gitcore.FileSystemPort
import dev.fonebrew.domain.gitcore.GitConfig
import dev.fonebrew.domain.gitcore.GitErrorKind
import dev.fonebrew.domain.gitcore.GitException
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.domain.gitcore.LogOptions
import dev.fonebrew.domain.gitcore.ObjectId
import dev.fonebrew.domain.gitcore.Repository
import dev.fonebrew.domain.gitcore.add
import dev.fonebrew.domain.gitcore.branches
import dev.fonebrew.domain.gitcore.checkout
import dev.fonebrew.domain.gitcore.checkoutNewBranch
import dev.fonebrew.domain.gitcore.client.CloneEvent
import dev.fonebrew.domain.gitcore.client.CloneOptions
import dev.fonebrew.domain.gitcore.client.FetchOptions
import dev.fonebrew.domain.gitcore.client.GitClient
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.GitFailure
import dev.fonebrew.domain.gitcore.client.PullOutcome
import dev.fonebrew.domain.gitcore.client.PushOptions
import dev.fonebrew.domain.gitcore.client.PushResult
import dev.fonebrew.domain.gitcore.client.PushSpec
import dev.fonebrew.domain.gitcore.client.TransferEvent
import dev.fonebrew.domain.gitcore.commit
import dev.fonebrew.domain.gitcore.currentBranch
import dev.fonebrew.domain.gitcore.flattenTree
import dev.fonebrew.domain.gitcore.IgnoreRules
import dev.fonebrew.domain.workspace.ignore.IgnoreMatcher
import dev.fonebrew.domain.workspace.ignore.RootIgnore
import dev.fonebrew.domain.gitcore.headCommitId
import dev.fonebrew.domain.gitcore.headTreeId
import dev.fonebrew.domain.gitcore.pathEntry
import dev.fonebrew.domain.gitcore.log
import dev.fonebrew.domain.gitcore.merge.AbortResult
import dev.fonebrew.domain.gitcore.merge.ConflictFile
import dev.fonebrew.domain.gitcore.merge.ConflictSession
import dev.fonebrew.domain.gitcore.merge.ContinueOptions
import dev.fonebrew.domain.gitcore.merge.MergeOptions
import dev.fonebrew.domain.gitcore.merge.MergeOutcome
import dev.fonebrew.domain.gitcore.merge.OperationKind
import dev.fonebrew.domain.gitcore.merge.RegionView
import dev.fonebrew.domain.gitcore.merge.WholeFile
import dev.fonebrew.domain.gitcore.merge.abortMerge
import dev.fonebrew.domain.gitcore.merge.continueMerge
import dev.fonebrew.domain.gitcore.merge.merge
import dev.fonebrew.domain.gitcore.merge.mergeState
import dev.fonebrew.domain.gitcore.readIndex
import dev.fonebrew.domain.gitcore.restoreStaged
import dev.fonebrew.domain.gitcore.restoreWorktree
import dev.fonebrew.domain.gitcore.status
import dev.fonebrew.domain.gitcore.textmerge.Choice
import dev.fonebrew.domain.gitcore.textmerge.MarkerStyle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The one door every project Git operation goes through — the Develop UI, the agent's Git tools and
 * the tests all call these methods, so a human and an agent get identical guards and results.
 *
 * It is composition over the clean-room engine ([GitClient] for the network, `Repository.*` for the
 * local work); it owns no state of its own. Everything a user would lose a session over lives in
 * `.git` (the merge/rebase state files and the engine's journal), so an unfinished merge is simply
 * *found again* by [operation] after the process was killed — nothing here is held in memory.
 *
 * Nested repositories: a submodule is checked out as its own ordinary repository at `<path>/.git`
 * (the engine intentionally refuses `.git` *files*). Plain `git` still reads that layout.
 */
class ProjectGit(
    private val client: GitClient,
    private val fs: FileSystemPort = JvmFileSystem(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
    private val tzMinutes: () -> Int = { java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000 },
) {
    /** What the project's own .gitignore files leave out, so that what a build or an install puts there is neither listed nor committed. */
    private fun ignored(path: String): IgnoreRules {
        fun text(rel: String): String? = "$path/$rel".let { f ->
            val s = fs.stat(f)
            // A link could lead to a file outside the project.
            if (s?.kind != FileKind.FILE || s.size > RootIgnore.MAX_IGNORE_BYTES) null
            else runCatching { fs.readBytes(f, RootIgnore.MAX_IGNORE_BYTES).toString(Charsets.UTF_8) }.getOrNull()
        }
        val rules = IgnoreMatcher({ dir -> text(if (dir.isEmpty()) ".gitignore" else "$dir/.gitignore") }, userExcludes = text(".git/info/exclude")?.split('\n').orEmpty())
        return IgnoreRules { p, isDir -> rules.isIgnored(p, isDir) }
    }

    private fun open(path: String): Repository = Repository.open(fs, path, ignore = ignored(path), clock = clock, tzMinutes = tzMinutes())

    private suspend fun <T> repo(path: String, body: (Repository) -> T): T = withContext(io) { open(path).use(body) }

    // ------------------------------------------------------------------ clone

    /**
     * Clones [url] into [directory] (which must not exist), then — when [recurseSubmodules] — checks
     * every submodule out at the commit the parent PINS, recursively. Cancelling removes everything
     * the clone wrote (the engine stages it in a sibling directory).
     */
    fun clone(url: String, directory: String, options: CloneOptions = CloneOptions(), recurseSubmodules: Boolean = true): Flow<ProjectEvent> = flow {
        var done = false
        client.clone(url, directory, options).collect { ev ->
            when (ev) {
                is CloneEvent.Progress -> emit(ProjectEvent.Transfer(ev.event))
                is CloneEvent.Done -> done = true
            }
        }
        check(done)
        // What the project itself holds is here now. A part of it that can't be reached is said, and doesn't take the rest away.
        if (recurseSubmodules) try {
            updateSubmodules(directory, url).collect { emit(it) }
        } catch (e: GitException) { emit(ProjectEvent.PartMissing(null, e.message.orEmpty())) }
        emit(ProjectEvent.Done)
    }.flowOn(io)

    // ------------------------------------------------------------------ init

    /** Turns an existing directory into a repository with one initial commit of everything in it (used for fixture/starter projects). */
    suspend fun initWithCommit(path: String, message: String, identity: Identity, branch: String = "main"): String = withContext(io) {
        Repository.init(fs, path, initialBranch = branch, ignore = ignored(path), clock = clock, tzMinutes = tzMinutes()).use { r ->
            r.add(listOf("."))
            r.commit(CommitOptions(message = message, author = identity, committer = identity)).hex
        }
    }

    // ------------------------------------------------------------------ status

    suspend fun status(path: String): ProjectStatus = repo(path) { r ->
        val st = r.status(includeUntracked = true)
        val branch = r.currentBranch()
        val head = r.headCommitId()
        var ahead = 0; var behind = 0; var upstream: String? = null; var notThere = false
        if (branch != null && head != null) {
            val remote = r.config.branchRemote(branch)
            val merge = r.config.branchMerge(branch)
            if (remote != null && merge != null) {
                val ref = "refs/remotes/$remote/${merge.removePrefix("refs/heads/")}"
                val up = r.refs.resolve(ref)
                if (up != null) {
                    upstream = "$remote/${merge.removePrefix("refs/heads/")}"
                    ahead = r.log(listOf(head), LogOptions(limit = 10_000, hide = listOf(up))).size
                    behind = r.log(listOf(up), LogOptions(limit = 10_000, hide = listOf(head))).size
                } else notThere = true
            }
        }
        val op = operationOf(r)
        // Whole projects that lie here and belong to no commit, as one does that another branch brought. Nothing to commit, but not nothing.
        val strays = st.entries.filter { it.unstaged == Change.UNTRACKED && it.path.endsWith("/") }.map { it.path.removeSuffix("/") }.filter { isHere("$path/$it") }.toSet()
        ProjectStatus(
            branch = branch,
            head = head?.hex,
            upstream = upstream,
            ahead = ahead,
            behind = behind,
            inner = innerOf(path) + strays.map { InnerProject(it, atItsVersion = true, edited = ownWork("$path/$it", at = false)) },
            files = st.entries.filter { it.unstaged != Change.IGNORED && it.path.removeSuffix("/") !in strays }
                .map { FileState(it.path, it.staged, it.unstaged) },
            operation = op,
            notThere = notThere,
        )
    }

    /** The unfinished merge/cherry-pick (survives process death: it is read back from `.git`), or null. */
    suspend fun operation(path: String): PendingOperation? = repo(path) { operationOf(it) }

    private fun operationOf(r: Repository): PendingOperation? = r.mergeState()?.let {
        PendingOperation(it.kind, it.other?.hex, it.message.lines().filter { l -> !l.startsWith("#") }.joinToString("\n").trim(), it.unresolved, it.ready)
    }

    // ------------------------------------------------------------------ index / commit

    /** Gives back those that the project's `.gitignore` keeps out. */
    suspend fun stage(path: String, paths: List<String>): List<String> = repo(path) { it.add(paths).skippedIgnored }

    suspend fun unstage(path: String, paths: List<String>) { repo(path) { it.restoreStaged(paths) } }

    /** Throws away uncommitted edits to [paths]. Callers must have asked the user first. */
    suspend fun discard(path: String, paths: List<String>) { repo(path) { it.restoreWorktree(paths, discardLocalChanges = true) } }

    suspend fun commit(path: String, message: String, identity: Identity?, amend: Boolean = false): String =
        repo(path) { it.commit(CommitOptions(message = message, author = identity, committer = identity, amend = amend)).hex }

    // ------------------------------------------------------------------ branches

    /**
     * What has changed in [file]: from the last commit to what is put up for the next one ([staged]), or from
     * that to the file as it is, which is what discarding would take away.
     */
    suspend fun changeOf(path: String, file: String, staged: Boolean): SeenChange = repo(path) { r ->
        fun blob(id: dev.fonebrew.domain.gitcore.ObjectId?) = id?.let { (r.db.read(it) as? dev.fonebrew.domain.gitcore.Blob)?.data }
        val put = r.readIndex().stage0()[file]
        val was = if (staged) blob(r.headTreeId()?.let { r.pathEntry(it, file) }?.id) else blob(put?.id)
        val now = if (staged) blob(put?.id) else java.io.File(path, file).let { f ->
            when {
                f.isDirectory -> return@repo SeenChange.NoLines("This is a folder with a project of its own in it.")
                !f.isFile -> null
                f.length() > MOST_SHOWN -> return@repo SeenChange.NoLines("It is too big to show line by line.")
                else -> f.readBytes()
            }
        }
        SeenChange.of(file, was, now)
    }

    /** [file] as the last commit has it, or null when it isn't in there. */
    suspend fun atHead(path: String, file: String): ByteArray? = repo(path) { r ->
        r.headTreeId()?.let { r.pathEntry(it, file) }?.let { e -> (r.db.read(e.id) as? dev.fonebrew.domain.gitcore.Blob)?.data }
    }

    /** The checked-out branch's history, newest first; empty when nothing has been committed yet. */
    suspend fun log(path: String, limit: Int = 100): List<CommitLine> = repo(path) { r ->
        if (r.refs.resolve("HEAD") == null) return@repo emptyList()
        r.log("HEAD", LogOptions(limit = limit)).map(::lineOf)
    }

    private fun lineOf(e: dev.fonebrew.domain.gitcore.LogEntry) = CommitLine(
        id = e.id.hex,
        subject = e.commit.message.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "No message",
        author = e.commit.author.name,
        atMs = e.commit.author.epochSeconds * 1000,
        isMerge = e.commit.parents.size > 1,
    )

    /** An address someone put a password in is shown without it. */
    private fun withoutSecret(url: String): String = url.replace(Regex("^(https?://)[^/@]*@"), "$1")

    /** Where the project goes when it is pushed, or null while it only lives here. */
    suspend fun address(path: String, remote: String = "origin"): String? = repo(path) { it.config.remoteUrl(remote) }

    /** What a push of the current branch would send, and where to. */
    suspend fun outgoing(path: String, remote: String = "origin", limit: Int = 20): Outgoing = repo(path) { r ->
        val branch = r.currentBranch() ?: throw GitException(GitErrorKind.INVALID_ARGUMENT, "HEAD is detached; check out a branch to push")
        val address = r.config.remoteUrl(remote) ?: throw GitException(GitErrorKind.INVALID_ARGUMENT, "this project has no address to push to yet")
        val head = r.headCommitId()
        val there = r.refs.resolve("refs/remotes/$remote/$branch")
        // A branch the host doesn't have yet brings everything the host has on no other branch.
        val known = there?.let(::listOf) ?: r.refs.list("refs/remotes/$remote/").keys.filterNot { it.endsWith("/HEAD") }.mapNotNull(r.refs::resolve)
        val all = if (head == null) emptyList() else r.log(listOf(head), LogOptions(limit = 1_000, hide = known))
        Outgoing(withoutSecret(address), branch, isNew = there == null, commits = all.take(limit).map(::lineOf), total = all.size)
    }

    suspend fun branches(path: String): BranchList = repo(path) { r ->
        val local = r.branches().keys.sorted()
        val remote = r.refs.list("refs/remotes/").keys.map { it.removePrefix("refs/remotes/") }.filter { !it.endsWith("/HEAD") }.sorted()
        BranchList(r.currentBranch(), local, remote)
    }

    /** Switches branch. Refuses (typed, nothing changed) when local edits would be overwritten. */
    suspend fun checkout(path: String, branch: String) { repo(path) { it.checkout(branch) } }

    /** Creates [name] at [startPoint] and switches to it. */
    suspend fun createBranch(path: String, name: String, startPoint: String = "HEAD") { repo(path) { it.checkoutNewBranch(name, startPoint) } }

    // ------------------------------------------------------------------ network

    suspend fun fetch(path: String, remote: String = "origin", onEvent: (TransferEvent) -> Unit = {}) {
        client.fetch(path, remote, FetchOptions(), onEvent)
    }

    /**
     * Fetch, then bring the current branch up to its upstream. Never loses work: a fast-forward is
     * guarded by the engine, and a *diverged* branch is merged — a clean merge makes a merge commit,
     * a conflicting one leaves a resumable conflict state on disk ([PullResult.Conflicts]).
     */
    suspend fun pull(path: String, remote: String = "origin", identity: Identity? = null, onEvent: (TransferEvent) -> Unit = {}): PullResult =
        when (val o = client.pull(path, remote, onEvent)) {
            PullOutcome.UpToDate -> PullResult.UpToDate
            is PullOutcome.FastForwarded -> PullResult.FastForwarded(o.to.hex)
            is PullOutcome.NeedsMerge -> repo(path) { r ->
                val branch = r.currentBranch() ?: throw GitException(GitErrorKind.INVALID_ARGUMENT, "HEAD is detached")
                val upRemote = r.config.branchRemote(branch) ?: remote
                val mergeRef = (r.config.branchMerge(branch) ?: "refs/heads/$branch").removePrefix("refs/heads/")
                join(r, "refs/remotes/$upRemote/$mergeRef", "Merge branch '$mergeRef' of $upRemote into $branch", identity)
            }
        }

    private fun join(r: Repository, target: String, subject: String, identity: Identity?): PullResult =
        when (val m = r.merge(target, MergeOptions(message = subject, identity = identity, style = MarkerStyle.DIFF3))) {
            is MergeOutcome.Clean -> PullResult.Merged(m.commit?.hex ?: r.headCommitId()!!.hex)
            is MergeOutcome.Conflicted -> PullResult.Conflicts(m.conflicts.map { it.path }.distinct().sorted())
            is MergeOutcome.FastForward -> PullResult.FastForwarded(m.head.hex)
            else -> PullResult.UpToDate
        }

    /**
     * Joins [branch] into [into], or into the branch that is open. It goes to [into] first, which refuses with
     * nothing changed when that would overwrite something. A clash is left to settle the way one from a pull is.
     */
    suspend fun bringIn(path: String, branch: String, into: String? = null, identity: Identity? = null): PullResult = repo(path) { r ->
        if (into != null && r.currentBranch() != into) r.checkout(into)
        val here = r.currentBranch() ?: throw GitException(GitErrorKind.INVALID_ARGUMENT, "HEAD is detached")
        join(r, "refs/heads/$branch", "Merge branch '$branch' into $here", identity)
    }

    /** Opens a branch of the Git host, such as `origin/feature`, as one of the same name here that goes on following it. */
    suspend fun openRemote(path: String, remoteBranch: String) {
        repo(path) { r ->
            val remote = remoteBranch.substringBefore('/'); val name = remoteBranch.substringAfter('/')
            r.checkoutNewBranch(name, "refs/remotes/$remoteBranch")
            r.config.set("branch", name, "remote", remote)
            r.config.set("branch", name, "merge", "refs/heads/$name")
            r.saveConfig()
        }
    }

    /** Pushes a project that was started here to [url] for the first time, and has it go there from now on. When that fails, what was set before stays. */
    suspend fun firstPush(path: String, url: String, onEvent: (TransferEvent) -> Unit = {}): PushResult {
        fun put(to: String?) {
            if (client.remotes(path).any { it.name == ORIGIN }) client.removeRemote(path, ORIGIN)
            if (to != null) client.addRemote(path, ORIGIN, to)
        }
        val before = withContext(io) { client.remotes(path).firstOrNull { it.name == ORIGIN }?.url }
        return try { withContext(io) { put(url) }; push(path, ORIGIN, onEvent = onEvent) } catch (e: Throwable) {
            withContext(NonCancellable + io) { runCatching { put(before) } }
            // "Get those first" is no help: they are another project's, and one that goes nowhere yet has nothing to get them with.
            throw ((e as? GitClientException)?.failure as? GitFailure.NonFastForward)?.let { GitClientException(GitFailure.NotEmpty(it.ref), e) } ?: e
        }
    }

    /** Pushes [branch] (default: the current one) to [remote], setting upstream tracking when it has none. */
    suspend fun push(path: String, remote: String = "origin", branch: String? = null, force: Boolean = false, onEvent: (TransferEvent) -> Unit = {}): PushResult {
        val b = branch ?: repo(path) { it.currentBranch() } ?: throw GitException(GitErrorKind.INVALID_ARGUMENT, "HEAD is detached; check out a branch to push")
        val res = client.push(path, remote, listOf(PushSpec.branch(b)), PushOptions(), onEvent).requireOk()
        repo(path) { r ->
            if (r.config.branchRemote(b) == null) {
                r.config.set("branch", b, "remote", remote)
                r.config.set("branch", b, "merge", "refs/heads/$b")
                r.saveConfig()
            }
        }
        return res
    }

    // ------------------------------------------------------------------ conflicts

    /** A snapshot of every conflicted file, and each region's ours/theirs/base text. */
    suspend fun conflicts(path: String): ConflictSnapshot? = repo(path) { r ->
        if (r.mergeState() == null && r.readIndex().conflictedPaths().isEmpty()) return@repo null
        val s = ConflictSession.open(r)
        ConflictSnapshot(s.files.map { f ->
            ConflictFileView(f, if (f.textual) s.regions(f.path) else emptyList())
        })
    }

    /**
     * Takes the same [choice] for every place in [file] that clashes, writes the file and stages it. What both sides
     * changed elsewhere in it stays. One that has no such places, as it isn't text or one side deleted it, is taken whole.
     */
    suspend fun resolveFile(path: String, file: String, choice: ResolveChoice) {
        repo(path) { r ->
            val s = ConflictSession.open(r)
            val inPlaces = s.files.firstOrNull { it.path == file }?.textual == true && s.regions(file).isNotEmpty()
            if (inPlaces && choice != ResolveChoice.BOTH) {
                s.chooseAll(file, if (choice == ResolveChoice.OURS) Choice.Ours else if (choice == ResolveChoice.THEIRS) Choice.Theirs else Choice.Base)
                s.markResolved(file)
            } else when (choice) {
                ResolveChoice.OURS -> s.resolveWith(file, WholeFile.OURS)
                ResolveChoice.THEIRS -> s.resolveWith(file, WholeFile.THEIRS)
                ResolveChoice.BASE -> s.resolveWith(file, WholeFile.BASE)
                ResolveChoice.BOTH -> { s.chooseAll(file, Choice.Both(oursFirst = true)); s.markResolved(file) }
            }
        }
    }

    /** Per-region resolution: [choices] maps region index → choice for the whole file; every region must be covered. */
    suspend fun resolveRegions(path: String, file: String, choices: Map<Int, ResolveChoice>) {
        repo(path) { r ->
            val s = ConflictSession.open(r)
            for ((region, c) in choices) s.choose(file, region, when (c) {
                ResolveChoice.OURS -> Choice.Ours
                ResolveChoice.THEIRS -> Choice.Theirs
                ResolveChoice.BASE -> Choice.Base
                ResolveChoice.BOTH -> Choice.Both(oursFirst = true)
            })
            s.markResolved(file)
        }
    }

    /** Takes [file] as it is on the phone now, for one that was settled by hand. Refuses while a place in it is still marked as clashing. */
    suspend fun keepAsItIs(path: String, file: String) { repo(path) { ConflictSession.open(it).markResolved(file) } }

    /** Finishes the merge once every conflict is resolved and staged. Returns the new commit id. */
    suspend fun continueOperation(path: String, message: String? = null, identity: Identity? = null): String =
        repo(path) { it.continueMerge(ContinueOptions(message = message, identity = identity)).hex }

    /** Abandons the merge; refuses (typed) if it would destroy edits made since, unless [discardLocalChanges]. */
    suspend fun abortOperation(path: String, discardLocalChanges: Boolean = false): AbortResult =
        repo(path) { it.abortMerge(discardLocalChanges) }

    // ------------------------------------------------------------------ submodules

    /**
     * Brings every submodule recorded in HEAD's tree to its PINNED commit, recursively. A missing
     * one is cloned from the URL in `.gitmodules` (a relative `../x` URL resolves against
     * [parentUrl]); an existing one is fetched if it lacks the pinned commit. The pinned commit —
     * never the branch tip — is what ends up checked out (detached), exactly like `git submodule update`.
     */
    fun updateSubmodules(path: String, parentUrl: String?, depth: Int = 0): Flow<ProjectEvent> = flow {
        if (depth > MAX_SUBMODULE_DEPTH) throw GitException(GitErrorKind.INVALID_ARGUMENT, "submodules nested deeper than $MAX_SUBMODULE_DEPTH")
        val subs = withContext(io) { pinnedSubmodules(path) }
        for (sm in subs) {
            val target = "$path/${sm.path}"
            if (withContext(io) { isAt(target, sm.commit) }) { updateSubmodules(target, resolveSubmoduleUrl(sm.url, parentUrl), depth + 1).collect { emit(it) }; continue }
            val why = try {
                val present = withContext(io) { isHere(target) }
                // Moving it on would take its own changes along, or lose them.
                if (present && withContext(io) { open(target).use { edited(it) || committed(it) } }) "It has changes of its own, so it stays at the version it is at."
                else {
                    emit(ProjectEvent.Submodule(sm.path, "checking out ${sm.commit.take(10)}"))
                    val url = resolveSubmoduleUrl(sm.url, parentUrl)
                    if (!present) {
                        withContext(io) { fs.stat(target)?.let { if (fs.list(target).isEmpty()) fs.delete(target) } }
                        client.clone(url, target, CloneOptions()).collect { ev -> if (ev is CloneEvent.Progress) emit(ProjectEvent.Transfer(ev.event)) }
                    }
                    if (!withContext(io) { hasObject(target, sm.commit) }) client.fetch(target, "origin", FetchOptions()) { }
                    withContext(io) {
                        open(target).use { r ->
                            if (!hasObjectIn(r, sm.commit)) throw GitException(GitErrorKind.NOT_FOUND, "Its Git host no longer has the version this project asks for, ${sm.commit.take(10)}.")
                            r.checkout(sm.commit, force = false)
                        }
                    }
                    emit(ProjectEvent.Submodule(sm.path, "at ${sm.commit.take(10)}"))
                    updateSubmodules(target, url, depth + 1).collect { emit(it) }
                    null
                }
            } catch (e: GitException) { e.message.orEmpty()
            } catch (e: GitClientException) { e.failure.explanation
            } finally {
                // Its empty folder is what Git has for one that isn't here. With none, it looks as if somebody deleted it.
                withContext(kotlinx.coroutines.NonCancellable + io) { if (fs.stat(target) == null) fs.mkdirs(target) }
            }
            if (why != null) emit(ProjectEvent.PartMissing(sm.path, why))
        }
    }.flowOn(io)

    /** After a pull or another branch: brings the projects inside this one to the version it asks for now. Gives back those that couldn't be, and why. */
    suspend fun innerFollow(path: String, onTransfer: (TransferEvent) -> Unit = {}): Map<String, String> {
        if (withContext(io) { fs.stat("$path/.gitmodules") } == null) return emptyMap()
        val left = LinkedHashMap<String, String>()
        try {
            bringing.withLock {
                updateSubmodules(path, repo(path) { it.config.remoteUrl("origin") }).collect { ev ->
                    if (ev is ProjectEvent.PartMissing) left[ev.path.orEmpty()] = ev.why
                    if (ev is ProjectEvent.Transfer) onTransfer(ev.event)
                }
            }
        } catch (e: GitException) { left[".gitmodules"] = e.message.orEmpty() }
        return left
    }

    /** Held while projects inside another are brought in: what is being cloned right now is nothing left over. */
    private val bringing = Mutex()

    /**
     * Takes away what Android cut off when it closed the app in the middle of [innerFollow], and says whether there was any:
     * folders of the name the Git client gives one while it clones, beside the place of a project this one asks for, and nothing else.
     */
    suspend fun clearHalfMade(path: String): Boolean {
        if (!bringing.tryLock()) return false
        return try { withContext(io) { halfMade(path).onEach(fs::deleteRecursively).isNotEmpty() } } finally { bringing.unlock() }
    }

    private fun halfMade(path: String, depth: Int = 0): List<String> {
        if (depth > MAX_SUBMODULE_DEPTH || fs.stat("$path/.gitmodules") == null) return emptyList()
        val index = open(path).use { it.readIndex() }
        return try { pinnedSubmodules(path) } catch (_: GitException) { emptyList() }.flatMap { sm ->
            val folders = sm.path.split('/').dropLast(1)
            // Behind a link lies something that isn't this project's.
            if (folders.indices.any { i -> fs.stat("$path/" + folders.take(i + 1).joinToString("/"))?.kind != FileKind.DIRECTORY }) return@flatMap emptyList()
            val beside = (listOf(path) + folders).joinToString("/")
            val begins = sm.path.substringAfterLast('/') + GitClient.HALF_MADE
            fs.list(beside).filter { it.startsWith(begins) && NUMBER.matches(it.substring(begins.length)) }.map { "$beside/$it" }
                .filter { half -> fs.stat(half)?.kind == FileKind.DIRECTORY && half.removePrefix("$path/").let { !index.contains(it) && index.pathsUnder(it).isEmpty() } } +
                if (isHere("$path/${sm.path}")) halfMade("$path/${sm.path}", depth + 1) else emptyList()
        }
    }

    private fun isHere(target: String) = fs.stat("$target/.git")?.kind == FileKind.DIRECTORY

    private fun isAt(target: String, commit: String) = isHere(target) && try { open(target).use { it.headCommitId()?.hex == commit } } catch (_: GitException) { false }
    private fun edited(r: Repository) = r.status(includeUntracked = true).entries.any { it.staged != null || it.unstaged != null && it.unstaged != Change.IGNORED }

    /** Whether it stands on commits that its Git host doesn't have, as far as is known here. */
    private fun committed(r: Repository): Boolean {
        val there = (r.refs.list("refs/remotes/").keys + r.refs.list("refs/tags/").keys).filterNot { it.endsWith("/HEAD") }.mapNotNull(r.refs::resolve)
        return r.headCommitId()?.let { r.log(listOf(it), LogOptions(limit = 1, hide = there)).isNotEmpty() } == true
    }

    /** How the projects inside this one stand. One that can't be read counts as not here. */
    private fun innerOf(path: String): List<InnerProject> {
        if (fs.stat("$path/.gitmodules") == null) return emptyList()
        return try { pinnedSubmodules(path) } catch (_: GitException) { emptyList() }.map { sm ->
            val target = "$path/${sm.path}"
            val at = isAt(target, sm.commit)
            InnerProject(sm.path, at, edited = ownWork(target, at))
        }
    }
    private fun ownWork(target: String, at: Boolean) = isHere(target) && try { open(target).use { edited(it) || !at && committed(it) } } catch (_: GitException) { false }

    /** The submodules recorded in HEAD: a gitlink entry in the tree joined with its `.gitmodules` url. */
    fun pinnedSubmodules(path: String): List<PinnedSubmodule> = open(path).use { r ->
        val head = r.headCommitId() ?: return emptyList()
        val flat = r.db.flattenTree(r.db.readCommit(head).tree)
        val links = flat.filter { FileMode.isGitlink(it.value.mode) }
        if (links.isEmpty()) return emptyList()
        val gm = flat[".gitmodules"] ?: throw GitException(GitErrorKind.NOT_FOUND, "the repository has submodules but no .gitmodules")
        val cfg = GitConfig.parseText(String(r.db.readRaw(gm.id)?.data ?: ByteArray(0), Charsets.UTF_8))
        val byPath = HashMap<String, String>()
        for (name in submoduleNames(cfg)) {
            val p = cfg.get("submodule", name, "path") ?: continue
            val u = cfg.get("submodule", name, "url") ?: continue
            byPath[p] = u
        }
        links.keys.sorted().map { p ->
            PinnedSubmodule(p, byPath[p] ?: throw GitException(GitErrorKind.NOT_FOUND, "submodule '$p' has no url in .gitmodules"), links.getValue(p).id.hex)
        }
    }

    private fun submoduleNames(cfg: GitConfig): List<String> =
        Regex("""^\s*\[submodule\s+"((?:[^"\\]|\\.)*)"\s*]""", RegexOption.MULTILINE).findAll(cfg.toText()).map { it.groupValues[1].replace("\\\"", "\"") }.distinct().toList()

    private fun hasObject(path: String, hex: String): Boolean = try { open(path).use { hasObjectIn(it, hex) } } catch (_: GitException) { false }

    private fun hasObjectIn(r: Repository, hex: String): Boolean {
        val id = ObjectId.fromHexOrNull(hex, r.algorithm) ?: return false
        return r.db.peek(id) != null
    }

    companion object {
        private const val ORIGIN = "origin"
        const val MAX_SUBMODULE_DEPTH = 4
        private val NUMBER = Regex("[0-9a-f]+")
        /** Beyond this a change isn't read by eye on a phone, and comparing it would hold everything up. */
        const val MOST_SHOWN = 1_000_000

        /**
         * `.gitmodules` URL → clone URL. Absolute http(s)/ssh URLs pass through; `./x` and `../x`
         * resolve against the parent's own URL (git's rule). Anything else (a local path, `git://`,
         * `file://`) is refused by the engine's URL parser at clone time.
         */
        fun resolveSubmoduleUrl(url: String, parent: String?): String {
            if (!(url.startsWith("./") || url.startsWith("../"))) return url
            val base = parent ?: throw GitException(GitErrorKind.INVALID_ARGUMENT, "relative submodule url '$url' needs the parent repository's url")
            var b = base.trimEnd('/').removeSuffix(".git")
            var rel = url
            while (true) {
                when {
                    rel.startsWith("./") -> rel = rel.removePrefix("./")
                    rel.startsWith("../") -> { rel = rel.removePrefix("../"); b = if ('/' in b) b.substringBeforeLast('/') else b.substringBeforeLast(':') }
                    else -> break
                }
            }
            // you@host:folder, gone up to the host itself
            return if ("://" !in b && ':' !in b && '@' in b) "$b:$rel" else "$b/$rel"
        }
    }
}

sealed interface ProjectEvent {
    data class Transfer(val event: TransferEvent) : ProjectEvent
    data class Submodule(val path: String, val note: String) : ProjectEvent
    /** A project inside this one couldn't be brought along. The rest is here. */
    data class PartMissing(val path: String?, val why: String) : ProjectEvent
    object Done : ProjectEvent
}

/** A change to a file, to be read before it is committed or dropped. */
sealed interface SeenChange {
    data class Lines(val change: dev.fonebrew.domain.diff.FileChange) : SeenChange
    /** [why] there are none to show, in a sentence. */
    data class NoLines(val why: String) : SeenChange

    companion object {
        /** Null for a side on which the file isn't there. */
        fun of(file: String, was: ByteArray?, now: ByteArray?): SeenChange {
            val sides = listOfNotNull(was, now)
            if (sides.any { it.size > ProjectGit.MOST_SHOWN }) return NoLines("It is too big to show line by line.")
            // The same sign Git goes by: words have no zero in them.
            if (sides.any { b -> (0 until minOf(b.size, 8_000)).any { b[it] == 0.toByte() } }) return NoLines("It isn't text, so there are no lines to show.")
            val change = dev.fonebrew.domain.diff.FileChange(file, was?.decodeToString().orEmpty(), now?.decodeToString().orEmpty())
            return when {
                !change.isNoop -> Lines(change)
                was == null && now != null -> NoLines("It is a new file with nothing in it.")
                was != null && now == null -> NoLines("It was empty, and it is deleted.")
                else -> NoLines("The words in it are the same. Only how the file is marked has changed.")
            }
        }
    }
}

data class FileState(val path: String, val staged: Change?, val unstaged: Change?)

data class PendingOperation(val kind: OperationKind, val other: String?, val message: String, val unresolved: List<String>, val ready: Boolean)

data class ProjectStatus(
    val branch: String?,
    val head: String?,
    val upstream: String?,
    val ahead: Int,
    val behind: Int,
    val files: List<FileState>,
    val operation: PendingOperation?,
    val inner: List<InnerProject> = emptyList(),
    /** This branch belongs to one at the Git host that isn't there: deleted after it was merged, say. */
    val notThere: Boolean = false,
) {
    val isClean: Boolean get() = files.none { it.staged != null || (it.unstaged != null && it.unstaged != Change.UNTRACKED) }
}

/** A project of its own inside another one, which Git calls a submodule. Its files are not in the outer one's commits. */
data class InnerProject(val path: String, val atItsVersion: Boolean, val edited: Boolean)

/** What a push would send: [total] commits, the newest of them in [commits]. */
data class Outgoing(val address: String, val branch: String, val isNew: Boolean, val commits: List<CommitLine>, val total: Int) {
    fun inFull(): String = buildString {
        append("To ").append(address).append("\nbranch ").append(branch).append("\n\n")
        append(if (total == 0) "No new commits" else if (total == 1) "1 commit" else "$total commits")
        for (c in commits) append('\n').append(c.id.take(8)).append("  ").append(c.subject)
        if (total > commits.size) append("\nand ${total - commits.size} more")
    }
}

/** One commit as a list shows it. */
data class CommitLine(val id: String, val subject: String, val author: String, val atMs: Long, val isMerge: Boolean)

data class BranchList(val current: String?, val local: List<String>, val remote: List<String>)

sealed interface PullResult {
    object UpToDate : PullResult
    data class FastForwarded(val head: String) : PullResult
    data class Merged(val head: String) : PullResult
    data class Conflicts(val paths: List<String>) : PullResult
}

enum class ResolveChoice { OURS, THEIRS, BASE, BOTH }

class ConflictFileView(val file: ConflictFile, val regions: List<RegionView>)
class ConflictSnapshot(val files: List<ConflictFileView>)

data class PinnedSubmodule(val path: String, val url: String, val commit: String)
