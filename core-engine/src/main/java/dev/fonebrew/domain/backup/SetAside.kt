// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import java.io.File

/**
 * What the crash screen's "Reset" moved out of the way. The crash library drops it after two good starts, and only its
 * own screen could bring it back. That is somebody's whole work, so here it stays until they say what becomes of it,
 * and bringing one back puts what is there now aside in its place: nothing is ever thrown away by a change of mind.
 *
 * [data] is the app's own folder. The library keeps its newest in [THEIRS]; older ones are moved to [OURS] so that its
 * "Restore", which clears its folder afterwards, can't take them along.
 */
class SetAside(private val data: File) {
    data class Kept(val name: String, val atMs: Long)

    private val theirs = File(data, THEIRS)
    private val ours = File(data, OURS)

    private fun held(root: File): List<File> = root.listFiles().orEmpty().filter { it.isDirectory && it.name.toLongOrNull() != null && insides(it).isNotEmpty() }
    private fun insides(f: File): List<File> = f.listFiles().orEmpty().filter { it.name != MANIFEST }
    private fun folder(name: String): File? = (held(theirs) + held(ours)).firstOrNull { it.name == name }

    /** Newest first. */
    fun all(): List<Kept> = (held(theirs) + held(ours)).map { Kept(it.name, it.name.toLong()) }.sortedByDescending { it.atMs }

    /** While the library still holds one, its count of good starts would end in deleting it. */
    fun theLibraryHoldsOne(): Boolean = held(theirs).isNotEmpty()

    fun bytes(name: String): Long = folder(name)?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    /** [name] is brought back when the app starts next, before anything has opened a file. */
    fun ask(name: String): Boolean {
        if (folder(name) == null) return false
        val free = generateSequence(System.currentTimeMillis()) { it + 1 }.first { !File(ours, "$it").exists() && !File(theirs, "$it").exists() }
        return runCatching { ours.mkdirs(); File(ours, WANTED).writeText("$name\t$free") }.isSuccess
    }

    fun delete(name: String) { folder(name)?.let { dev.fonebrew.domain.workspace.files.Trash.gone(it) } }

    /** Call once as the app starts, before anything else. Goes on where it was if the phone went out in the middle. */
    fun atStart() {
        for (old in held(theirs).sortedByDescending { it.name.toLong() }.drop(1)) { ours.mkdirs(); old.renameTo(File(ours, old.name)) }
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
            done.writeText(insides(aside).joinToString("\n") { it.name })
        }
        for (f in insides(from)) {
            val to = File(data, f.name)
            // An earlier one that was set aside together with the rest joins the others.
            if (f.name == OURS && to.isDirectory) f.listFiles().orEmpty().forEach { it.renameTo(File(to, it.name)) } else f.renameTo(to)
        }
        if (insides(from).all { it.name == OURS && it.list().isNullOrEmpty() }) dev.fonebrew.domain.workspace.files.Trash.gone(from)
        if (insides(aside).isEmpty()) dev.fonebrew.domain.workspace.files.Trash.gone(aside)
    }

    companion object {
        const val THEIRS = "cr_quarantine"
        const val OURS = "set_aside"
        private const val MANIFEST = ".cr_manifest"
        private const val WANTED = "wanted"
        private val STAYS = setOf(THEIRS, OURS, "lib", "cache", "code_cache")
    }
}
