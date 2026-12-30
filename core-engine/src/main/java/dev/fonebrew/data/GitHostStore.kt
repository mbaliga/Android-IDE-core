package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.backup.Readers
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.remoteUrl
import dev.fonebrew.security.KeystoreSecret
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Persists connected Git hosts (configs as JSON in private SharedPreferences) and
 * their access tokens (encrypted at rest via [KeystoreSecret], per host). Mirrors
 * [ProviderStore]. The token is never persisted in plaintext, never logged, and
 * sent only to its own host.
 */
class GitHostStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("fonebrew.git", Context.MODE_PRIVATE)

    private val _hosts = MutableStateFlow(load())
    val hosts: StateFlow<List<GitHost>> = _hosts.asStateFlow()

    fun upsert(host: GitHost, token: String?) {
        val list = _hosts.value.filter { it.id != host.id } + host
        persist(list)
        if (!token.isNullOrBlank()) {
            prefs.edit().putString(tokenEntry(host.id), KeystoreSecret.encrypt(token.trim())).apply()
        }
        _hosts.value = list.sortedBy { it.displayName.lowercase() }
    }

    /** Who could read this repository when the person said yes to sending their chats there. Null when they haven't. */
    fun agreedReaders(host: GitHost): Readers? {
        val (who, where) = prefs.getString(readersEntry(host.id), null)?.split('\n')?.takeIf { it.size == 2 } ?: return null
        // The yes was for one address. Another one under the same entry needs its own.
        return if (where == host.remoteUrl) Readers.entries.firstOrNull { it.name == who } else null
    }

    fun agreeReaders(host: GitHost, who: Readers) = prefs.edit().putString(readersEntry(host.id), "${who.name}\n${host.remoteUrl}").apply()

    fun remove(id: String) {
        prefs.edit().remove(tokenEntry(id)).remove(readersEntry(id)).apply()
        val list = _hosts.value.filter { it.id != id }
        persist(list)
        _hosts.value = list
    }

    fun token(id: String): String? =
        prefs.getString(tokenEntry(id), null)?.let { runCatching { KeystoreSecret.decrypt(it) }.getOrNull() }

    /** A plain Git address may need no token: it can be open to all, or use a saved SSH key. */
    fun canSignIn(host: GitHost): Boolean = host.kind == GitHostKind.PLAIN || hasToken(host.id)

    fun hasToken(id: String): Boolean = prefs.contains(tokenEntry(id))

    fun newId(): String = UUID.randomUUID().toString()

    private fun readersEntry(id: String) = "readers_$id"
    private fun tokenEntry(id: String) = "token_$id"

    private fun persist(list: List<GitHost>) {
        val arr = JSONArray()
        for (h in list) {
            arr.put(
                JSONObject()
                    .put("id", h.id).put("displayName", h.displayName).put("kind", h.kind.name)
                    .put("baseUrl", h.baseUrl).put("owner", h.owner).put("repo", h.repo)
                    .put("branch", h.branch).put("authorName", h.authorName).put("authorEmail", h.authorEmail),
            )
        }
        prefs.edit().putString("configs", arr.toString()).apply()
    }

    /** Earlier versions kept the word null where a host had given no name or address, and signed with it. */
    private fun said(o: JSONObject, key: String) = o.optString(key, "").takeUnless { it == "null" }.orEmpty()

    private fun load(): List<GitHost> {
        val raw = prefs.getString("configs", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<GitHost>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out += GitHost(
                id = o.getString("id"),
                displayName = o.getString("displayName"),
                kind = runCatching { GitHostKind.valueOf(o.getString("kind")) }.getOrDefault(GitHostKind.GITHUB),
                baseUrl = o.optString("baseUrl", ""),
                owner = o.getString("owner"),
                repo = o.getString("repo"),
                branch = o.optString("branch", "main"),
                authorName = said(o, "authorName"),
                authorEmail = said(o, "authorEmail"),
            )
        }
        return out.sortedBy { it.displayName.lowercase() }
    }
}
