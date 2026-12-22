package dev.fonebrew.data.gitcore

import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.remoteUrl
import dev.fonebrew.domain.gitcore.transport.Credential
import dev.fonebrew.domain.gitcore.transport.CredentialProvider
import dev.fonebrew.domain.gitcore.transport.CredentialRequest
import dev.fonebrew.domain.gitcore.transport.GitHostFlavor

/**
 * Adapts the existing Keystore-backed `GitHostStore` (tokens encrypted at rest, per host) to the
 * engine's credential port. Takes lambdas rather than the store so it is JVM-testable and the
 * store stays the only owner of token bytes. A token is returned ONLY for the host its
 * [GitHost] entry belongs to: the lookup key is the request host, never a fallback.
 */
class GitHostCredentialProvider(
    private val hosts: () -> List<GitHost>,
    private val tokenOf: (hostId: String) -> String?,
) : CredentialProvider {

    override fun credentialFor(request: CredentialRequest): Credential? {
        val h = hosts().firstOrNull { hostOf(it).equals(request.host, ignoreCase = true) } ?: return null
        val token = tokenOf(h.id)?.takeIf { it.isNotBlank() } ?: return null
        val flavor = when (h.kind) {
            GitHostKind.GITHUB -> GitHostFlavor.GITHUB
            GitHostKind.GITEA -> GitHostFlavor.fromHost(request.host).takeIf { it != GitHostFlavor.OTHER } ?: GitHostFlavor.GITEA
            GitHostKind.GITLAB -> GitHostFlavor.GITLAB
            GitHostKind.BITBUCKET -> GitHostFlavor.BITBUCKET
            GitHostKind.PLAIN -> GitHostFlavor.OTHER
        }
        // GitLab and Bitbucket want their own fixed name beside a token, never the group it lives in.
        val account = if (h.kind == GitHostKind.GITLAB || h.kind == GitHostKind.BITBUCKET) null else h.owner.takeIf { it.isNotBlank() }
        return Credential(flavor.tokenUsername(request.usernameHint ?: account), token)
    }

    private fun hostOf(h: GitHost): String? = when (h.kind) {
        GitHostKind.GITHUB -> "github.com"
        GitHostKind.BITBUCKET -> "bitbucket.org"
        GitHostKind.GITEA, GitHostKind.GITLAB, GitHostKind.PLAIN ->
            try { (dev.fonebrew.domain.gitcore.transport.RemoteUrl.parse(h.remoteUrl) as? dev.fonebrew.domain.gitcore.transport.RemoteUrl.Http)?.host } catch (_: Exception) { null }
    }
}
