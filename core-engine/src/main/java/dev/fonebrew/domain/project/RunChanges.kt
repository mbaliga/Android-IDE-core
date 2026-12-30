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
    private val saved: (RunChanges) -> Unit = {},
) {
    private val _asFound = LinkedHashMap(asFound)
    private val _now = LinkedHashMap(now)
    private val _uncommitted = LinkedHashSet(uncommitted)
    private val _commits = ArrayList(commits)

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
        _now[path] = new; _uncommitted += path; lastTestPassed = null
        saved(this)
    }

    fun tested(passed: Boolean) { lastTestPassed = passed; saved(this) }

    fun committed(id: String) { _commits += id; _uncommitted.clear(); saved(this) }

    fun all(): ChangeSet = ChangeSet(_asFound.map { (p, old) -> FileChange(p, old.orEmpty(), _now[p].orEmpty()) })

    /**
     * Leaves only [kept] of what the run changed, and puts the rest back as the run found it. Commits stay,
     * because history is only added to; what is put back shows as a change waiting to be committed.
     */
    fun keep(kept: ChangeSet, applier: ProjectEditApplier): List<ProjectEditApplier.Result> {
        val want = kept.effective.associate { it.path to it.newText }
        val back = _asFound.keys.map { p -> FileChange(p, _now[p].orEmpty(), if (p in want) want.getValue(p) else _asFound[p].orEmpty()) }
        return applier.apply(ChangeSet(back)).also { done ->
            for (r in done) if (r is ProjectEditApplier.Result.Applied) _now[r.path] = (if (r.path in want) want.getValue(r.path) else _asFound[r.path])?.ifEmpty { null }
            saved(this)
        }
    }
}
