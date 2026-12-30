// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.agent

import dev.fonebrew.domain.diff.ChangeOp
import dev.fonebrew.domain.diff.ChangeSet

/**
 * A proposal may wait for days before somebody says yes to it, and each of its files is written whole. So
 * before anything is sent, each one has to read as it did when the agent looked.
 */
object StillAsRead {
    /** Why [changes] can't go to [repo] as they are, in words to show; null when every file is as it was. */
    suspend fun problem(repo: AgentRepo, changes: ChangeSet): String? {
        val moved = ArrayList<String>()
        for (c in changes.effective) when (val now = repo.read(c.path)) {
            // One that already reads as it should was sent by a try whose answer got lost.
            is RepoOutcome.Ok -> if (now.value != c.oldText && (c.op == ChangeOp.DELETE || now.value != c.newText)) moved += c.path
            is RepoOutcome.Missing -> if (c.oldText.isNotEmpty()) moved += c.path
            is RepoOutcome.Failed -> return "${c.path} couldn't be read to see whether it is still the same: ${now.reason}. Nothing was sent."
        }
        return when (moved.size) {
            0 -> null
            1 -> "${moved[0]} changed since the agent read it, so nothing was sent. Leave it out, or ask the agent again."
            else -> "${moved.dropLast(1).joinToString(", ")} and ${moved.last()} changed since the agent read them, so nothing was sent. Leave them out, or ask the agent again."
        }
    }
}
