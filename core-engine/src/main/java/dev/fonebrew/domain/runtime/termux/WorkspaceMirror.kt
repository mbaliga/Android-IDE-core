package dev.fonebrew.domain.runtime.termux

import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.WorkspaceException
import dev.fonebrew.domain.project.WsEntry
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
 *    applied only if the policy says so AND the local file is unchanged AND Termux has said of that very
 *    file that it is gone AND everything new came back, so half a rename never loses a file.
 *  - **The executable bit travels both ways**, so a script like `gradlew` can be run in the copy.
 *  - **What a project installs is kept** ([KEPT_DIRS]): it is far too large to carry over, and a run that
 *    installs something is only worth it if the next run finds it. Each such folder lives in [envDir] and is
 *    MOVED into the copy before a run and out of it afterwards (npm replaces a link to one with a new, empty
 *    folder). A `node_modules` is dropped when the lock file it was installed from has changed since.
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

    data class FileRecord(val sha256: String, val size: Long, val executable: Boolean = false)
    data class Skip(val path: String, val reason: String)
    data class Mirrored(
        val runId: String, val scratchDir: String, val files: Map<String, FileRecord>, val skipped: List<Skip>, val totalBytes: Long,
        /** Folders of installed packages that an earlier run left and this copy now has, such as `node_modules`. */
        val brought: Set<String> = emptySet(),
    )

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
        walk(ws, "", 0, skipped) { entry ->
            val path = entry.path
            if (files.size >= limits.maxFiles) throw MirrorException("This project has more than ${limits.maxFiles} files, which is more than can be copied to Termux for each run. Take out folders that can be made again, such as dist or build, and try again.")
            val f = try { ws.read(path, limits.maxFileBytes) } catch (e: WorkspaceException) { skipped += Skip(path, "not copied: ${e.kind.name.lowercase()}"); return@walk }
            if (path.any { it == '\n' || it == '\r' }) { skipped += Skip(path, "not copied: line break in file name"); return@walk }
            if (!TarWriter.fits(path)) { skipped += Skip(path, "not copied: path too long for the archive"); return@walk }
            total += f.bytes.size
            if (total > limits.maxTotalBytes) throw MirrorException("This project is larger than ${limits.maxTotalBytes / (1024 * 1024)} MB, which is more than can be copied to Termux for each run. Take large files out of it and try again.")
            TarWriter.addFile(tar, path, f.bytes, if (entry.executable) TarWriter.RUNS else TarWriter.PLAIN)
            files[path] = FileRecord(f.revision, f.bytes.size.toLong(), entry.executable)
        }
        TarWriter.finish(tar)
        val bytes = tar.toByteArray()
        val sha = sha256(bytes)
        step(listOf("-c", INIT, "_", scratch), null, "make a folder for the run")
        var off = 0
        while (off < bytes.size) {
            val n = minOf(limits.chunkBytes, bytes.size - off)
            step(listOf("-c", APPEND, "_", scratch), Base64.getEncoder().encodeToString(bytes.copyOfRange(off, off + n)), "take the project's files")
            off += n
        }
        val r = step(listOf("-c", EXTRACT, "_", scratch, sha), null, "unpack the project's files")
        if (!r.stdout.contains("extracted=ok")) throw MirrorException("The project's files arrived in Termux damaged, so nothing was run. Try again.")
        val b = step(listOf("-c", BRING, "_", scratch, envDir(ws.projectId)), null, "bring in what the project had installed", timeoutMs = 300_000)
        val brought = b.stdout.lineSequence().filter { it.startsWith("brought=") }.map { it.removePrefix("brought=") }.toSet()
        return Mirrored(runId, scratch, files, skipped, total, brought)
    }

    private suspend fun walk(ws: ProjectWorkspace, dir: String, depth: Int, skipped: MutableList<Skip>, onFile: suspend (WsEntry) -> Unit) {
        if (depth > limits.maxDepth) { skipped += Skip(dir, "not copied: nested deeper than ${limits.maxDepth}"); return }
        for (e in ws.list(dir)) {
            when {
                e.isSymlink -> skipped += Skip(e.path, "not copied: symbolic link")
                e.isDirectory -> if (e.name in EXCLUDED_DIRS) skipped += Skip(e.path, "not copied: excluded directory") else walk(ws, e.path, depth + 1, skipped, onFile)
                else -> onFile(e)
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
            if (base != null && base.sha256 == rec.sha256) {
                if (base.executable == rec.executable) continue
                // Only whether it may be run has changed, as after chmod.
                if (ws.revisionOf(path) != base.sha256) conflicts += path
                else try { ws.setExecutable(path, rec.executable); updated += path } catch (e: WorkspaceException) { skipped += Skip(path, "failed: ${e.kind.name.lowercase()}") }
                continue
            }
            if (base == null && !policy.includeNewFiles) continue
            // It is here already, from a time the app was closed while it was copying.
            if (try { ws.revisionOf(path) } catch (_: WorkspaceException) { null } == rec.sha256) {
                if (rec.executable != (base?.executable ?: false)) try { ws.setExecutable(path, rec.executable) } catch (_: WorkspaceException) { }
                if (base != null) updated += path else created += path
                continue
            }
            if (rec.size > policy.maxFileBytes) { skipped += Skip(path, "not copied back: ${rec.size} bytes is over the per-file limit"); continue }
            total += rec.size
            if (total > policy.maxTotalBytes) { skipped += Skip(path, "not copied back: total size limit reached"); continue }
            val bytes = try { download(m.scratchDir, path, rec) } catch (e: MirrorException) { skipped += Skip(path, "failed: ${e.message}"); continue }
            val outcome = try {
                (if (base != null) ws.write(path, bytes, expectedRevision = base.sha256) else ws.write(path, bytes, createOnly = true))
                    .also { if (it is WsWrite.Saved && rec.executable != (base?.executable ?: false)) ws.setExecutable(path, rec.executable) }
            } catch (e: WorkspaceException) { skipped += Skip(path, "failed: ${e.kind.name.lowercase()}"); continue }
            when (outcome) {
                is WsWrite.Saved -> if (base != null) updated += path else created += path
                is WsWrite.Conflict -> conflicts += path
            }
        }
        if (policy.applyDeletes) {
            val gone = gone(m.scratchDir, m.files.keys.filter { it !in remote })
            val allCame = skipped.isEmpty()
            for (path in gone) {
                val cur = try { ws.revisionOf(path) } catch (_: WorkspaceException) { null } ?: continue
                when {
                    !allCame -> skipped += Skip(path, NOT_DELETED)
                    cur != m.files.getValue(path).sha256 -> conflicts += path
                    else -> try { ws.delete(path); deleted += path } catch (e: WorkspaceException) { skipped += Skip(path, "failed: ${e.kind.name.lowercase()}") }
                }
            }
            // A folder that was deleted as a whole goes here too, if nothing else is in it.
            val folders = deleted.flatMap { p -> generateSequence(p.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() }.toList() }.distinct()
            for (d in gone(m.scratchDir, folders).sortedByDescending { it.length }) try { ws.delete(d) } catch (_: WorkspaceException) { }
        }
        return WriteBackReport(updated, created, deleted, conflicts, skipped)
    }

    /** What the command left behind differently from how it found it, only looked at. For a run whose files stay there. */
    suspend fun changed(m: Mirrored): List<String> {
        val remote = manifest(m.scratchDir)
        return (remote.filter { (p, r) -> p.split('/').none { it in EXCLUDED_DIRS } && m.files[p] != r }.keys + (m.files.keys - remote.keys)).sorted()
    }

    /** Which of [paths] Termux says are really gone. Not being in a list is no proof: a link may stand there now. */
    private suspend fun gone(scratch: String, paths: List<String>): List<String> {
        val out = ArrayList<String>()
        var from = 0
        while (from < paths.size) {
            var to = from; var size = 0
            while (to < paths.size && (to == from || size + paths[to].length < limits.chunkBytes / 4)) { size += paths[to].length + 1; to++ }
            val part = paths.subList(from, to)
            val said = step(listOf("-c", GONE, "_", scratch), part.joinToString("\n", postfix = "\n"), "say which files were deleted").stdout.lineSequence().filter { it.startsWith("G ") }.map { it.drop(2) }.toSet()
            out += part.filter { it in said }
            from = to
        }
        return out
    }

    private suspend fun manifest(scratch: String): Map<String, FileRecord> {
        // Termux gives back no more than 100 KB at once, so a long list is fetched piece by piece like any file.
        val (sha, bytes) = step(listOf("-c", MANIFEST, "_", scratch), null, "list the files", timeoutMs = 300_000).stdout.trim().split(' ').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1)?.toLongOrNull() ?: throw MirrorException("The list of files from Termux arrived damaged.")) }
        val list = if (bytes == 0L) "" else download(scratch, LIST, FileRecord(sha, bytes)).decodeToString()
        val out = LinkedHashMap<String, FileRecord>()
        for (line in list.lineSequence()) {
            if (!line.startsWith("F ")) continue
            val p = line.split(' ', limit = 5)
            if (p.size != 5 || p[1].length != 64 || p[3] != "x" && p[3] != "-") continue
            val size = p[2].toLongOrNull() ?: continue
            val path = p[4]
            if (path.isEmpty() || path.startsWith("/") || path.split('/').any { it == ".." || it == "." }) continue
            out[path] = FileRecord(p[1], size, p[3] == "x")
        }
        return out
    }

    private suspend fun download(scratch: String, path: String, rec: FileRecord): ByteArray {
        val out = ByteArrayOutputStream(rec.size.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        var off = 0L
        while (off < rec.size) {
            val want = minOf(limits.chunkBytes.toLong() * 3 / 4, rec.size - off).toInt().coerceAtLeast(1)
            val r = step(listOf("-c", READ, "_", scratch, path, off.toString(), want.toString()), null, "read $path")
            val chunk = try { Base64.getDecoder().decode(r.stdout.trim()) } catch (_: IllegalArgumentException) { throw MirrorException("$path arrived damaged") }
            if (chunk.isEmpty()) throw MirrorException("$path ended early")
            out.write(chunk); off += chunk.size
        }
        val bytes = out.toByteArray()
        if (bytes.size.toLong() != rec.size || sha256(bytes) != rec.sha256) throw MirrorException("$path changed while it was being copied back")
        return bytes
    }

    // ------------------------------------------------------------------ lifecycle

    suspend fun touchLease(runId: String): Boolean = transport.run(TermuxRun(sh, listOf("-c", "touch \"\$1/.lease\"", "_", scratchDir(runId)), timeoutMs = 20_000)).ok

    /**
     * Puts what the run had installed back into the project's own place, for the next run. Called when the command
     * has ended, however it ended: an install is worth keeping even when the tests after it failed.
     */
    suspend fun keepInstalled(runId: String): Boolean = transport.run(TermuxRun(sh, listOf("-c", KEEP, "_", scratchDir(runId)), timeoutMs = 300_000)).ok

    suspend fun discard(runId: String): Boolean = transport.run(TermuxRun(sh, listOf("-c", "rm -rf -- \"\$1\"", "_", scratchDir(runId)), timeoutMs = 60_000)).ok

    /**
     * Removes scratch directories whose lease is older than [ttlMinutes]. A run that is alive keeps its lease fresh.
     * What an abandoned run had installed goes back to its project first, unless a later run has put something there.
     */
    suspend fun collectGarbage(ttlMinutes: Int): Boolean {
        require(ttlMinutes in 1..(60 * 24 * 30))
        return transport.run(TermuxRun(sh, listOf("-c", GC, "_", "$home/.fonebrew/work", ttlMinutes.toString()), timeoutMs = 300_000)).ok
    }

    private suspend fun step(args: List<String>, stdin: String?, what: String, timeoutMs: Long = 60_000): TermuxRunResult {
        val r = transport.run(TermuxRun(sh, args, stdin = stdin, timeoutMs = timeoutMs))
        if (r.unreachable != null) throw MirrorException("Termux could not be reached to $what. It said: ${r.unreachable.trimEnd('.')}.")
        if (!r.ok) throw MirrorException("Termux couldn't $what. " + (r.pluginMessage ?: r.stderr.trim().take(160)).ifBlank { "It gave no reason" }.trimEnd('.') + ".")
        return r
    }

    companion object {
        /** Never mirrored in either direction: VCS data and the usual dependency/build trees. */
        val EXCLUDED_DIRS = setOf(".git", "node_modules", ".venv", "venv", "__pycache__", ".gradle", "target", ".mypy_cache", ".pytest_cache", ".tox")

        /** Of those, the ones that hold what somebody installed for the project. */
        val KEPT_DIRS = listOf("node_modules", ".venv", "venv")

        private const val LIST = ".fb-list"
        const val NOT_DELETED = "not deleted here, because not everything new could be brought back"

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
            find . -type d \( @EXCLUDED@ \) -prune -o -type f ! -name '.lease' ! -name '.fb-*' -print | sort | head -n 20000 | while IFS= read -r f; do
              h="§(sha256sum < "§f" | cut -d' ' -f1)"; n="§(wc -c < "§f" | tr -d ' ')"; x=-; [ -x "§f" ] && x=x
              printf 'F %s %s %s %s\n' "§h" "§n" "§x" "§{f#./}"
            done > @LIST@
            printf '%s %s\n' "§(sha256sum < @LIST@ | cut -d' ' -f1)" "§(wc -c < @LIST@ | tr -d ' ')"
            """,
        ).replace("@EXCLUDED@", names(EXCLUDED_DIRS)).replace("@LIST@", LIST)

        /** Names one per line on stdin; gives back those where nothing stands any more. */
        val GONE = s(
            """
            cd "§1" && [ -f .lease ] || exit 4
            while IFS= read -r f; do if [ ! -e "./§f" ] && [ ! -L "./§f" ]; then printf 'G %s\n' "§f"; fi; done
            """,
        )

        private fun names(dirs: Collection<String>) = dirs.joinToString(" -o ") { "-name '$it'" }

        /**
         * What a folder of packages was installed from: the lock files beside it, or package.json where there are none.
         * A Python environment has no such file, and pip puts right what is missing, so it is kept as it is.
         */
        private val STAMP = s(
            """
            stamp() {
              case "§2" in (*node_modules) ;; (*) echo python; return;; esac
              ( cd "§1/§{2%node_modules}" 2>/dev/null || exit 0
                set --; for f in package-lock.json npm-shrinkwrap.json yarn.lock pnpm-lock.yaml bun.lock; do [ -f "§f" ] && set -- "§@" "§f"; done
                [ "§#" -gt 0 ] || set -- package.json
                cat "§@" 2>/dev/null | sha256sum | cut -d' ' -f1 )
            }
            """,
        )

        /**
         * args: 1 = scratch, 2 = the project's own place. For each folder `deps/<path>` kept there, `<path>.stamp` says
         * what it was installed from and `<path>.at` which copy had it last. One that another run has in use is copied.
         */
        val BRING = STAMP + "\n" + s(
            """
            cd "§1" || exit 4
            printf '%s\n' "§2" > .fb-env
            find . -type f \( -name package.json -o -name package-lock.json -o -name npm-shrinkwrap.json -o -name yarn.lock -o -name pnpm-lock.yaml -o -name bun.lock \) | while IFS= read -r f; do
              d="§{f#./}"; case "§d" in (*/*) d="§{d%/*}/";; (*) d="";; esac
              printf '%s %s\n' "§(stamp "§1" "§{d}node_modules")" "§{d}node_modules"
            done | sort -u > .fb-from
            k="§2/deps"; [ -d "§k" ] || exit 0
            (cd "§k" && find . -type d \( @KEPT@ \) -prune -o -type f -name '*.stamp' -print) | while IFS= read -r f; do
              p="§{f#./}"; p="§{p%.stamp}"; case "§p" in (*/*) d="§{p%/*}";; (*) d=.;; esac
              { [ -d "§1/§d" ] && [ ! -e "§1/§p" ]; } || continue
              at="§(cat "§k/§p.at" 2>/dev/null)"
              if ! grep -qxF "§(stamp "§1" "§p")" "§k/§f"; then rm -rf "§k/§p" "§k/§p.stamp" "§k/§p.at"; continue; fi
              if [ -d "§k/§p" ]; then mv "§k/§p" "§1/§p" || continue
              elif [ -n "§at" ] && [ -d "§at/§p" ]; then
                if [ -n "§(find "§at/.lease" -mmin -10 2>/dev/null)" ]; then cp -RPp "§at/§p" "§1/§p" || { rm -rf "§1/§p"; continue; }
                else mv "§at/§p" "§1/§p" || continue; fi
              else continue; fi
              printf '%s\n' "§1" > "§k/§p.at"
              case "§p" in (*node_modules) ;; (*)
                # a Python environment writes its own address into its scripts, and it has just moved
                for x in "§1/§p"/bin/*; do
                  if [ -f "§x" ] && [ ! -L "§x" ] && grep -qF "§at/" "§x" 2>/dev/null; then sed -i "s#§at/#§1/#g" "§x"; fi
                done;; esac
              echo "brought=§p"
            done
            """,
        ).replace("@KEPT@", names(KEPT_DIRS))

        /** args: 1 = scratch, 2 = anything to leave alone what is kept already. Says which are kept. */
        private val KEEP_ONE = STAMP + "\n" + s(
            """
            keep() (
              cd "§1" 2>/dev/null || exit 0
              e="§(cat .fb-env 2>/dev/null)"; [ -n "§e" ] || exit 0
              k="§e/deps"
              find . -type d \( @KEPT@ \) -prune -print | while IFS= read -r f; do
                p="§{f#./}"
                if [ -n "§2" ] && [ -e "§k/§p" ]; then continue; fi
                case "§p" in (*/*) mkdir -p "§k/§{p%/*}";; (*) mkdir -p "§k";; esac
                now="§(stamp "§1" "§p")"
                # the folder may have been installed from lock files this same run wrote, and they may not come back
                was="§(while IFS=' ' read -r h q; do [ "§q" = "§p" ] && echo "§h"; done < .fb-from 2>/dev/null)"
                rm -rf "§k/§p.old"; [ -e "§k/§p" ] && mv "§k/§p" "§k/§p.old"
                if mv "§1/§p" "§k/§p"; then printf '%s\n%s\n' "§now" "§was" > "§k/§p.stamp"; printf '%s\n' "§1" > "§k/§p.at"; echo "kept=§p"; rm -rf "§k/§p.old"
                else [ -e "§k/§p.old" ] && mv "§k/§p.old" "§k/§p"; fi
              done
            )
            """,
        ).replace("@KEPT@", names(KEPT_DIRS))
        val KEEP = KEEP_ONE + "\nkeep \"\$1\" \"\"\nexit 0"

        /** args: 1 = scratch, 2 = relative path, 3 = byte offset, 4 = byte count. */
        val READ = s("""cd "§1" || exit 4; tail -c +§((§3 + 1)) "./§2" | head -c "§4" | base64 | tr -d '\n'""")
        val GC = KEEP_ONE + "\n" + s(
            """
            [ -d "§1" ] || exit 0
            for d in "§1"/*; do
              [ -d "§d" ] || continue
              name="§(basename "§d")"
              case "§name" in (*[!0-9a-f]*) continue;; esac
              [ "§{#name}" -eq 32 ] || continue
              if [ -z "§(find "§d/.lease" -mmin -"§2" 2>/dev/null)" ]; then keep "§d" only-if-none; rm -rf -- "§d"; fi
            done
            exit 0
            """,
        )
    }
}

/** A minimal ustar writer (regular files only) — enough for `tar -x` on any Termux. */
object TarWriter {
    fun fits(path: String): Boolean = split(path.toByteArray(Charsets.UTF_8)) != null

    const val PLAIN = 0b110_100_100
    const val RUNS = 0b111_101_101

    fun addFile(out: ByteArrayOutputStream, path: String, content: ByteArray, mode: Int = PLAIN) {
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
