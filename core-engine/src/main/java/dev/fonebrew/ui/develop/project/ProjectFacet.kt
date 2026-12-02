package dev.fonebrew.ui.develop.project

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleButton
import com.asystemofcells.hyle.cells.HyleCard
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.gitcore.Change
import dev.fonebrew.domain.project.FileState
import dev.fonebrew.domain.project.ProjectStatus
import dev.fonebrew.ui.develop.Hint
import dev.fonebrew.ui.develop.WireButton

/**
 * Develop → Project: clone a repository onto the phone, browse and edit it, stage and commit,
 * pull / push, and resolve a divergent pull — the daily Git loop with no desktop. Every action goes
 * through [ProjectController] → [dev.fonebrew.domain.project.ProjectGit], the same door the agent's
 * git tools use. Touch behaviour and real network/SSH runs are owner-verified (see PROGRESS.md).
 */
@Composable
fun ProjectFacet() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val scope = rememberCoroutineScope()
    val controller = remember { ProjectController(scope, container.projectRegistry, container.projectGit, container.gitAccessStore) }
    val selected by controller.selected.collectAsState()
    val message by controller.message.collectAsState()
    val busy by controller.busy.collectAsState()
    val progress by controller.progress.collectAsState()

    Text("Project", style = MaterialTheme.typography.titleSmall)
    Hint(
        "Git working trees live in this app's private storage - clone, edit, commit, pull, resolve and push here. " +
            "Credentials stay encrypted on this phone and are sent only to their own host.",
    )
    Spacer(Modifier.height(8.dp))
    message?.let {
        HyleCard(Modifier.fillMaxWidth()) {
            Text(it, style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textHigh)
            Spacer(Modifier.height(4.dp))
            WireButton("Dismiss", onClick = { controller.clearMessage() })
        }
        Spacer(Modifier.height(8.dp))
    }
    busy?.let {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("⏳ $it" + (progress?.let { p -> " - $p" } ?: ""), style = MaterialTheme.typography.bodySmall)
            WireButton("■ Stop", onClick = { controller.cancel() })
        }
        Spacer(Modifier.height(8.dp))
    }

    val project = selected
    if (project == null) ProjectList(controller) else ProjectScreen(controller, project)
}

/* ------------------------------------------------------------------ list + clone + access */

