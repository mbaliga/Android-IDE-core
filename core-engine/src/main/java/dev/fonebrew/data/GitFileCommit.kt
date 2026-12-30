// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import dev.fonebrew.domain.agent.AgentRepo
import dev.fonebrew.domain.agent.RepoOutcome
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.git.GitHost

/**
 * One file changed by hand in the Git host browser, committed on the host's branch, on any host. It goes only
 * while the file there is still the one that was opened, so a newer change of somebody else is never undone.
 */
class GitFileCommit(
    private val repoOf: (GitHost, String) -> AgentRepo,
    private val commitTo: suspend (GitHost, String, ChangeSet, String) -> List<String>,
) {
    /** The commit's id, or why nothing was committed, in words to show. */
    suspend fun commit(host: GitHost, token: String, path: String, opened: String, written: String, message: String): Result<String> = kept {
        when (val now = repoOf(host, token).read(path)) {
            is RepoOutcome.Ok -> if (now.value != opened) error("${path.substringAfterLast('/')} changed on ${host.displayName} since you opened it, so nothing was committed. Copy what you wrote, then open the file again.")
            is RepoOutcome.Missing -> error("${path.substringAfterLast('/')} isn't on ${host.displayName} any more, so nothing was committed.")
            is RepoOutcome.Failed -> error("${now.reason} Nothing was committed.")
        }
        commitTo(host, token, ChangeSet(listOf(FileChange(path, opened, written, leavesEmpty = true))), message).lastOrNull()
            ?: error("${path.substringAfterLast('/')} reads that way on ${host.displayName} already, so nothing was committed.")
    }
}
