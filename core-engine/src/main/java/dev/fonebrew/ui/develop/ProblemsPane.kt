package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HyleField
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.language.LspSessionState

/**
 * L14: the Problems pane. An explicit server command + a file path, "Start" and "Check file", then the
 * diagnostics the server pushed. Nothing here starts a server by itself, and a list the editor has
 * moved past is labelled stale. Unverified on a phone; see the Wave 5 owner checklist.
 */
@Composable
fun ProblemsPane() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val service = container.lspService
    val projects by container.projectRegistry.projects.collectAsState()
    val session by service.session.collectAsState()
    val message by service.message.collectAsState()
    var command by remember { mutableStateOf("") }
    var path by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("python") }
    val open by container.projectDesk.selected.collectAsState()
    val project = open ?: projects.firstOrNull()

    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (project == null) {
            Text("Open or start a project first. The language server runs in its folder.")
            return@Column
        }
        Hint("In ${project.name}. The app brings no language server: install one, then type the command that starts it.")
        HyleField(command, { command = it }, label = "Command that starts it", placeholder = "pylsp", modifier = Modifier.fillMaxWidth())
        HyleField(language, { language = it }, label = "Language", modifier = Modifier.fillMaxWidth())
        HyleField(path, { path = it }, label = "File to check", placeholder = "src/app.py", modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HylePill("Start", { service.start(project, command, language.trim().ifEmpty { "plaintext" }) })
            HylePill("Check the file", secondary = true, onClick = { service.checkFile(project, path.trim()) })
            HylePill("Restart", secondary = true, onClick = { service.restart() })
            HylePill("Stop", secondary = true, onClick = { service.stop() })
        }
        message?.let { Text(it) }
        val s = session
        if (s == null) {
            Text("None is running.")
            return@Column
        }
        val state by s.client.state.collectAsState()
        val problems by s.client.problems.collectAsState()
        Text("${s.command}: ${state.name.lowercase().replace('_', ' ')}")
        if (state == LspSessionState.CRASHED) Text("It stopped by itself. Restart gives it the open files again.")
        if (problems.isEmpty()) Text("Nothing reported yet.")
        problems.values.forEach { doc ->
            val file = doc.uri.substringAfterLast('/')
            Text(file + if (doc.current) "" else " (from before the file last changed)")
            if (doc.items.isEmpty()) Text("  No problems")
            doc.items.forEach { d ->
                val sev = when (d.severity) { 1 -> "error"; 2 -> "warning"; 3 -> "info"; 4 -> "hint"; else -> "note" }
                Text("  $sev ${d.startLine + 1}:${d.startCharacter + 1} ${d.message}" + (d.source?.let { " [$it]" } ?: ""))
            }
        }
    }
}
