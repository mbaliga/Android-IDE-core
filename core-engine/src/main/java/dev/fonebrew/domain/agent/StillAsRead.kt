// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.agent

import dev.fonebrew.domain.diff.ChangeOp
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange

/**
 * A proposal may wait for days before somebody says yes to it, and each of its files is written whole. So
 * before anything is sent, each one has to read as it did when the agent looked.
 */
object StillAsRead {
    /** [problem] is why nothing can be sent, in words to show. [left] is what isn't there yet. */
    class Look(val problem: String?, val left: ChangeSet)

    /** Why [changes] can't go to [repo] as they are, in words to show; null when every file is as it was. */
    suspend fun problem(repo: AgentRepo, changes: ChangeSet): String? = look(repo, changes).problem

    suspend fun look(repo: AgentRepo, changes: ChangeSet): Look {
        val moved = ArrayList<String>()
        val left = ArrayList<FileChange>()
        for (c in changes.effective) when (val now = repo.read(c.path)) {
            // One that already reads as it should was sent by a try whose answer got lost.
            is RepoOutcome.Ok -> if (c.op == ChangeOp.DELETE || now.value != c.newText) { left += c; if (now.value != c.oldText) moved += c.path }
            is RepoOutcome.Missing -> if (c.op != ChangeOp.DELETE) { left += c; if (c.oldText.isNotEmpty()) moved += c.path }
            is RepoOutcome.Failed -> return Look("${c.path} couldn't be read to see whether it is still the same: ${now.reason}. Nothing was sent.", changes)
        }
        return Look(problem(moved), ChangeSet(left))
    }

    private fun problem(moved: List<String>): String? = when (moved.size) {
        0 -> null
        1 -> "${moved[0]} changed since the agent read it, so nothing was sent. Leave it out, or ask the agent again."
        else -> "${moved.dropLast(1).joinToString(", ")} and ${moved.last()} changed since the agent read them, so nothing was sent. Leave them out, or ask the agent again."
    }
}
