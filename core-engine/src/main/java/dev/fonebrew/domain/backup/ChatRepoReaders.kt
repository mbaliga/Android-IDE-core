// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitLookupApi
import dev.fonebrew.domain.git.GitRequest
import dev.fonebrew.domain.git.remoteUrl
import dev.fonebrew.domain.git.title
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.GitFailure
import dev.fonebrew.domain.gitcore.transport.RemoteUrl
import java.io.IOException

/**
 * Finds out who can read a repository before chats go there, and holds that against what the person said yes to.
 * GitHub, GitLab, Gitea and Bitbucket are asked outright. Where that gives no answer, and for a plain address, the
 * repository is asked for with no sign-in at all: if it opens, it opens for everyone.
 */
class ChatRepoReaders(
    /** Sends one request to the host and gives back its status and its answer. */
    private val ask: suspend (GitRequest) -> Pair<Int, String>,
    private val agreed: (GitHost) -> Readers?,
    /** Asks for the repository at this address as a stranger would. */
    private val asStranger: suspend (url: String) -> Unit,
) {
    /** Throws when the server can't be reached, since nothing could be sent there now either. */
    suspend fun who(host: GitHost, token: String): Readers {
        if (host.kind != GitHostKind.PLAIN) {
            val (code, body) = ask(GitContentsApi.repository(host, token))
            // A server that has trouble just now says nothing about the repository. The next try can ask again.
            if (code == 429 || code >= 500) throw IOException("${host.kind.label} isn't answering right now ($code)")
            if (code in 200..299) GitLookupApi.parseReaders(body, host.kind).let { if (it != Readers.UNKNOWN) return it }
        }
        if (!host.remoteUrl.startsWith("http", ignoreCase = true)) return Readers.UNKNOWN
        return try {
            asStranger(host.remoteUrl)
            Readers.EVERYONE
        } catch (e: GitClientException) {
            when (e.failure) {
                // Turned away without a sign-in, so it isn't open to everyone. Who else has one there isn't known.
                is GitFailure.AuthRequired, is GitFailure.AuthFailed, is GitFailure.NotFound -> Readers.SIGNED_IN
                else -> throw e
            }
        }
    }

    fun byHand(host: GitHost, now: Readers): ChatReaders.Answer = ChatReaders.byHand(nameOf(host), now, agreed(host))

    /** Null when chats may go there, or else why not, in words for the person. */
    suspend fun refusal(host: GitHost, token: String, byItself: Boolean): String? {
        val now = who(host, token)
        return when (val a = if (byItself) ChatReaders.byItself(nameOf(host), now, agreed(host)) else byHand(host, now)) {
            ChatReaders.Answer.Go -> null
            is ChatReaders.Answer.Hold -> a.why
            is ChatReaders.Answer.Ask -> "Who can read ${nameOf(host)} has changed. Start again to decide."
        }
    }

    /** The whole address for a plain one, because its last piece alone could be anybody's. */
    private fun nameOf(host: GitHost): String =
        if (host.kind == GitHostKind.PLAIN) runCatching { RemoteUrl.parse(host.remoteUrl).display }.getOrDefault(host.title) else host.title
}
