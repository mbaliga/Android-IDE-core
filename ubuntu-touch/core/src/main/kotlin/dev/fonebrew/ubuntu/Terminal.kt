// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import dev.fonebrew.data.remote.Tools
import dev.fonebrew.di.AppContainer
import dev.fonebrew.domain.remote.ExecRequest
import dev.fonebrew.domain.remote.Identity
import dev.fonebrew.domain.remote.RemoteTransport
import dev.fonebrew.domain.remote.Trust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/**
 * A line terminal: a shell that stays open, spoken to through pipes. Ubuntu Touch gives a confined app no
 * terminal device, so programs that draw on the whole screen don't work in it. Another computer runs
 * each line over SSH.
 */
class Terminal(private val c: AppContainer, private val scope: CoroutineScope, private val home: File) {
    data class State(val place: String = PHONE, val cwd: String = "~", val running: Boolean = false, val turn: Int = 0)

    val state = MutableStateFlow(State())
    /** What was written since the last state; the window adds it to what it shows. */
    val said = MutableSharedFlow<String>(extraBufferCapacity = 4_096)
    private val text = StringBuilder()
    private var shell: Process? = null
    private var there: RemoteTransport? = null
    private var thereCwd: String? = null
    private var job: Job? = null
    private val mark = "\u0001" + UUID.randomUUID().toString().take(8)

    fun words(): String = synchronized(text) { text.toString() }
    private fun put(s: String) {
        val plain = ESCAPES.replace(s, "").replace("\r\n", "\n").replace('\r', '\n')
        if (plain.isEmpty()) return
        synchronized(text) { text.append(plain); if (text.length > MOST) text.delete(0, text.length - MOST) }
        said.tryEmit(plain)
    }

    fun place(id: String) {
        stop(); close()
        if (id != PHONE && c.remoteHostStore.hosts.value.none { it.alias == id }) say("That computer isn't saved any more.")
        put("\n[${if (id == PHONE) "This phone" else id}]\n")
        state.value = State(place = id, turn = state.value.turn + 1)
    }

    fun run(line: String) {
        if (state.value.running) {
            // What is typed while something runs is for the thing that runs.
            shell?.takeIf { state.value.place == PHONE }?.let { p -> runCatching { p.outputStream.apply { write((line + "\n").toByteArray()); flush() } } }
            put("$line\n")
            return
        }
        if (line.isBlank()) return
        put("${state.value.cwd} $ $line\n")
        if (state.value.place == PHONE) here(line) else far(line)
    }

    private fun here(line: String) {
        val p = shell?.takeIf { it.isAlive } ?: open()
        state.value = state.value.copy(running = true)
        // After the line the shell says how it ended and where it is; that line is ours and isn't shown.
        p.outputStream.apply { write("$line\nprintf '\\n$mark %s %s\\n' \"\$?\" \"\$PWD\"\n".toByteArray()); flush() }
    }

    private fun open(): Process {
        home.mkdirs()
        val p = Tools.group(Tools.shell).directory(home).redirectErrorStream(true).also { it.environment()["HOME"] = home.path }.start()
        shell = p
        // Stopping what runs reaches the shell too. It lets that pass, and what it starts does not.
        p.outputStream.apply { write("trap : TERM\n".toByteArray()); flush() }
        scope.launch(Dispatchers.IO) {
            val r = p.inputStream.reader()
            val buf = CharArray(4_096)
            var held = ""
            runCatching {
                while (true) {
                    val n = r.read(buf); if (n < 0) break
                    held += String(buf, 0, n)
                    while (true) {
                        val at = held.indexOf("\n$mark ")
                        if (at < 0) break
                        val end = held.indexOf('\n', at + 1); if (end < 0) break
                        val (code, dir) = held.substring(at + mark.length + 2, end).split(' ', limit = 2)
                        put(held.substring(0, at).let { if (it.isEmpty() || it.endsWith("\n")) it else it + "\n" })
                        if (code != "0") put("[ended with $code]\n")
                        held = held.substring(end + 1)
                        if (shell === p) state.value = state.value.copy(running = false, cwd = short(dir), turn = state.value.turn + 1)
                    }
                    // Keep back only what could still be the start of our own line.
                    val at = held.lastIndexOf('\n').let { i -> if (i >= 0 && "\n$mark ".startsWith(held.substring(i).take(mark.length + 2))) i else held.length }
                    if (held.indexOf("\n$mark ") < 0) { put(held.substring(0, at)); held = held.substring(at) }
                }
            }
            if (shell === p) { shell = null; state.value = state.value.copy(running = false, cwd = "~", turn = state.value.turn + 1) }
        }
        return p
    }

