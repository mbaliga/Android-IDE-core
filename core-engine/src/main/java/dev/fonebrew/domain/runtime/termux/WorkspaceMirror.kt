package dev.fonebrew.domain.runtime.termux

import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.WorkspaceException
import dev.fonebrew.domain.project.WsWrite
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * Gives a command in Termux a private, per-run copy of a project, and brings the changes back
 * safely. Termux cannot read this app's private storage, so files travel through the RUN_COMMAND
 * channel as bounded base64 chunks of one tar archive that is checksummed before it is unpacked.
 *
 * Properties the audit asked for:
 *  - **Per-run scratch**: `<home>/.fonebrew/work/<32-hex run id>` — a random id per run, so two runs
 *    can never share or delete each other's directory, and an id can never be `.`/`..`/a path.
 *  - **Bounds**: file count, total bytes, per-file bytes and depth are enforced on the bytes actually
 *    read (not on metadata); symlinks are never followed or copied; dependency/build directories
 *    ([EXCLUDED_DIRS]) and `.git` are not mirrored.
 *  - **Conflict-aware write-back**: a changed file is written back only if the local file is still
 *    byte-identical to what was mirrored (compare-and-set on the content digest); a file edited
 *    meanwhile is reported as a conflict and left alone. New files never overwrite; deletions are
 *    applied only if the policy says so AND the local file is unchanged.
 *  - **Lease-aware cleanup**: [touchLease] keeps a `.lease` file fresh while a run is alive;
 *    [collectGarbage] only removes scratch directories whose lease is older than the TTL.
 */
