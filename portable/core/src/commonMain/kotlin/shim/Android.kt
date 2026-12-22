// SPDX-License-Identifier: GPL-3.0-or-later
// The Android types the shared app layer names. What they do here: files in the app's own folder, settings in
// small JSON files, pictures and web addresses as far as the shared code looks into them.
package android.content

import android.net.Uri
import dev.fonebrew.portable.*
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import org.json.JSONArray
import org.json.JSONObject

/** One per app. [assets] is the folder with the files the app ships with. */
open class Context(val filesDir: File, val cacheDir: File, assetsDir: File, val packageName: String, val versionName: String) {
    open val applicationContext: Context get() = this
    val assets = AssetManager(assetsDir)
    val contentResolver = ContentResolver()
    private val prefs = HashMap<String, SharedPreferences>(); private val lock = HostLock()
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences { lock.lock(); try { return prefs.getOrPut(name) { FilePreferences(File(filesDir, "settings/$name.json")) } } finally { lock.unlock() } }
    /** Reads every settings file again, after a copy has been put back. */
    fun forgetPreferences() { lock.lock(); try { prefs.clear() } finally { lock.unlock() } }
    fun getDatabasePath(name: String) = File(filesDir, "data/$name")
    companion object { const val MODE_PRIVATE = 0 }
}

class AssetManager(private val dir: File) {
    fun open(path: String): InputStream = java.io.FileInputStream(File(dir, path))
    fun list(path: String): Array<String>? = File(dir, path).list()
}

class ContentResolver {
    fun openInputStream(u: Uri): InputStream? = u.path?.let { java.io.FileInputStream(File(it)) }
    fun openOutputStream(u: Uri, mode: String = "w"): OutputStream? = u.path?.let { java.io.FileOutputStream(File(it)) }
    fun getType(u: Uri): String? = null
}

interface SharedPreferences {
    val all: Map<String, Any?>
    fun contains(k: String): Boolean
    fun getString(k: String, d: String?): String?
    fun getBoolean(k: String, d: Boolean): Boolean
    fun getInt(k: String, d: Int): Int
    fun getLong(k: String, d: Long): Long
    fun getFloat(k: String, d: Float): Float
    fun getStringSet(k: String, d: Set<String>?): Set<String>?
    fun edit(): Editor
    interface Editor {
        fun putString(k: String, v: String?): Editor
        fun putBoolean(k: String, v: Boolean): Editor
        fun putInt(k: String, v: Int): Editor
        fun putLong(k: String, v: Long): Editor
        fun putFloat(k: String, v: Float): Editor
        fun putStringSet(k: String, v: Set<String>?): Editor
        fun remove(k: String): Editor
        fun clear(): Editor
        fun apply()
        fun commit(): Boolean
    }
}

/** `{"key":["s","text"]}`: the kind goes with the value, since JSON has one kind of number. */
class FilePreferences(private val file: File) : SharedPreferences {
    private val lock = HostLock(); private val m = LinkedHashMap<String, Any>()
    init {
        if (file.exists()) runCatching {
            val o = JSONObject(file.readText())
            for (k in o.keys()) { val a = o.getJSONArray(k); m[k] = when (a.getString(0)) { "s" -> a.getString(1); "b" -> a.getBoolean(1); "i" -> a.getInt(1); "l" -> a.getString(1).toLong(); "f" -> a.getDouble(1).toFloat(); else -> a.getJSONArray(1).let { x -> (0 until x.length()).mapTo(LinkedHashSet()) { i -> x.getString(i) } } } }
        }.onFailure { m.clear(); file.renameTo(File(file.path + ".unreadable")) }
    }
    private inline fun <T> held(f: () -> T): T { lock.lock(); try { return f() } finally { lock.unlock() } }
    override val all get() = held { LinkedHashMap<String, Any?>(m) }
    override fun contains(k: String) = held { k in m }
    override fun getString(k: String, d: String?) = held { m[k] as String? ?: d }
    override fun getBoolean(k: String, d: Boolean) = held { m[k] as Boolean? ?: d }
    override fun getInt(k: String, d: Int) = held { m[k] as Int? ?: d }
    override fun getLong(k: String, d: Long) = held { m[k] as Long? ?: d }
    override fun getFloat(k: String, d: Float) = held { m[k] as Float? ?: d }
    @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: Set<String>?) = held { (m[k] as Set<String>?)?.toSet() ?: d }
    override fun edit(): SharedPreferences.Editor = Ed()

    private inner class Ed : SharedPreferences.Editor {
        private val set = LinkedHashMap<String, Any?>(); private var wipe = false
        private fun p(k: String, v: Any?) = apply { set[k] = v }
        override fun putString(k: String, v: String?) = p(k, v)
        override fun putBoolean(k: String, v: Boolean) = p(k, v)
        override fun putInt(k: String, v: Int) = p(k, v)
        override fun putLong(k: String, v: Long) = p(k, v)
        override fun putFloat(k: String, v: Float) = p(k, v)
        override fun putStringSet(k: String, v: Set<String>?) = p(k, v?.toSet())
        override fun remove(k: String) = p(k, null)
        override fun clear() = apply { wipe = true }
        override fun apply() { commit() }
        override fun commit(): Boolean = held {
            if (wipe) m.clear()
            for ((k, v) in set) if (v == null) m.remove(k) else m[k] = v
            save()
        }
    }
    private fun save(): Boolean = runCatching {
        val o = JSONObject()
        for ((k, v) in m) o.put(k, JSONArray().put(when (v) { is String -> "s"; is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; else -> "t" }).put(when (v) { is Long -> v.toString(); is Float -> v.toDouble(); is Set<*> -> JSONArray(v.toList()); else -> v }))
        file.parentFile?.mkdirs()
        val t = File(file.path + ".new"); t.writeText(o.toString()); check(t.renameTo(file))
    }.isSuccess
}
