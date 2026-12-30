// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.gitcore.Change

/** What a project on this phone holds that is nowhere else, for whoever is about to delete it. */
object OnlyHere {
    /** [status] is null when it couldn't be read. */
    fun say(neverPushed: Boolean, status: ProjectStatus?): String {
        if (neverPushed) return "It was never pushed, so this is the only copy."
        val s = status ?: return "Fonebrew couldn't see whether all of it was pushed."
        val open = listOfNotNull(
            when {
                s.upstream == null && s.notThere -> null
                s.upstream == null -> "${s.branch?.let { "The branch $it" } ?: "What is open now"} was never pushed."
                s.ahead == 1 -> "1 commit on ${s.branch} isn't pushed."
                s.ahead > 1 -> "${s.ahead} commits on ${s.branch} aren't pushed."
                else -> null
            },
            "Some changes aren't committed.".takeIf { !s.isClean },
            when (val n = s.newFiles) { 0 -> null; 1 -> "1 new file was never committed."; else -> "$n new files were never committed." },
            inner(s)?.let { "There are changes in $it, which can't be committed here." },
        )
        // Only the branch that is open was looked at.
        return (open + (if (open.isEmpty()) "" else "All that is only here. ") +
            // Merged there and tidied away, most likely, but that can't be seen from here.
            (if (s.notThere) "The branch ${s.branch} isn't at your Git host any more, so its newest commits may be only here. " else "") + "What you pushed is still at your Git host. Other branches, and files Git leaves out, may be only here.")
            .joinToString(" ").replace("  ", " ").trim()
    }

    /** The same at the top of an open project, in a few words; null with nothing to say. */
    fun short(s: ProjectStatus): String? = listOfNotNull(
        "changes not committed".takeIf { !s.isClean },
        when (val n = s.newFiles) { 0 -> null; 1 -> "1 new file"; else -> "$n new files" },
        inner(s)?.let { "changes in $it" },
    ).joinToString(", ").ifEmpty { null }

    private fun inner(s: ProjectStatus) = s.inner.filter { it.edited }.joinToString { it.path }.ifEmpty { null }

    private val ProjectStatus.newFiles get() = files.count { it.unstaged == Change.UNTRACKED }
}