    private fun short(dir: String): String = c.projectRegistry.projects.value.firstOrNull { dir.startsWith(c.projectRegistry.directoryOf(it).path) }
        ?.let { it.name + dir.removePrefix(c.projectRegistry.directoryOf(it).path) } ?: dir.replace(home.path, "~")

    private fun far(line: String) {
        val host = c.remoteHostStore.hosts.value.firstOrNull { it.alias == state.value.place } ?: say("That computer isn't saved any more.")
        state.value = state.value.copy(running = true)
        job = scope.launch {
            try {
                val t = there ?: c.newSshTransport().also { t ->
                    val key = t.connect(host)
                    if (c.remoteHostStore.knownHosts.value.classify(host, key) !is Trust.Vetted) { t.close(); say("${host.alias} shows a different key than before. It may not be the same computer, so nothing was sent.") }
                    val s = c.remoteHostStore.hostSecret(host.alias) ?: say("There is no password for ${host.alias}. Add it again in Settings, Dev.")
                    t.authenticate(if (s.isKey) Identity.PublicKey(s.id) else Identity.Password(s.id))
                    there = t
                }
                val tail = StringBuilder()
                val r = t.exec(ExecRequest("$line\nfb=\$?; printf '\\n$mark %s\\n' \"\$PWD\"; exit \$fb", cwd = thereCwd)) { chunk ->
                    synchronized(tail) { tail.append(String(chunk.bytes)); val at = tail.indexOf("\n$mark "); val upTo = if (at >= 0) at else (tail.length - mark.length - 2).coerceAtLeast(0); put(tail.substring(0, upTo)); tail.delete(0, upTo) }
                }
                val left = tail.toString()
                val at = left.indexOf("\n$mark ")
                put(if (at >= 0) left.substring(0, at) + "\n" else left)
                if (at >= 0) thereCwd = left.substring(at + mark.length + 2).trim()
                if (r.exitCode != 0) put("[ended with ${r.exitCode}]\n")
            } catch (e: CancellationException) { put("\n[stopped]\n"); there?.let { runCatching { it.close() } }; there = null; throw e } catch (e: Exception) {
                there?.let { runCatching { it.close() } }; there = null
                put("${(e as? Say)?.sentence ?: "It didn't work: ${e.message}"}\n")
            } finally {
                state.value = state.value.copy(running = false, cwd = thereCwd ?: "~", turn = state.value.turn + 1)
            }
        }
    }

    /** Stops what runs, and keeps the shell. */
    fun stop() {
        job?.cancel()
        val p = shell?.takeIf { state.value.running } ?: return
        val turn = state.value.turn
        scope.launch(Dispatchers.IO) {
            Tools.signal(p, "TERM")
            delay(2_000)
            // Something that won't stop goes with its shell. The next line starts a new one.
            if (shell === p && state.value.running && state.value.turn == turn) { Tools.signal(p, "KILL"); p.destroyForcibly() }
        }
    }
    fun clear() { synchronized(text) { text.clear() }; state.value = state.value.copy(turn = state.value.turn + 1) }
    private fun close() {
        shell?.let { p -> scope.launch(Dispatchers.IO) { Tools.signal(p, "KILL"); p.destroyForcibly() } }; shell = null
        there?.let { t -> scope.launch(Dispatchers.IO) { runCatching { t.close() } } }; there = null; thereCwd = null
    }

    companion object {
        const val PHONE = "phone"
        private const val MOST = 60_000
        private val ESCAPES = Regex("\u001B(\\[[0-9;?]*[ -/]*[@-~]|][^\u0007\u001B]*(\u0007|\u001B\\\\)|[()][A-Z0-9]|[=>78cDEHMNOZ])|[\u0000-\u0008\u000B\u000C\u000E-\u001A]")
    }
}
