package dev.fonebrew.data.project

import android.content.Context
import dev.fonebrew.domain.gitcore.transport.SshKeyMaterial
import dev.fonebrew.domain.project.PendingHostTrust
import dev.fonebrew.domain.project.SavedHttpsLogin
import dev.fonebrew.domain.project.SavedSshKey
import dev.fonebrew.domain.project.withKey
import dev.fonebrew.security.KeystoreSecret
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Persists the Git access a project needs: HTTPS logins (host + username + token/password) and SSH
 * private keys (label, optional host binding, optional passphrase). Secrets are encrypted at rest
 * via [KeystoreSecret] and never logged; metadata is kept as JSON in private preferences. Host-key
 * trust is NOT stored here — it reuses [dev.fonebrew.data.RemoteHostStore]'s pinned known-hosts so
 * the same machine is trusted once across SSH terminals and Git.
 */
class GitAccessStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.gitaccess", Context.MODE_PRIVATE)

    private val _logins = MutableStateFlow(loadLogins())
    val logins: StateFlow<List<SavedHttpsLogin>> = _logins.asStateFlow()

    private val _keys = MutableStateFlow(loadKeys())
    val keys: StateFlow<List<SavedSshKey>> = _keys.asStateFlow()

    private val _pendingTrust = MutableStateFlow<PendingHostTrust?>(null)
    /** The most recent SSH host key the user has not decided about (set by the Git transport's policy). */
    val pendingTrust: StateFlow<PendingHostTrust?> = _pendingTrust.asStateFlow()
    fun setPendingTrust(p: PendingHostTrust?) { _pendingTrust.value = p }

    // ---- commit identity (never invented: a commit with no identity is refused) ----

    fun identity(): dev.fonebrew.domain.gitcore.Identity? {
        val n = prefs.getString("id_name", null)?.takeIf { it.isNotBlank() } ?: return null
        val e = prefs.getString("id_email", null)?.takeIf { it.isNotBlank() } ?: return null
        return dev.fonebrew.domain.gitcore.Identity(n, e)
    }
    fun setIdentity(name: String, email: String) {
        prefs.edit().putString("id_name", name.trim()).putString("id_email", email.trim()).apply()
    }

    // ---- HTTPS logins ----

    /** [host] may name a port. [secret] is a token, so a space or a line end that came along with it isn't part of it. */
    fun saveLogin(host: String, username: String, secret: String) {
        val h = host.trim().lowercase()
        require(h.isNotEmpty() && !h.contains('/') && !h.contains(' ')) { "Give only the name of the host, like github.com." }
        require(secret.isNotBlank()) { "There is no token in there yet." }
        val next = _logins.value.filter { !it.host.equals(h, true) } + SavedHttpsLogin(h, username.trim())
        prefs.edit().putString("login_$h", KeystoreSecret.encrypt(secret.trim())).putString(KEY_LOGINS, loginsJson(next)).apply()
        _logins.value = next.sortedBy { it.host }
    }

    fun removeLogin(host: String) {
        val next = _logins.value.filter { !it.host.equals(host, true) }
        prefs.edit().remove("login_${host.lowercase()}").putString(KEY_LOGINS, loginsJson(next)).apply()
        _logins.value = next
    }

    fun loginSecret(host: String): String? =
        prefs.getString("login_${host.lowercase()}", null)?.let { runCatching { KeystoreSecret.decrypt(it) }.getOrNull() }

    // ---- SSH keys ----

    /** Saves a private key (PEM), in the place of one for the same hosts. [hosts] empty = the default key for every host. Returns the new key id. */
    fun saveKey(label: String, pem: String, passphrase: String?, hosts: List<String>, fingerprint: String?): String {
        require(pem.contains("PRIVATE KEY")) { "That doesn't look like a private key." }
        val id = "key_" + UUID.randomUUID().toString()
        val e = prefs.edit().putString("pem_$id", KeystoreSecret.encrypt(pem))
        if (!passphrase.isNullOrEmpty()) e.putString("pass_$id", KeystoreSecret.encrypt(passphrase))
        val next = _keys.value.withKey(SavedSshKey(id, label.trim().ifEmpty { "SSH key" }, hosts.map { it.trim() }.filter { it.isNotEmpty() }, fingerprint))
        for (old in _keys.value - next.toSet()) e.remove("pem_${old.id}").remove("pass_${old.id}")
        e.putString(KEY_KEYS, keysJson(next)).apply()
        _keys.value = next
        return id
    }

    fun removeKey(id: String) {
        val next = _keys.value.filter { it.id != id }
        prefs.edit().remove("pem_$id").remove("pass_$id").putString(KEY_KEYS, keysJson(next)).apply()
        _keys.value = next
    }

    fun keyMaterial(id: String): SshKeyMaterial? {
        val pem = prefs.getString("pem_$id", null)?.let { runCatching { KeystoreSecret.decrypt(it) }.getOrNull() } ?: return null
        val pass = prefs.getString("pass_$id", null)?.let { runCatching { KeystoreSecret.decrypt(it) }.getOrNull() }
        return SshKeyMaterial(pem, pass)
    }

    // ---- persistence ----

    private fun loginsJson(l: List<SavedHttpsLogin>) = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("host", it.host).put("user", it.username)) } }.toString()

    private fun loadLogins(): List<SavedHttpsLogin> = runCatching {
        val a = JSONArray(prefs.getString(KEY_LOGINS, "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { SavedHttpsLogin(it.getString("host"), it.optString("user")) }.sortedBy { it.host }
    }.getOrDefault(emptyList())

    private fun keysJson(l: List<SavedSshKey>) = JSONArray().also { a ->
        l.forEach { a.put(JSONObject().put("id", it.id).put("label", it.label).put("hosts", JSONArray(it.hosts)).put("fp", it.fingerprint ?: JSONObject.NULL)) }
    }.toString()

    private fun loadKeys(): List<SavedSshKey> = runCatching {
        val a = JSONArray(prefs.getString(KEY_KEYS, "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val hs = o.optJSONArray("hosts")
            SavedSshKey(o.getString("id"), o.optString("label", "SSH key"), (0 until (hs?.length() ?: 0)).map { hs!!.getString(it) }, o.optString("fp").takeIf { it.isNotEmpty() && it != "null" })
        }
    }.getOrDefault(emptyList())

    private companion object { const val KEY_LOGINS = "logins"; const val KEY_KEYS = "keys" }
}