@Composable
private fun ProjectList(c: ProjectController) {
    val projects by c.projects.collectAsState()
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val busy by c.busy.collectAsState()
    var confirmDelete by remember { mutableStateOf<ProjectRecord?>(null) }

    if (projects.isEmpty()) Hint("No projects yet. Clone one below.") else projects.forEach { p ->
        HyleCard(Modifier.fillMaxWidth(), onClick = { c.open(p) }) {
            Text(p.name, style = MaterialTheme.typography.titleSmall)
            p.remoteUrl?.let { Hint(it) }
        }
        Spacer(Modifier.height(6.dp))
    }
    Spacer(Modifier.height(8.dp))
    Text("Clone a repository", style = MaterialTheme.typography.labelMedium)
    HyleField(url, { url = it }, label = "Address (https://… or ssh://…)", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    HyleField(name, { name = it }, label = "Name (optional)", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    Hint("Submodules are fetched at the commit the repository pins. Put sign-in details under Git access, never in the address.")
    HyleButton("Clone", onClick = { c.clone(url, name) }, enabled = busy == null && url.isNotBlank())
    Spacer(Modifier.height(12.dp))
    if (projects.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            projects.forEach { p -> WireButton("Delete ${p.name}", enabled = busy == null, onClick = { confirmDelete = p }) }
        }
        confirmDelete?.let { d ->
            Hint("Delete ${d.name} from this phone? Anything not pushed is lost.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyleButton("Yes, delete", onClick = { c.delete(d); confirmDelete = null })
                HyleButton("Keep it", onClick = { confirmDelete = null }, secondary = true)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    GitAccessSection()
}

@Composable
private fun GitAccessSection() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val access = container.gitAccessStore
    val logins by access.logins.collectAsState()
    val keys by access.keys.collectAsState()
    val pending by access.pendingTrust.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    WireButton(if (expanded) "▾ Git access" else "▸ Git access (identity, sign-in, SSH keys)", onClick = { expanded = !expanded })
    if (!expanded && pending == null) return

    pending?.let { p ->
        Spacer(Modifier.height(6.dp))
        HyleCard(Modifier.fillMaxWidth()) {
            Text(if (p.changed) "⚠ Host key CHANGED for ${p.endpoint}" else "New SSH host ${p.endpoint}", style = MaterialTheme.typography.titleSmall)
            if (p.changed) {
                Hint("This machine presented a different key than the one you trusted before. That can mean a reinstall - or someone in the middle. Do not trust it unless you know why.")
                Hint("Trusted before: ${p.pinned!!.algorithm} ${p.pinned!!.fingerprint}")
            }
            Hint("Presented now: ${p.presented.algorithm} ${p.presented.fingerprint}")
            Hint("Compare with the fingerprint your host shows. Nothing was sent to it.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyleButton(if (p.changed) "Replace trust" else "Trust this host", onClick = {
                    container.remoteHostStore.pin(p.endpoint, p.presented); access.setPendingTrust(null)
                })
                HyleButton("Don't trust", onClick = { access.setPendingTrust(null) }, secondary = true)
            }
        }
    }
    if (!expanded) return

    var name by remember { mutableStateOf(access.identity()?.name ?: "") }
    var email by remember { mutableStateOf(access.identity()?.email ?: "") }
    Spacer(Modifier.height(6.dp))
    Text("Commit identity", style = MaterialTheme.typography.labelMedium)
    HyleField(name, { name = it }, label = "Name", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
    HyleField(email, { email = it }, label = "Email", modifier = Modifier.fillMaxWidth())
    HyleButton("Save identity", onClick = { access.setIdentity(name, email) }, enabled = name.isNotBlank() && email.isNotBlank())

    var host by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    Spacer(Modifier.height(10.dp))
    Text("HTTPS sign-in (token)", style = MaterialTheme.typography.labelMedium)
    logins.forEach { l ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${l.host} · ${l.username.ifBlank { "token" }}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            WireButton("Remove", onClick = { access.removeLogin(l.host) })
        }
    }
    HyleField(host, { host = it }, label = "Host (github.com)", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
    HyleField(user, { user = it }, label = "Username (optional)", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
    HyleField(token, { token = it }, label = "Access token", modifier = Modifier.fillMaxWidth(), visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
    HyleButton("Save sign-in", onClick = {
        err = runCatching { access.saveLogin(host, user, token); host = ""; user = ""; token = "" }.exceptionOrNull()?.message
    }, enabled = host.isNotBlank() && token.isNotBlank())
    err?.let { Hint(it) }

    var label by remember { mutableStateOf("") }
    var pem by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var keyHosts by remember { mutableStateOf("") }
    var keyErr by remember { mutableStateOf<String?>(null) }
    Spacer(Modifier.height(10.dp))
    Text("SSH keys", style = MaterialTheme.typography.labelMedium)
    keys.forEach { k ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${k.label} · ${if (k.hosts.isEmpty()) "any host" else k.hosts.joinToString()}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            WireButton("Remove", onClick = { access.removeKey(k.id) })
        }
    }
    Hint("Paste an unencrypted or passphrase-protected private key. It is stored encrypted and never shown again.")
    HyleField(label, { label = it }, label = "Label", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
    HyleField(pem, { pem = it }, label = "Private key (PEM)", singleLine = false, modifier = Modifier.fillMaxWidth(), visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
    Spacer(Modifier.height(4.dp))
    HyleField(pass, { pass = it }, label = "Passphrase (if any)", modifier = Modifier.fillMaxWidth(), visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
    Spacer(Modifier.height(4.dp))
    HyleField(keyHosts, { keyHosts = it }, label = "Only for hosts (comma separated; empty = any)", modifier = Modifier.fillMaxWidth())
    HyleButton("Save key", onClick = {
        keyErr = runCatching {
            access.saveKey(label, pem, pass.ifEmpty { null }, keyHosts.split(',').map { it.trim() }.filter { it.isNotEmpty() }, null)
            label = ""; pem = ""; pass = ""; keyHosts = ""
        }.exceptionOrNull()?.message
    }, enabled = pem.isNotBlank())
    keyErr?.let { Hint(it) }
}

/* ------------------------------------------------------------------ one project */

private enum class Section { FILES, CHANGES, BRANCHES, AGENT }

@Composable
private fun ProjectScreen(c: ProjectController, project: ProjectRecord) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val status by c.status.collectAsState()
    val branches by c.branches.collectAsState()
    val conflicts by c.conflicts.collectAsState()
    val busy by c.busy.collectAsState()
    var section by remember(project.id) { mutableStateOf(Section.FILES) }
    var editing by remember(project.id) { mutableStateOf<String?>(null) }
    val ws = remember(project.id) { container.projectWorkspace(project) }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WireButton("‹ Projects", onClick = { editing = null; c.close() })
        Text(project.name, style = MaterialTheme.typography.titleSmall)
    }
    val st = status
    Hint(
        buildString {
            append(st?.branch?.let { "on $it" } ?: "detached HEAD")
            st?.upstream?.let { append(" → $it  (↑${st.ahead} ↓${st.behind})") }
            if (st != null && !st.isClean) append(" · uncommitted changes")
        },
    )
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WireButton("Fetch", enabled = busy == null, onClick = { c.fetch() })
        WireButton("Pull", enabled = busy == null && st?.operation == null, onClick = { c.pull() })
        WireButton("Push", enabled = busy == null && st?.operation == null, onClick = { c.push() })
        WireButton("↻", enabled = busy == null, onClick = { c.refresh() })
    }
    Spacer(Modifier.height(8.dp))

    if (st?.operation != null) {
        ConflictPanel(c, st, conflicts)
        return
    }

    val open = editing
    if (open != null) {
        EditorScreen(ws, container.draftJournal, open, onClose = { editing = null; c.refresh() }, onAskAgent = { section = Section.AGENT; editing = null })
        return
    }

    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Section.entries.forEach { s ->
            val n = if (s == Section.CHANGES) st?.files?.count { it.staged != null || it.unstaged != null }?.takeIf { it > 0 }?.let { " ($it)" } ?: "" else ""
            WireButton(s.name.lowercase().replaceFirstChar { it.uppercase() } + n, selected = section == s, onClick = { section = s })
        }
    }
    Spacer(Modifier.height(8.dp))
    when (section) {
        Section.FILES -> FilesSection(ws, onOpen = { editing = it })
        Section.CHANGES -> ChangesSection(c, st)
        Section.BRANCHES -> BranchesSection(c, branches, busy == null)
        Section.AGENT -> ProjectAgentPanel(c, project, ws)
    }
}

@Composable
private fun FilesSection(ws: dev.fonebrew.domain.project.ProjectWorkspace, onOpen: (String) -> Unit) {
    var dir by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var newName by remember { mutableStateOf("") }
    val entries = remember(dir, tick) { runCatching { ws.list(dir) }.getOrDefault(emptyList()) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (dir.isNotEmpty()) WireButton("‹ ..", onClick = { dir = dir.substringBeforeLast('/', "") })
        Text("/" + dir, style = MaterialTheme.typography.labelMedium)
    }
    entries.forEach { e ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            WireButton((if (e.isDirectory) "▸ " else "· ") + e.name + if (e.isDirectory) "/" else "", onClick = { if (e.isDirectory) dir = e.path else onOpen(e.path) })
        }
    }
    if (entries.isEmpty()) Hint("(empty)")
    Spacer(Modifier.height(8.dp))
    HyleField(newName, { newName = it }, label = "New file in /$dir", modifier = Modifier.fillMaxWidth())
    HyleButton("Create and open", enabled = newName.isNotBlank(), onClick = {
        val p = if (dir.isEmpty()) newName.trim() else "$dir/${newName.trim()}"
        newName = ""; tick++; onOpen(p)
    })
}

@Composable
private fun ChangesSection(c: ProjectController, st: ProjectStatus?) {
    if (st == null) { Hint("Loading…"); return }
    var message by remember { mutableStateOf("") }
    val busy by c.busy.collectAsState()
    val staged = st.files.filter { it.staged != null }
    val unstaged = st.files.filter { it.unstaged != null }
    var confirmDiscard by remember { mutableStateOf<FileState?>(null) }
    if (staged.isEmpty() && unstaged.isEmpty()) Hint("Working tree clean.")
    if (staged.isNotEmpty()) {
        Text("Staged", style = MaterialTheme.typography.labelMedium)
        staged.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${f.staged!!.code} ${f.path}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                WireButton("Unstage", enabled = busy == null, onClick = { c.unstage(listOf(f.path)) })
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    if (unstaged.isNotEmpty()) {
        Text("Not staged", style = MaterialTheme.typography.labelMedium)
        WireButton("Stage all", enabled = busy == null, onClick = { c.stage(unstaged.map { it.path }) })
        unstaged.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text((if (f.unstaged == Change.UNTRACKED) "?? " else "${f.unstaged!!.code} ") + f.path, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                WireButton("Stage", enabled = busy == null, onClick = { c.stage(listOf(f.path)) })
                if (f.unstaged != Change.UNTRACKED) WireButton("Discard", enabled = busy == null, onClick = { confirmDiscard = f })
            }
        }
        confirmDiscard?.let { f ->
            Hint("Discard your edits to ${f.path}? This cannot be undone.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyleButton("Discard", onClick = { c.discard(listOf(f.path)); confirmDiscard = null })
                HyleButton("Keep", onClick = { confirmDiscard = null }, secondary = true)
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    HyleField(message, { message = it }, label = "Commit message", singleLine = false, modifier = Modifier.fillMaxWidth())
    if (c.identity == null) Hint("No commit identity yet - set it under Git access (back on the project list).")
    HyleButton("Commit ${staged.size} file(s)", enabled = busy == null && staged.isNotEmpty() && message.isNotBlank(), onClick = { c.commit(message); message = "" })
}

@Composable
private fun BranchesSection(c: ProjectController, b: dev.fonebrew.domain.project.BranchList?, idle: Boolean) {
    if (b == null) { Hint("Loading…"); return }
    var name by remember { mutableStateOf("") }
    Text("Local", style = MaterialTheme.typography.labelMedium)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        b.local.forEach { br -> WireButton((if (br == b.current) "● " else "○ ") + br, selected = br == b.current, enabled = idle, onClick = { if (br != b.current) c.checkout(br) }) }
    }
    if (b.remote.isNotEmpty()) {
        Spacer(Modifier.height(6.dp)); Text("Remote (fetched)", style = MaterialTheme.typography.labelMedium)
        Hint(b.remote.joinToString("   "))
    }
    Spacer(Modifier.height(8.dp))
    HyleField(name, { name = it }, label = "New branch from here", modifier = Modifier.fillMaxWidth())
    HyleButton("Create and switch", enabled = idle && name.isNotBlank(), onClick = { c.createBranch(name); name = "" })
}