class WorkspaceMirror(
    private val transport: TermuxTransport,
    private val home: String = TermuxPaths.HOME,
    private val sh: String = TermuxPaths.SH,
    private val limits: Limits = Limits(),
) {
    data class Limits(
        val maxFiles: Int = 5_000,
        val maxTotalBytes: Long = 64L * 1024 * 1024,
        val maxFileBytes: Long = 8L * 1024 * 1024,
        val maxDepth: Int = 24,
        val chunkBytes: Int = 120 * 1024,
    )

    data class FileRecord(val sha256: String, val size: Long)
    data class Skip(val path: String, val reason: String)
    data class Mirrored(val runId: String, val scratchDir: String, val files: Map<String, FileRecord>, val skipped: List<Skip>, val totalBytes: Long)

    class MirrorException(message: String) : RuntimeException(message)

    data class WriteBackPolicy(val includeNewFiles: Boolean = true, val applyDeletes: Boolean = false, val maxFileBytes: Long = 8L * 1024 * 1024, val maxTotalBytes: Long = 64L * 1024 * 1024)
    data class WriteBackReport(
        val updated: List<String>, val created: List<String>, val deleted: List<String>,
        val conflicts: List<String>, val skipped: List<Skip>,
    ) { val clean: Boolean get() = conflicts.isEmpty() && skipped.none { it.reason.startsWith("failed") } }

    /** A directory per project that survives between runs (virtualenvs, cargo targets, npm prefixes): the project itself is re-mirrored for every run. */
    fun envDir(projectId: String): String = "$home/.fonebrew/env/" + sha256(projectId.toByteArray()).take(32)

    fun scratchDir(runId: String): String { require(TermuxCorrelation.isValidId(runId)) { "bad run id" }; return "$home/.fonebrew/work/$runId" }

    // ------------------------------------------------------------------ upload

    suspend fun upload(ws: ProjectWorkspace, runId: String = TermuxCorrelation.newId()): Mirrored {
        val scratch = scratchDir(runId)
        val files = LinkedHashMap<String, FileRecord>(); val skipped = ArrayList<Skip>()
        val tar = ByteArrayOutputStream()
        var total = 0L
        walk(ws, "", 0, skipped) { path ->
            if (files.size >= limits.maxFiles) throw MirrorException("the project has more than ${limits.maxFiles} files to mirror; exclude build/dependency directories or run it elsewhere")
            val f = try { ws.read(path, limits.maxFileBytes) } catch (e: WorkspaceException) { skipped += Skip(path, "not copied: ${e.kind.name.lowercase()}"); return@walk }
            if (path.any { it == '\n' || it == '\r' }) { skipped += Skip(path, "not copied: line break in file name"); return@walk }
            if (!TarWriter.fits(path)) { skipped += Skip(path, "not copied: path too long for the archive"); return@walk }
            total += f.bytes.size
            if (total > limits.maxTotalBytes) throw MirrorException("the project is larger than ${limits.maxTotalBytes / (1024 * 1024)} MB to mirror")
            TarWriter.addFile(tar, path, f.bytes)
            files[path] = FileRecord(f.revision, f.bytes.size.toLong())
        }
        TarWriter.finish(tar)
        val bytes = tar.toByteArray()
        val sha = sha256(bytes)
        step(listOf("-c", INIT, "_", scratch), null, "create the scratch directory")
        var off = 0
        while (off < bytes.size) {
            val n = minOf(limits.chunkBytes, bytes.size - off)
            step(listOf("-c", APPEND, "_", scratch), Base64.getEncoder().encodeToString(bytes.copyOfRange(off, off + n)), "transfer files")
            off += n
        }
        val r = step(listOf("-c", EXTRACT, "_", scratch, sha), null, "unpack the files")
        if (!r.stdout.contains("extracted=ok")) throw MirrorException("the files arrived damaged (checksum mismatch); nothing was run")
        return Mirrored(runId, scratch, files, skipped, total)
    }

    private suspend fun walk(ws: ProjectWorkspace, dir: String, depth: Int, skipped: MutableList<Skip>, onFile: suspend (String) -> Unit) {
        if (depth > limits.maxDepth) { skipped += Skip(dir, "not copied: nested deeper than ${limits.maxDepth}"); return }
        for (e in ws.list(dir)) {
            when {
                e.isSymlink -> skipped += Skip(e.path, "not copied: symbolic link")
                e.isDirectory -> if (e.name in EXCLUDED_DIRS) skipped += Skip(e.path, "not copied: excluded directory") else walk(ws, e.path, depth + 1, skipped, onFile)
                else -> onFile(e.path)
            }
        }
    }

    // ------------------------------------------------------------------ write-back

    suspend fun writeBack(ws: ProjectWorkspace, m: Mirrored, policy: WriteBackPolicy = WriteBackPolicy()): WriteBackReport {
        val remote = manifest(m.scratchDir)
        val updated = ArrayList<String>(); val created = ArrayList<String>(); val deleted = ArrayList<String>()
        val conflicts = ArrayList<String>(); val skipped = ArrayList<Skip>()
        var total = 0L
        for ((path, rec) in remote.toSortedMap()) {
            if (path.split('/').any { it in EXCLUDED_DIRS }) continue
            val base = m.files[path]
            if (base != null && base.sha256 == rec.sha256) continue
            if (base == null && !policy.includeNewFiles) continue
            if (rec.size > policy.maxFileBytes) { skipped += Skip(path, "not copied back: ${rec.size} bytes is over the per-file limit"); continue }
            total += rec.size
            if (total > policy.maxTotalBytes) { skipped += Skip(path, "not copied back: total size limit reached"); continue }
            val bytes = try { download(m.scratchDir, path, rec) } catch (e: MirrorException) { skipped += Skip(path, "failed: ${e.message}"); continue }
            val outcome = try {
                if (base != null) ws.write(path, bytes, expectedRevision = base.sha256) else ws.write(path, bytes, createOnly = true)
            } catch (e: WorkspaceException) { skipped += Skip(path, "failed: ${e.kind.name.lowercase()}"); continue }
            when (outcome) {
                is WsWrite.Saved -> if (base != null) updated += path else created += path
                is WsWrite.Conflict -> conflicts += path
            }
        }
        if (policy.applyDeletes) for ((path, base) in m.files) {
            if (path in remote) continue
            val cur = try { ws.revisionOf(path) } catch (_: WorkspaceException) { null } ?: continue
            if (cur == base.sha256) try { ws.delete(path); deleted += path } catch (e: WorkspaceException) { skipped += Skip(path, "failed: ${e.kind.name.lowercase()}") } else conflicts += path
        }
        return WriteBackReport(updated, created, deleted, conflicts, skipped)
    }

    private suspend fun manifest(scratch: String): Map<String, FileRecord> {
        val r = step(listOf("-c", MANIFEST, "_", scratch), null, "list the results")
        val out = LinkedHashMap<String, FileRecord>()
        for (line in r.stdout.lineSequence()) {
            if (!line.startsWith("F ")) continue
            val p = line.split(' ', limit = 5)
            if (p.size != 5 || p[1].length != 64 || p[3] != "x" && p[3] != "-") continue
            val size = p[2].toLongOrNull() ?: continue
            val path = p[4]
            if (path.isEmpty() || path.startsWith("/") || path.split('/').any { it == ".." || it == "." }) continue
            out[path] = FileRecord(p[1], size)
        }
        return out
    }

    private suspend fun download(scratch: String, path: String, rec: FileRecord): ByteArray {
        val out = ByteArrayOutputStream(rec.size.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        var off = 0L
        while (off < rec.size) {
            val want = minOf(limits.chunkBytes.toLong() * 3 / 4, rec.size - off).toInt().coerceAtLeast(1)
            val r = step(listOf("-c", READ, "_", scratch, path, off.toString(), want.toString()), null, "read $path")
            val chunk = try { Base64.getDecoder().decode(r.stdout.trim()) } catch (_: IllegalArgumentException) { throw MirrorException("unreadable data for $path") }
            if (chunk.isEmpty()) throw MirrorException("$path ended early")
            out.write(chunk); off += chunk.size
        }
        val bytes = out.toByteArray()
        if (bytes.size.toLong() != rec.size || sha256(bytes) != rec.sha256) throw MirrorException("$path changed while it was being copied back")
        return bytes
    }

    // ------------------------------------------------------------------ lifecycle

    suspend fun touchLease(runId: String): Boolean = transport.run(TermuxRun(sh, listOf("-c", "touch \"\$1/.lease\"", "_", scratchDir(runId)), timeoutMs = 20_000)).ok

    suspend fun discard(runId: String): Boolean = transport.run(TermuxRun(sh, listOf("-c", "rm -rf -- \"\$1\"", "_", scratchDir(runId)), timeoutMs = 60_000)).ok

    /** Removes scratch directories whose lease is older than [ttlMinutes]. A run that is alive keeps its lease fresh. */
    suspend fun collectGarbage(ttlMinutes: Int): Boolean {
        require(ttlMinutes in 1..(60 * 24 * 30))
        return transport.run(TermuxRun(sh, listOf("-c", GC, "_", "$home/.fonebrew/work", ttlMinutes.toString()), timeoutMs = 60_000)).ok
    }

    private suspend fun step(args: List<String>, stdin: String?, what: String): TermuxRunResult {
        val r = transport.run(TermuxRun(sh, args, stdin = stdin, timeoutMs = 60_000))
        if (r.unreachable != null) throw MirrorException("Termux could not be reached while trying to $what (${r.unreachable})")
        if (!r.ok) throw MirrorException("could not $what (${r.pluginMessage ?: "exit ${r.exitCode}"}: ${r.stderr.take(160)})")
        return r
    }

    companion object {
        /** Never mirrored in either direction: VCS data and the usual dependency/build trees. */
        val EXCLUDED_DIRS = setOf(".git", "node_modules", ".venv", "venv", "__pycache__", ".gradle", "target", ".mypy_cache", ".pytest_cache", ".tox")

        private fun s(t: String) = t.trimIndent().replace('§', '$')
        fun sha256(b: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

        val INIT = s("""set -e; umask 077; mkdir -p "§1"; : > "§1/.fb-upload.tar"; touch "§1/.lease"""")
        val APPEND = s("""base64 -d >> "§1/.fb-upload.tar"""")
        val EXTRACT = s(
            """
            cd "§1" || exit 4
            got="§(sha256sum < .fb-upload.tar | cut -d' ' -f1)"
            if [ "§got" != "§2" ]; then echo "extracted=bad"; exit 0; fi
            tar -xf .fb-upload.tar && rm -f .fb-upload.tar && echo "extracted=ok"
            """,
        )
        val MANIFEST = s(
            """
            cd "§1" || exit 4
            find . -type f ! -name '.lease' ! -name '.fb-*' | sort | head -n 20000 | while IFS= read -r f; do
              h="§(sha256sum < "§f" | cut -d' ' -f1)"; n="§(wc -c < "§f" | tr -d ' ')"; x=-; [ -x "§f" ] && x=x
              printf 'F %s %s %s %s\n' "§h" "§n" "§x" "§{f#./}"
            done
            """,
        )
        /** args: 1 = scratch, 2 = relative path, 3 = byte offset, 4 = byte count. */
        val READ = s("""cd "§1" || exit 4; tail -c +§((§3 + 1)) "./§2" | head -c "§4" | base64 | tr -d '\n'""")
        val GC = s(
            """
            [ -d "§1" ] || exit 0
            for d in "§1"/*; do
              [ -d "§d" ] || continue
              name="§(basename "§d")"
              case "§name" in (*[!0-9a-f]*) continue;; esac
              [ "§{#name}" -eq 32 ] || continue
              if [ -z "§(find "§d/.lease" -mmin -"§2" 2>/dev/null)" ]; then rm -rf -- "§d"; fi
            done
            exit 0
            """,
        )
    }
}

/** A minimal ustar writer (regular files only) — enough for `tar -x` on any Termux. */
object TarWriter {
    fun fits(path: String): Boolean = split(path.toByteArray(Charsets.UTF_8)) != null

    fun addFile(out: ByteArrayOutputStream, path: String, content: ByteArray, mode: Int = 0b110_100_100) {
        val (prefix, name) = split(path.toByteArray(Charsets.UTF_8)) ?: throw IllegalArgumentException("path too long: $path")
        val h = ByteArray(512)
        fun put(off: Int, bytes: ByteArray, max: Int) = System.arraycopy(bytes, 0, h, off, minOf(bytes.size, max))
        fun octal(off: Int, v: Long, width: Int) = put(off, (v.toString(8).padStart(width - 1, '0') + "\u0000").toByteArray(), width)
        put(0, name, 100); octal(100, mode.toLong(), 8); octal(108, 0, 8); octal(116, 0, 8)
        octal(124, content.size.toLong(), 12); octal(136, 0, 12)
        for (i in 148 until 156) h[i] = ' '.code.toByte()
        h[156] = '0'.code.toByte()
        put(257, "ustar\u0000".toByteArray(), 6); put(263, "00".toByteArray(), 2)
        put(345, prefix, 155)
        val sum = h.sumOf { it.toInt() and 0xff }
        put(148, (sum.toString(8).padStart(6, '0') + "\u0000 ").toByteArray(), 8)
        out.write(h); out.write(content)
        val pad = (512 - content.size % 512) % 512
        if (pad > 0) out.write(ByteArray(pad))
    }

    fun finish(out: ByteArrayOutputStream) = out.write(ByteArray(1024))

    /** (prefix, name) with name ≤ 100 bytes and prefix ≤ 155, split at a '/'; null when impossible. */
    private fun split(p: ByteArray): Pair<ByteArray, ByteArray>? {
        if (p.size <= 100) return ByteArray(0) to p
        for (i in p.indices.reversed()) if (p[i] == '/'.code.toByte() && i <= 155 && p.size - i - 1 <= 100 && p.size - i - 1 > 0) return p.copyOfRange(0, i) to p.copyOfRange(i + 1, p.size)
        return null
    }
}
