package dev.fonebrew.domain.backup

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * One file that holds everything a phone's Fonebrew knows, as a plain zip anyone can open. The chats are
 * laid out exactly as they are in a Git backup ([dev.fonebrew.domain.sync.TreeArchive]), one JSON file a
 * message; the rest sits beside them.
 *
 *   fonebrew/manifest.json, fonebrew/nodes/<id>.json    the chats
 *   fonebrew/profile.json                               loops, to-dos, notes, names, looks
 *   fonebrew/more.json                                  tags, ratings, marks, prices, spending, settings
 *   fonebrew/files/<folder>/<name>                      pictures, attachments, 3D objects, documents
 *
 * Reading one is reading a stranger's file: a name that could lead anywhere else is left out, and an
 * entry bigger than it has any reason to be stops the whole thing.
 */
object CopyFile {
    const val PROFILE = "fonebrew/profile.json"
    /** Newer than the rest, so an older copy doesn't have it. */
    const val MORE = "fonebrew/more.json"
    private const val FILES = "fonebrew/files/"
    private const val MAX_TEXT = 64L * 1024 * 1024
    private const val MAX_FILE = 512L * 1024 * 1024
    private val PLAIN_NAME = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]{0,159}")

    /** Where a kept file goes: a known [folder], and one or two plain names under it. */
    data class Place(val folder: String, val path: List<String>)

    fun nameOf(place: Place): String = FILES + (listOf(place.folder) + place.path).joinToString("/")

    /** The place [name] stands for, or null when it isn't one this app would have written. */
    fun placeOf(name: String, folders: Set<String>): Place? {
        if (!name.startsWith(FILES)) return null
        val parts = name.removePrefix(FILES).split('/')
        if (parts.size !in 2..3 || parts[0] !in folders || parts.drop(1).any { !PLAIN_NAME.matches(it) || ".." in it }) return null
        return Place(parts[0], parts.drop(1))
    }

    fun write(out: OutputStream, texts: Sequence<Pair<String, String>>, files: Sequence<Pair<Place, File>>) {
        ZipOutputStream(out.buffered()).use { zip ->
            for ((name, text) in texts) {
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
            }
            for ((place, file) in files) {
                if (!file.isFile) continue // gone since the list was made
                zip.putNextEntry(ZipEntry(nameOf(place)))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Hands every text entry to [onText], and every kept file to [onFile], which must read it there and then. */
    fun read(input: InputStream, folders: Set<String>, onText: (String, String) -> Unit, onFile: (Place, InputStream) -> Unit) {
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                val place = placeOf(e.name, folders)
                when {
                    place != null -> onFile(place, Limited(zip, MAX_FILE))
                    e.name.endsWith(".json") -> onText(e.name, ByteArrayOutputStream().also { Limited(zip, MAX_TEXT).copyTo(it) }.toString("UTF-8"))
                }
            }
        }
    }

    /** Reads on, never closes the zip, and gives up past [left] bytes. */
    private class Limited(private val from: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = from.read().also { if (it >= 0) spend(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = from.read(b, off, len).also { if (it > 0) spend(it) }
        private fun spend(n: Int) { left -= n; if (left < 0) throw IOException("An entry in that file is far larger than it should be.") }
        override fun close() = Unit
    }
}
