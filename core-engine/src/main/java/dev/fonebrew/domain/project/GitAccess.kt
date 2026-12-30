package dev.fonebrew.domain.project

import dev.fonebrew.domain.gitcore.transport.Credential
import dev.fonebrew.domain.gitcore.transport.CredentialProvider
import dev.fonebrew.domain.gitcore.transport.CredentialRequest
import dev.fonebrew.domain.gitcore.transport.HostKeyPolicy
import dev.fonebrew.domain.gitcore.transport.SignInPlace
import dev.fonebrew.domain.gitcore.transport.SshKeyMaterial
import dev.fonebrew.domain.gitcore.transport.SshKeyProvider
import dev.fonebrew.domain.remote.HostKey
import dev.fonebrew.domain.remote.Trust

/**
 * Pure ports/policies for the Git access a project needs on a phone: saved HTTPS logins, saved SSH
 * keys, and trust-on-first-use for SSH host keys. The Android stores (Keystore-encrypted) sit behind
 * the lambdas, so everything here is JVM-tested and nothing here ever holds a secret longer than the
 * call that needs it.
 */

/** Non-secret metadata of a saved HTTPS login. [host] may name a port, as in `git.home:3000`, and is for that one then. The secret (token/password) lives only in the encrypted store. */
data class SavedHttpsLogin(val host: String, val username: String)

/**
 * Answers a 401 challenge for EXACTLY the host a login was saved for — never a parent domain, never a
 * redirect target (the transport also refuses to re-send credentials across origins).
 */
class SavedHttpsCredentialProvider(
    private val logins: () -> List<SavedHttpsLogin>,
    private val secretFor: (host: String) -> String?,
) : CredentialProvider {
    override fun credentialFor(request: CredentialRequest): Credential? = credentialsFor(request).firstOrNull()

    /** The one for this very port, then the one for the host whatever the port. */
    override fun credentialsFor(request: CredentialRequest): List<Credential> =
        listOf("${request.host}:${request.port}", request.host).mapNotNull { at ->
            val login = logins().firstOrNull { it.host.equals(at, ignoreCase = true) } ?: return@mapNotNull null
            val secret = secretFor(login.host)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Credential(login.username.ifBlank { request.usernameHint ?: "git" }, secret, SignInPlace.GIT_ACCESS)
        }
}

/** What each provider has, in their order (host-store tokens first, then saved logins). */
class ChainedCredentialProvider(private vararg val providers: CredentialProvider) : CredentialProvider {
    override fun credentialsFor(request: CredentialRequest): List<Credential> = providers.flatMap { it.credentialsFor(request) }
    override fun credentialFor(request: CredentialRequest): Credential? = providers.firstNotNullOfOrNull { it.credentialFor(request) }
}

/** A saved SSH key's metadata. [hosts] empty = usable for any host (the default key). */
data class SavedSshKey(val id: String, val label: String, val hosts: List<String>, val fingerprint: String?)

/** The list with [key] on it as the newest. One for the same hosts gives up its place, or its fault would outlive it. */
fun List<SavedSshKey>.withKey(key: SavedSshKey): List<SavedSshKey> {
    fun SavedSshKey.places() = hosts.mapTo(HashSet()) { it.lowercase() }
    return filterNot { it.id == key.id || it.places() == key.places() } + key
}

/** Gives the key that was saved last for the very host, or else the last one for any host. [keys] has the newest at the end. */
class SavedSshKeyProvider(
    private val keys: () -> List<SavedSshKey>,
    private val material: (keyId: String) -> SshKeyMaterial?,
) : SshKeyProvider {
    override fun keyFor(host: String, port: Int, user: String): SshKeyMaterial? {
        val all = keys()
        val pick = all.lastOrNull { k -> k.hosts.any { it.equals(host, true) || it.equals("$host:$port", true) } }
            ?: all.lastOrNull { it.hosts.isEmpty() }
            ?: return null
        return material(pick.id)
    }
}

/** An SSH host key the user has not yet decided about. Shown with BOTH fingerprints when a pin exists and differs. */
data class PendingHostTrust(val endpoint: String, val presented: HostKey, val pinned: HostKey?) {
    val changed: Boolean get() = pinned != null
}

/**
 * Host-key policy for a phone: a vetted key proceeds silently; an unknown or CHANGED key is refused
 * (so no credential is ever sent) and remembered in [onPending], so the UI can show the fingerprint
 * and let the user trust it — after which the retried operation finds it pinned. A changed key is
 * surfaced as a changed key, never auto-accepted.
 */
class PromptingHostKeyPolicy(private val onPending: (PendingHostTrust) -> Unit) : HostKeyPolicy {
    override fun accept(endpoint: String, trust: Trust): Boolean = when (trust) {
        Trust.Vetted -> true
        is Trust.Unknown -> { onPending(PendingHostTrust(endpoint, trust.presented, null)); false }
        is Trust.Changed -> { onPending(PendingHostTrust(endpoint, trust.presented, trust.pinned)); false }
    }
}
