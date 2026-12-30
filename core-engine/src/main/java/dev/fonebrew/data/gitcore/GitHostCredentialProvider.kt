package dev.fonebrew.data.gitcore

import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.remoteUrl
import dev.fonebrew.domain.gitcore.transport.Credential
import dev.fonebrew.domain.gitcore.transport.CredentialProvider
import dev.fonebrew.domain.gitcore.transport.CredentialRequest
import dev.fonebrew.domain.gitcore.transport.GitHostFlavor
import dev.fonebrew.domain.gitcore.transport.RemoteUrl
import dev.fonebrew.domain.gitcore.transport.SignInPlace

/**
 * Adapts the existing Keystore-backed `GitHostStore` (tokens encrypted at rest, per host) to the
 * engine's credential port. Takes lambdas rather than the store so it is JVM-testable and the
 * store stays the only owner of token bytes. A token is returned ONLY for the host its
 * [GitHost] entry belongs to: the lookup key is the request host, never a fallback.
 *
 * A token often covers one repository, so the one saved with the repository that is asked for comes first, then
 * one of the same owner, and no more than [MOST] in all.
 */
class GitHostCredentialProvider(
    private val hosts: () -> List<GitHost>,
    private val tokenOf: (hostId: String) -> String?,
) : CredentialProvider {

    override fun credentialFor(request: CredentialRequest): Credential? = credentialsFor(request).firstOrNull()

    override fun credentialsFor(request: CredentialRequest): List<Credential> {
        val here = hosts().mapNotNull { h -> addressOf(h)?.takeIf { it.host.equals(request.host, ignoreCase = true) }?.let { h to it } }
        // Two servers can share a host. A token goes to the other one only when nothing was saved with this one.
        val own = here.filter { (_, at) -> at.scheme == request.scheme && at.port == request.port }.ifEmpty { here }
        val asked = bare(request.path)
        return own.sortedByDescending { (_, at) -> nearness(bare(at.path), asked) }.asSequence()
            .mapNotNull { (h, _) -> tokenOf(h.id)?.trim()?.takeIf { it.isNotEmpty() }?.let { signIn(h, it, request) } }
            // The name counts only where it isn't a token but a password that goes with it.
            .distinctBy { (h, c) -> (if (h.kind == GitHostKind.PLAIN) c.username else "") to c.password() }
            .map { it.second }.take(MOST).toList()
    }

    private fun signIn(h: GitHost, token: String, request: CredentialRequest): Pair<GitHost, Credential> {
        val flavor = when (h.kind) {
            GitHostKind.GITHUB -> GitHostFlavor.GITHUB
            GitHostKind.GITEA -> GitHostFlavor.fromHost(request.host).takeIf { it != GitHostFlavor.OTHER } ?: GitHostFlavor.GITEA
            GitHostKind.GITLAB -> GitHostFlavor.GITLAB
            GitHostKind.BITBUCKET -> GitHostFlavor.BITBUCKET
            GitHostKind.PLAIN -> GitHostFlavor.OTHER
        }
        // GitLab and Bitbucket want their own fixed name beside a token, never the group it lives in.
        val account = if (h.kind == GitHostKind.GITLAB || h.kind == GitHostKind.BITBUCKET) null else h.owner.takeIf { it.isNotBlank() }
        return h to Credential(flavor.tokenUsername(request.usernameHint ?: account), token, SignInPlace.SETTINGS)
    }

    private fun addressOf(h: GitHost): RemoteUrl.Http? = when (h.kind) {
        GitHostKind.GITHUB -> RemoteUrl.Http(true, "github.com", 443, "/${h.owner}/${h.repo}", null)
        GitHostKind.BITBUCKET -> RemoteUrl.Http(true, "bitbucket.org", 443, "/${h.owner}/${h.repo}", null)
        GitHostKind.GITEA, GitHostKind.GITLAB, GitHostKind.PLAIN -> try { RemoteUrl.parse(h.remoteUrl) as? RemoteUrl.Http } catch (_: Exception) { null }
    }

    /** One repository can be written with or without `.git`, and hosts don't mind capitals. */
    private fun bare(path: String) = path.trim('/').removeSuffix(".git").lowercase()

    private fun nearness(at: String, asked: String): Int =
        if (at == asked) 2 else if ('/' in asked && at.substringBeforeLast('/', "") == asked.substringBeforeLast('/')) 1 else 0

    private companion object { const val MOST = 3 }
}
