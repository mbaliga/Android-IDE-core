// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.video

import android.content.Context
import dev.fonebrew.domain.video.VideoProviderKind
import dev.fonebrew.security.KeystoreSecret
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** The video providers and their keys, encrypted on this phone. Same shape as the picture and 3D ones. */
class VideoProviderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.video.providers", Context.MODE_PRIVATE)
    private val _providers = MutableStateFlow(load())
    val providers: StateFlow<List<VideoProviderConfig>> = _providers.asStateFlow()

    /** One of each kind: adding it again replaces the key. */
    fun add(kind: VideoProviderKind, key: String) {
        val p = _providers.value.firstOrNull { it.kind == kind } ?: VideoProviderConfig(UUID.randomUUID().toString(), kind)
        prefs.edit().putString("key_${p.id}", KeystoreSecret.encrypt(key)).apply()
        save(_providers.value.filter { it.id != p.id } + p)
    }

    fun remove(id: String) {
        prefs.edit().remove("key_$id").apply()
        save(_providers.value.filter { it.id != id })
    }

    fun key(id: String): String? = prefs.getString("key_$id", null)?.let { runCatching { KeystoreSecret.decrypt(it) }.getOrNull() }?.takeIf { it.isNotBlank() }

    fun hasKey(id: String): Boolean = prefs.contains("key_$id")

    private fun save(list: List<VideoProviderConfig>) {
        val sorted = list.sortedBy { it.kind.ordinal }
        prefs.edit().putString("configs", JSONArray().apply { sorted.forEach { put(JSONObject().put("id", it.id).put("kind", it.kind.name)) } }.toString()).apply()
        _providers.value = sorted
    }

    private fun load(): List<VideoProviderConfig> {
        val arr = runCatching { JSONArray(prefs.getString("configs", null) ?: return emptyList()) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .mapNotNull { o -> runCatching { VideoProviderConfig(o.getString("id"), VideoProviderKind.valueOf(o.getString("kind"))) }.getOrNull() }
    }
}
