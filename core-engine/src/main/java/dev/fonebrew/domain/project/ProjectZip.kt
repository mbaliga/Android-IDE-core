package dev.fonebrew.domain.project

import dev.fonebrew.domain.gitcore.GitConfig
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * A whole project as one zip: its files and its Git history, laid out as a computer would have them, under
 * one folder with the project's name. Any unzip tool opens it, and Git works on what comes out.
 *
 * Reading one is reading a stranger's file. A name that could lead anywhere else stops it, and of `.git`
 * only what is history comes in: hooks and settings can make Git on another machine run something.
 */
object ProjectZip {
    private const val MAX_BYTES = 4L * 1024 * 1024 * 1024
    private const val MAX_FILES = 200_000
    /** Marks a file that may be run, where a zip made on a phone has no other place for it. */
    private val RUNS = byteArrayOf(0x46, 0x42, 1, 0, 'x'.code.toByte())

    /** [links] were left out: a link means nothing away from the folder it was made in. */
    data class Saved(val files: Int, val links: Int)

    fun write(dir: File, name: String, out: OutputStream, goOn: () -> Unit = {}): Saved {
        var files = 0; var links = 0
        ZipOutputStream(out.buffered()).use { zip ->
            fun walk(at: File, under: String) {
                val inside = at.listFiles().orEmpty().sortedBy { it.name }
                if (inside.isEmpty()) { zip.putNextEntry(ZipEntry("$under/")); zip.closeEntry() }
                for (f in inside) {
                    goOn()
                    val path = "$under/${f.name}"
                    when {
                        Files.isSymbolicLink(f.toPath()) -> links++
                        f.isDirectory -> walk(f, path)
                        f.isFile -> {
                            zip.putNextEntry(ZipEntry(path).apply { time = f.lastModified(); if (f.canExecute()) extra = RUNS })
                            f.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry(); files++
                        }
                    }
                }
            }
            walk(dir, folderName(name))
        }
        return Saved(files, links)
    }

    /**
     * Unpacks into [dir], which must not exist yet, and returns the folder's name in the zip. Whatever goes
     * wrong, nothing is left behind.
     */
    fun read(input: InputStream, dir: File, goOn: () -> Unit = {}): String {
        check(!dir.exists()) { "there is something there already" }
        dir.mkdirs()
        try {
            val root = dir.canonicalFile
            var top: String? = null
            var left = MAX_BYTES; var files = 0
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    goOn()
                    val e = zip.nextEntry ?: break
                    val parts = e.name.replace('\\', '/').trimEnd('/').split('/')
                    if (parts.any { it.isEmpty() || it == "." || it == ".." || '\u0000' in it }) throw IOException("That file has a name in it that leads outside the project.")
                    if (top == null) top = parts[0] else if (top != parts[0]) throw IOException("That zip isn't one project. A project's files are all in one folder.")
                    val path = parts.drop(1)
                    if (path.isEmpty()) { if (!e.isDirectory) throw IOException("That zip isn't one project. A project's files are all in one folder."); continue }
                    // On a phone's shared storage .GIT and .git are one folder, so both are taken for it.
                    val git = path.indexOfFirst { it.equals(".git", ignoreCase = true) }
                    if (git >= 0 && !isHistory(path.drop(git + 1))) continue
                    val to = path.fold(root) { d, n -> File(d, n) }
                    if (!to.canonicalPath.startsWith(root.path + File.separator)) throw IOException("That file has a name in it that leads outside the project.")
                    if (e.isDirectory) { to.mkdirs(); continue }
                    if (++files > MAX_FILES) throw IOException("That zip holds far more files than a project does.")
                    to.parentFile?.mkdirs()
                    to.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = zip.read(buf); if (n < 0) break
                            left -= n; if (left < 0) throw IOException("That zip is far larger than a project should be.")
                            o.write(buf, 0, n)
                        }
                    }
                    if (git >= 0 && path.last() == "config") to.writeText(plainConfig(to.readText()))
                    if (e.extra?.let { x -> x.size >= RUNS.size && x.take(RUNS.size) == RUNS.toList() } == true) to.setExecutable(true)
                }
            }
            return top ?: throw IOException("That zip is empty, or isn't a zip.")
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** [inGit] is a path inside `.git`. Objects kept elsewhere are left out too: that names a place on another machine. */
    private fun isHistory(inGit: List<String>): Boolean = inGit.none { it.equals("hooks", ignoreCase = true) } && inGit.lastOrNull() != "alternates" && inGit.lastOrNull() != "config.worktree"

    private val KEPT = mapOf(
        "core" to setOf("repositoryformatversion", "filemode", "bare", "ignorecase", "logallrefupdates"),
        "extensions" to setOf("objectformat"),
        "remote" to setOf("url", "fetch"),
        "branch" to setOf("remote", "merge"),
        "submodule" to setOf("url", "active"),
    )

    /** The settings that say what the repository is and where it goes, and none that name a program or a sign-in. */
    fun plainConfig(text: String): String {
        val from = GitConfig.parseText(text)
        val to = GitConfig.empty()
        for (e in from.all()) if (e.key in KEPT[e.section].orEmpty() && !e.value.startsWith("ext::")) to.set(e.section, e.sub, e.key, e.value.replace(Regex("^(https?://)[^/@]*@"), "$1"))
        return to.toText()
    }

    /** A name every system takes for a folder. */
    fun folderName(name: String): String = name.map { if (it.isLetterOrDigit() || it in " ._-") it else '-' }.joinToString("").trim(' ', '.').ifEmpty { "project" }
}
