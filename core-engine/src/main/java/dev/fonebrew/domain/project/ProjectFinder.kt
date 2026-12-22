package dev.fonebrew.domain.project

import dev.fonebrew.domain.workspace.fuzzy.Frecency
import dev.fonebrew.domain.workspace.fuzzy.QuickOpenHit
import dev.fonebrew.domain.workspace.fuzzy.QuickOpenIndex
import dev.fonebrew.domain.workspace.grep.SearchEvent
import dev.fonebrew.domain.workspace.grep.SearchInFiles
import dev.fonebrew.domain.workspace.grep.SearchMatch
import dev.fonebrew.domain.workspace.grep.SearchOutcome
import dev.fonebrew.domain.workspace.grep.SearchRequest
import dev.fonebrew.domain.workspace.ignore.RootIgnore
import dev.fonebrew.domain.workspace.roots.Workspace
import dev.fonebrew.domain.workspace.roots.WorkspaceEdit
import dev.fonebrew.domain.workspace.tree.FileWalker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import java.io.File
import java.nio.file.Path

/** The lines in one file that hold the words. */
data class FoundIn(val path: String, val matches: List<SearchMatch>, val more: Boolean)

/** What a search has turned up so far. [cut] says why it stopped early, in words, or null when it saw everything. */
data class FindProgress(val files: List<FoundIn>, val done: Boolean, val cut: String? = null)

/**
 * Finds a file by a few letters of its name, or a line by the words in it, inside one project. Build
 * output and whatever `.gitignore` names are left out. Reads only; nothing here changes a file.
 */
class ProjectFinder(dir: File) {
    private val workspace = Workspace()
    private val root = (workspace.addRoot("project", dir) as? WorkspaceEdit.Ok)?.root
    private val index = QuickOpenIndex(maxFiles = 100_000)
    private val opened = Frecency()

    /** Lists the project again. Call off the main thread. False when the folder can't be read. */
    fun refresh(): Boolean {
        val r = root ?: return false
        index.rebuild(FileWalker(Path.of(r.path), RootIgnore.matcherFor(r), maxFiles = 100_000).files().map { it.rel }.toList())
        return true
    }

    fun opened(path: String, now: Long) = opened.visit(path, now)

    /** By name, best first; with nothing typed, the files opened most here lately. */
    fun byName(typed: String, now: Long, most: Int = 8): List<QuickOpenHit> = index.query(typed.trim(), most, now, opened)

    /** By what is written in them, growing as files are read. */
    fun byWords(typed: String): Flow<FindProgress> {
        val words = typed.trim()
        if (root == null || words.length < 2) return emptyFlow()
        return flow {
            val found = ArrayList<FoundIn>()
            SearchInFiles(workspace).search(SearchRequest(words, maxMatches = 400, maxMatchesPerFile = 20)).collect { e ->
                when (e) {
                    is SearchEvent.FileHit -> { found += FoundIn(e.rel, e.matches, e.moreInFile); emit(FindProgress(found.toList(), done = false)) }
                    is SearchEvent.Skipped -> Unit
                    is SearchEvent.Done -> emit(FindProgress(found.toList(), done = true, cut = why(e.outcome)))
                }
            }
        }
    }

    private fun why(outcome: SearchOutcome): String? = when (outcome) {
        is SearchOutcome.ResultLimit -> "The first ${outcome.maxMatches}. Type more to narrow it down."
        SearchOutcome.FileLimit -> "This project is too big to read whole, so there may be more."
        else -> null
    }
}
