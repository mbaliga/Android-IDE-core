package dev.fonebrew.data.language

import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.data.project.ProjectRegistry
import dev.fonebrew.domain.language.LspClient
import dev.fonebrew.domain.language.ProcessLspTransport
import dev.fonebrew.domain.project.ProjectWorkspace
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * L14 app seam: one language-server session at a time, started by an explicit command the user
 * types, run in the selected project's directory. It does not pick, download or install a server --
 * how a server binary reaches the phone (Termux, a bundled runtime) is an open toolchain question.
 * Nothing starts on its own; every failure is kept as text for the Problems pane.
 */
class LspService(
    private val scope: CoroutineScope,
    private val registry: ProjectRegistry,
    private val workspaceFor: (ProjectRecord) -> ProjectWorkspace,
) {
    data class Session(val projectId: String, val command: String, val languageId: String, val client: LspClient)

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    /** The last start/check outcome in plain words (null = nothing to say). */
    val message: StateFlow<String?> = _message.asStateFlow()

    fun uriOf(project: ProjectRecord, path: String): String = File(registry.directoryOf(project), path).toURI().toString()

    fun start(project: ProjectRecord, command: String, languageId: String) {
        val argv = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (argv.isEmpty()) { _message.value = "Type the command that starts the language server first."; return }
        scope.launch {
            _session.value?.client?.stop()
            _session.value = null
            val dir = registry.directoryOf(project)
            val client = LspClient(scope, dir.toURI().toString(), { ProcessLspTransport.start(argv, dir) })
            runCatching { client.start() }
                .onSuccess {
                    _session.value = Session(project.id, command.trim(), languageId, client)
                    _message.value = "Started \"${argv[0]}\". Unverified on this phone until a file check returns."
                }
                .onFailure { _message.value = "Could not start \"${argv[0]}\": ${it.message ?: it::class.simpleName}" }
        }
    }

    /** Sends the file's current text from the workspace (open the first time, a new version after). */
    fun checkFile(project: ProjectRecord, path: String) {
        val s = _session.value ?: run { _message.value = "No language server is running."; return }
        if (s.projectId != project.id) { _message.value = "The server was started for another project."; return }
        scope.launch {
            runCatching {
                val text = String(workspaceFor(project).read(path).bytes, Charsets.UTF_8)
                val uri = uriOf(project, path)
                if (s.client.problems.value.containsKey(uri) || opened.contains(uri)) s.client.change(uri, text)
                else { s.client.open(uri, s.languageId, text); opened.add(uri) }
            }.onSuccess { _message.value = "Sent $path. Diagnostics arrive when the server finishes." }
                .onFailure { _message.value = "Could not check $path: ${it.message ?: it::class.simpleName}" }
        }
    }

    fun restart() {
        val s = _session.value ?: return
        scope.launch {
            runCatching { s.client.restart() }
                .onFailure { _message.value = "Restart failed: ${it.message ?: it::class.simpleName}" }
        }
    }

    fun stop() {
        val s = _session.value ?: return
        scope.launch { runCatching { s.client.stop() }; opened.clear(); _session.value = null; _message.value = "Language server stopped." }
    }

    private val opened = java.util.Collections.synchronizedSet(HashSet<String>())
}
