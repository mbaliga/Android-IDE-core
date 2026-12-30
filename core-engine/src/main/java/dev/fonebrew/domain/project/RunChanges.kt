package dev.fonebrew.domain.project

import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange

/**
 * What one run of the agent did to the files of a project: each file as the run found it and as it left it,
 * and what it committed. It is what the review shows and what putting back works from, so [saved] is told
 * of every change: Android may close the app at any moment, and the person still has to be able to look.
 */
class RunChanges(
    asFound: Map<String, String?> = emptyMap(),
    now: Map<String, String?> = emptyMap(),
    uncommitted: Collection<String> = emptyList(),
    commits: List<String> = emptyList(),
    lastTestPassed: Boolean? = null,
    unseen: Collection<String> = emptyList(),
    pulled: Boolean = false,
    private val saved: (RunChanges) -> Unit = {},
) {
    private val _asFound = LinkedHashMap(asFound)
    private val _now = LinkedHashMap(now)
    private val _uncommitted = LinkedHashSet(uncommitted)
    private val _commits = ArrayList(commits)

    private val _unseen = LinkedHashSet(unseen)

    /** Files a command changed that can't be shown or put back: pictures, and the like. */
    val unseen: Set<String> get() = _unseen

    /** Null stands for a file that wasn't there. */
    val asFound: Map<String, String?> get() = _asFound
    val now: Map<String, String?> get() = _now
    val uncommitted: Set<String> get() = _uncommitted
    val commits: List<String> get() = _commits

    /** Null until the tests have run; null again as soon as something changes after they did. */
    var lastTestPassed: Boolean? = lastTestPassed
        private set

    fun wrote(path: String, old: String?, new: String?) {
        if (path !in _asFound) _asFound[path] = old
        _now[path] = new; waiting(path); lastTestPassed = null
        saved(this)
    }

    /** A file the run made and took away again was never there as far as a commit goes, and asking for it would stop the commit. */
    private fun waiting(path: String) {
        if (_asFound[path] == null && _now[path] == null && _commits.isEmpty()) _uncommitted -= path else _uncommitted += path
    }

    /**
     * The same for what a command left behind. [mine] says that the run answers for it, as it does for its own
     * writes; what the tests write about themselves says nothing against the tests.
     */
    fun left(found: CommandTraces.Found, mine: Boolean) {
        if (found.changes.isEmpty() && found.unseen.isEmpty()) return
        for (c in found.changes) {
            if (c.path !in _asFound) _asFound[c.path] = c.old
            _now[c.path] = c.new
            if (mine) waiting(c.path)
        }
        _unseen += found.unseen
        if (mine) lastTestPassed = null
        saved(this)
    }

    /** Whether files came in from the Git host as well. They are other people's commits, not changes to go through here. */
    var pulled: Boolean = pulled
        private set

    fun broughtIn() { pulled = true; saved(this) }

    fun tested(passed: Boolean) { lastTestPassed = passed; saved(this) }

    /** What was waiting turned out to be nothing. */
    fun nothingLeft() { _uncommitted.clear(); saved(this) }

    fun committed(id: String) { _commits += id; _uncommitted.clear(); saved(this) }

    /** A file that came to be empty, or was, shows as one that isn't there: there is no line of it to show. */
    fun all(): ChangeSet = ChangeSet(_asFound.map { (p, old) -> FileChange(p, old.orEmpty(), _now[p].orEmpty()) })

    /**
     * Leaves only [kept] of what the run changed, and puts the rest back as the run found it. Commits stay,
     * because history is only added to; what is put back shows as a change waiting to be committed.
     */
    fun keep(kept: ChangeSet, applier: ProjectEditApplier): List<ProjectEditApplier.Result> {
        val want = kept.effective.associate { it.path to it.newText }
        val back = _asFound.keys.map { p -> FileChange(p, _now[p].orEmpty(), if (p in want) want.getValue(p) else _asFound[p].orEmpty(), leavesEmpty = p !in want && _asFound[p] == "") }
        return applier.apply(ChangeSet(back)).also { done ->
            for (r in done) if (r is ProjectEditApplier.Result.Applied) _now[r.path] = if (r.path in want) want.getValue(r.path).ifEmpty { null } else _asFound[r.path]
            saved(this)
        }
    }
}
