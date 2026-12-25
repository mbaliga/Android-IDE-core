// SPDX-License-Identifier: GPL-3.0-or-later
// What the shared core asks of an Android Context: where its files go, its settings and its own assets.
package android.content

import android.app.job.JobScheduler
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream

open class Context(private val files: File, private val cache: File) {
    val filesDir: File get() = files.apply { mkdirs() }
    val cacheDir: File get() = cache.apply { mkdirs() }
    open val applicationContext: Context get() = this
    val packageName: String get() = "dev.fonebrew"
    val assets = AssetManager()
    val contentResolver = ContentResolver()

    private val settings = HashMap<String, SharedPreferences>()
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = synchronized(settings) {
        settings.getOrPut(name) { SettingsFile(File(File(filesDir, "settings").apply { mkdirs() }, "$name.json")) }
    }

    fun getDatabasePath(name: String): File = File(File(filesDir, "databases").apply { mkdirs() }, name)

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getSystemService(type: Class<T>): T? = if (type == JobScheduler::class.java) JobScheduler as T else null

    companion object { const val MODE_PRIVATE = 0 }
}

class ComponentName(val context: Context, val type: Class<*>)

class AssetManager {
    fun open(name: String): InputStream =
        Context::class.java.getResourceAsStream("/assets/$name") ?: throw FileNotFoundException(name)

    // A jar can't be asked what is in a folder, so the build writes the names down.
    private val names by lazy { open("names.txt").bufferedReader().readLines() }
    fun list(folder: String): Array<String> = names.filter { it.startsWith("$folder/") }.map { it.removePrefix("$folder/").substringBefore('/') }.distinct().toTypedArray()
}

/** Here every Uri is a file: Ubuntu Touch's Content Hub hands the app a copy of what was picked. */
class ContentResolver {
    fun openInputStream(uri: android.net.Uri): InputStream? = File(uri.path).inputStream()
    fun getType(uri: android.net.Uri): String? = java.net.URLConnection.guessContentTypeFromName(uri.path)
    fun query(uri: android.net.Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): android.database.Cursor? = null
}
