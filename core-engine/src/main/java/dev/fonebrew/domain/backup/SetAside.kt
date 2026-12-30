// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import java.io.File

/**
 * What the crash screen's "Reset" moved out of the way. The crash library drops it after two good starts, and the
 * "Restore" on its screen deletes whatever was made since. That is somebody's whole work, so here it stays until they
 * say what becomes of it, and bringing one back puts what is there now aside in its place: nothing is ever thrown away
 * by a change of mind.
 *
 * [data] is the app's own folder. The library puts it in [THEIRS]; it is moved to [OURS] at the next start, out of
 * that library's reach.
 */
class SetAside(private val data: File) {
    /** [told] once somebody was told that it is here, or put it here themselves. */
    data class Kept(val name: String, val atMs: Long, val told: Boolean)

    private val theirs = File(data, THEIRS)
    private val ours = File(data, OURS)

    private fun held(root: File): List<File> = root.listFiles().orEmpty().filter { it.isDirectory && it.name.toLongOrNull() != null && insides(it).isNotEmpty() }
    private fun insides(f: File): List<File> = f.listFiles().orEmpty().filter { it.name != MANIFEST && it.name != TOLD }
    private fun folder(name: String): File? = (held(theirs) + held(ours)).firstOrNull { it.name == name }

    /** Newest first. */
    fun all(): List<Kept> = (held(theirs) + held(ours)).map { Kept(it.name, it.name.toLong(), File(it, TOLD).exists()) }.sortedByDescending { it.atMs }

    /** Only when one couldn't be moved. Then the library's count of good starts would end in deleting it. */
    fun theLibraryHoldsOne(): Boolean = held(theirs).isNotEmpty()

    fun bytes(name: String): Long = folder(name)?.walkTopDown()?.onEnter { !link(it) }?.filter { it.isFile && !link(it) }?.sumOf { it.length() } ?: 0L
    private fun link(f: File) = java.nio.file.Files.isSymbolicLink(f.toPath())

    fun told(name: String) { folder(name)?.let { runCatching { File(it, TOLD).createNewFile() } } }

    /** [name] is brought back when the app starts next, before anything has opened a file. */
    fun ask(name: String): Boolean {
        if (folder(name) == null) return false
        val free = generateSequence(System.currentTimeMillis()) { it + 1 }.first { !File(ours, "$it").exists() && !File(theirs, "$it").exists() }
        return runCatching { ours.mkdirs(); File(ours, WANTED).writeText("$name\t$free") }.isSuccess
    }

    /** False when some of it is still there. */
    fun delete(name: String): Boolean = folder(name)?.let { dev.fonebrew.domain.workspace.files.Trash.gone(it) } ?: true

    /** Call once as the app starts, before anything else. Goes on where it was if the phone went out in the middle. */
    fun atStart() {
        for (it in held(theirs)) { ours.mkdirs(); it.renameTo(File(ours, it.name)) }
        // A second reset takes along what the first one had set aside.
        for (it in held(theirs) + held(ours)) lift(File(it, OURS))
        val wanted = File(ours, WANTED).takeIf { it.isFile } ?: return
        val (name, now) = wanted.readText().split('\t').takeIf { it.size == 2 } ?: listOf("", "")
        val from = folder(name)
        if (from != null && now.toLongOrNull() != null) swap(from, File(ours, now))
        wanted.delete()
    }

    private fun swap(from: File, aside: File) {
        val done = File(aside, MANIFEST)
        if (!done.isFile) {
            aside.mkdirs()
            for (f in data.listFiles().orEmpty()) if (f.name !in STAYS && !f.renameTo(File(aside, f.name))) {
                // It can't be moved, so all goes back where it was and what is set aside stays there.
                insides(aside).forEach { it.renameTo(File(data, it.name)) }
                aside.delete(); return
            }
            runCatching { File(aside, TOLD).createNewFile() }
            done.writeText(insides(aside).joinToString("\n") { it.name })
        }
        for (f in insides(from)) f.renameTo(File(data, f.name))
        if (insides(from).isEmpty()) dev.fonebrew.domain.workspace.files.Trash.gone(from)
        if (insides(aside).isEmpty()) dev.fonebrew.domain.workspace.files.Trash.gone(aside)
    }

    private fun lift(inner: File) {
        for (f in held(inner)) { lift(File(f, OURS)); if (!File(ours, f.name).exists()) { ours.mkdirs(); f.renameTo(File(ours, f.name)) } }
        if (inner.isDirectory && held(inner).isEmpty()) dev.fonebrew.domain.workspace.files.Trash.gone(inner)
    }

    companion object {
        const val THEIRS = "cr_quarantine"
        const val OURS = "set_aside"
        private const val MANIFEST = ".cr_manifest"
        private const val TOLD = ".told"
        private const val WANTED = "wanted"
        private val STAYS = setOf(THEIRS, OURS, "lib", "cache", "code_cache")
    }
}
