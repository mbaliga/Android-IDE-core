// SPDX-License-Identifier: GPL-3.0-or-later
package android.content

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

interface SharedPreferences {
    val all: Map<String, *>
    fun contains(key: String): Boolean
    fun getString(key: String, def: String?): String?
    fun getStringSet(key: String, def: Set<String>?): Set<String>?
    fun getBoolean(key: String, def: Boolean): Boolean
    fun getInt(key: String, def: Int): Int
    fun getLong(key: String, def: Long): Long
    fun getFloat(key: String, def: Float): Float
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, value: Set<String>?): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putFloat(key: String, value: Float): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun apply()
        fun commit(): Boolean
    }
}

/** One settings file: a JSON object of [kind, value], swapped in whole so a cut never leaves half of one. */
internal class SettingsFile(private val file: File) : SharedPreferences {
    private val values = LinkedHashMap<String, Any>()

    init {
        if (file.isFile) runCatching {
            val o = JSONObject(file.readText())
            for (k in o.keySet()) {
                val pair = o.getJSONArray(k)
                values[k] = when (pair.getString(0)) {
                    "s" -> pair.getString(1)
                    "b" -> pair.getBoolean(1)
                    "i" -> pair.getInt(1)
                    "l" -> pair.getLong(1)
                    "f" -> pair.getDouble(1).toFloat()
                    else -> pair.getJSONArray(1).let { a -> (0 until a.length()).map(a::getString).toSet() }
                }
            }
        }.onFailure { file.renameTo(File(file.path + ".damaged")) }
    }

    override val all: Map<String, *> get() = synchronized(values) { LinkedHashMap(values) }
    override fun contains(key: String) = synchronized(values) { key in values }
    private inline fun <reified T> of(key: String): T? = synchronized(values) { values[key] as? T }
    override fun getString(key: String, def: String?) = of<String>(key) ?: def
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, def: Set<String>?) = (of<Set<*>>(key) as Set<String>?) ?: def
    override fun getBoolean(key: String, def: Boolean) = of<Boolean>(key) ?: def
    override fun getInt(key: String, def: Int) = of<Int>(key) ?: def
    override fun getLong(key: String, def: Long) = of<Long>(key) ?: def
    override fun getFloat(key: String, def: Float) = of<Float>(key) ?: def
    override fun edit(): SharedPreferences.Editor = Edit()

    private inner class Edit : SharedPreferences.Editor {
        private val put = LinkedHashMap<String, Any?>()
        private var wipe = false
        private fun set(k: String, v: Any?) = apply { put[k] = v }
        override fun putString(key: String, value: String?) = set(key, value)
        override fun putStringSet(key: String, value: Set<String>?) = set(key, value?.toSet())
        override fun putBoolean(key: String, value: Boolean) = set(key, value)
        override fun putInt(key: String, value: Int) = set(key, value)
        override fun putLong(key: String, value: Long) = set(key, value)
        override fun putFloat(key: String, value: Float) = set(key, value)
        override fun remove(key: String) = set(key, null)
        override fun clear() = apply { wipe = true }
        override fun apply() { change(); writer.execute(::save) }
        override fun commit(): Boolean { change(); return writer.submit<Boolean> { save() }.get() }
        private fun change() = synchronized(values) {
            if (wipe) values.clear()
            for ((k, v) in put) if (v == null) values.remove(k) else values[k] = v
        }
    }

    private fun save(): Boolean = runCatching {
        val o = JSONObject()
        for ((k, v) in all) o.put(k, JSONArray().also { a ->
            when (v) {
                is String -> a.put("s").put(v)
                is Boolean -> a.put("b").put(v)
                is Int -> a.put("i").put(v)
                is Long -> a.put("l").put(v)
                is Float -> a.put("f").put(v.toDouble())
                is Set<*> -> a.put("a").put(JSONArray(v))
            }
        })
        val next = File(file.path + ".new")
        Files.deleteIfExists(next.toPath())
        Files.createFile(next.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        next.writeText(o.toString())
        Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }.isSuccess

    companion object {
        private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "settings").apply { isDaemon = true } }

        /** Waits for what was put to be on disk. Called once, on the way out. */
        fun settle() { writer.shutdown(); writer.awaitTermination(3, TimeUnit.SECONDS) }
    }
}

object Settings { fun settle() = SettingsFile.settle() }
