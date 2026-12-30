package dev.fonebrew.ui.develop.project

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.ui.develop.AskSheet
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsSection
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.gitcore.Change
import dev.fonebrew.domain.project.FileState
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.domain.project.ProjectPart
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
    val controller = container.projectDesk
    // Whatever changed the files while this was away (the terminal, the agent) shows on the way back in.
    LaunchedEffect(controller) { if (controller.busy.value == null) controller.refresh() }
    val selected by controller.selected.collectAsState()
    val message by controller.message.collectAsState()
    val busy by controller.busy.collectAsState()
    val progress by controller.progress.collectAsState()

    if (selected == null) {
        SettingsSection(
            "Your projects",
            info = "Each one is a full copy of a repository in this app's private storage. Edit, commit, pull and push from here. " +
                "Sign-in details stay encrypted on this phone and go only to their own host.",
        ) {}
    }
    val agentNow by container.projectAgentWork.state.collectAsState()
    agentNow.ask?.project?.takeIf { p -> selected?.id != p.id && (agentNow.busy || agentNow.outcome != null) }?.let { p ->
        SettingsLink(
            if (agentNow.question != null) "The agent is asking you something" else if (agentNow.busy) "The agent is working" else "The agent has finished",
            { controller.open(p, ProjectPart.AGENT) }, p.name,
        )
    }
    SuggestionsElsewhere(controller, selected)
    message?.let {
        HylePanel(Modifier.fillMaxWidth()) {
            Text(it, style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textHigh)
            Spacer(Modifier.height(4.dp))
            WireButton("Dismiss", onClick = { controller.clearMessage() })
        }
        Spacer(Modifier.height(8.dp))
    }
    busy?.let {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(it + (progress?.let { p -> ": $p" } ?: ""), style = MaterialTheme.typography.bodySmall)
            WireButton("Stop", onClick = { controller.cancel() })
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
    val agent by (LocalContext.current.applicationContext as FonebrewApp).container.projectAgentWork.state.collectAsState()
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val busy by c.busy.collectAsState()
    var confirmDelete by remember { mutableStateOf<ProjectRecord?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val toFile = rememberSaveToFile(c)

    if (projects.isEmpty()) Hint("None yet.") else projects.forEach { p ->
        HylePanel(Modifier.fillMaxWidth(), onClick = {
            if (agent.ask?.project?.id == p.id && (agent.busy || agent.outcome != null)) c.open(p, ProjectPart.AGENT) else c.open(p)
        }) {
            Text(p.name, style = MaterialTheme.typography.titleSmall)
            p.remoteUrl?.let { Hint(it) }
        }
        Spacer(Modifier.height(6.dp))
    }
    Spacer(Modifier.height(8.dp))
    StartHere(c, projects.any { it.name == dev.fonebrew.domain.project.PracticeProject.NAME })
    Text("Clone a repository", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
    HyleField(url, { url = it }, label = "Repository address", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    HyleField(name, { name = it }, label = "Name, if you want another", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    HylePill("Clone", onClick = { c.clone(url, name) }, enabled = busy == null && url.isNotBlank())
    Spacer(Modifier.height(12.dp))
    if (projects.isNotEmpty()) {
        SettingsLink("Delete a project", { deleting = !deleting }, if (deleting) "Hide" else null)
        if (deleting) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            projects.forEach { p -> WireButton(p.name, enabled = busy == null, onClick = { confirmDelete = p }) }
        }
        confirmDelete?.let { d ->
            val only by androidx.compose.runtime.produceState("", d.id) { value = c.onlyHere(d) }
            AskSheet(
                "Delete ${d.name} from this phone?",
                "Everything in it goes, its trash and unsaved words too. $only",
                "Delete it", { c.delete(d); confirmDelete = null; deleting = false }, { confirmDelete = null },
                other = "Save it to a file first" to { toFile(d); confirmDelete = null },
            )
        }
        Spacer(Modifier.height(12.dp))
    }
    GitAccessSection()
}

/** Asks where the file goes, and saves the project there. */
@Composable
private fun rememberSaveToFile(c: ProjectController): (ProjectRecord) -> Unit {
    val files = LocalContext.current.applicationContext.contentResolver
    val projects by c.projects.collectAsState()
    var which by rememberSaveable { mutableStateOf<String?>(null) }
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        projects.firstOrNull { it.id == which }?.let { p -> if (uri != null) c.saveToFile(p, { runCatching { android.provider.DocumentsContract.deleteDocument(files, uri) } }) { files.openOutputStream(uri, "wt") } }
        which = null
    }
    return { p -> which = p.id; place.launch("${dev.fonebrew.domain.project.ProjectZip.folderName(p.name)} ${java.time.LocalDate.now()}.zip") }
}

/** Asks once for the name and email that commits carry. */
@Composable
internal fun CommitName(onSaved: () -> Unit) {
    val access = (LocalContext.current.applicationContext as FonebrewApp).container.gitAccessStore
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    HylePanel(Modifier.fillMaxWidth()) {
        Text("Whose name goes on the commits?", style = MaterialTheme.typography.titleSmall)
        Hint("It stays on this phone until you push.")
        Spacer(Modifier.height(6.dp))
        HyleField(name, { name = it }, label = "Name", modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        HyleField(email, { email = it }, label = "Email", modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        HylePill("Use this name", onClick = { access.setIdentity(name, email); onSaved() }, enabled = name.isNotBlank() && email.isNotBlank())
    }
}

@Composable
private fun GitAccessSection() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val access = container.gitAccessStore
    val logins by access.logins.collectAsState()
    val keys by access.keys.collectAsState()
    val pending by access.pendingTrust.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    SettingsLink("Git access", { expanded = !expanded }, if (expanded) "Hide" else "Identity, sign-in, SSH keys")
    if (!expanded && pending == null) return

    pending?.let { p ->
        Spacer(Modifier.height(6.dp))
        HylePanel(Modifier.fillMaxWidth()) {
            Text(if (p.changed) "${p.endpoint} is not who it was" else "First time at ${p.endpoint}", style = MaterialTheme.typography.titleSmall)
            if (p.changed) {
                Hint("It shows a different key than the one you trusted. It may have been set up again, or someone may be in between. Don't trust it unless you know why.")
                Hint("Before: ${p.pinned!!.algorithm} ${p.pinned!!.fingerprint}")
            }
            Hint("Now: ${p.presented.algorithm} ${p.presented.fingerprint}")
            Hint("Compare this with the fingerprint your host shows. Nothing was sent to it.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HylePill(if (p.changed) "Replace trust" else "Trust this host", onClick = {
                    container.remoteHostStore.pin(p.endpoint, p.presented); access.setPendingTrust(null)
                })
                HylePill("Don't trust", onClick = { access.setPendingTrust(null) }, secondary = true)
            }
        }
    }
    if (!expanded) return

    var name by remember { mutableStateOf(access.identity()?.name ?: "") }
    var email by remember { mutableStateOf(access.identity()?.email ?: "") }
    Spacer(Modifier.height(6.dp))
    Text("Name on your commits", style = MaterialTheme.typography.labelMedium)
    HyleField(name, { name = it }, label = "Name", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
    HyleField(email, { email = it }, label = "Email", modifier = Modifier.fillMaxWidth())
    HylePill("Save the name", onClick = { access.setIdentity(name, email) }, enabled = name.isNotBlank() && email.isNotBlank())

    var host by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    Spacer(Modifier.height(10.dp))
    Text("Sign-in with a token", style = MaterialTheme.typography.labelMedium)
    logins.forEach { l ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${l.host}, ${l.username.ifBlank { "token" }}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            WireButton("Remove", onClick = { access.removeLogin(l.host) })
        }
    }
    HyleField(host, { host = it }, label = "Host, with its port if it has one", placeholder = "github.com", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
    HyleField(user, { user = it }, label = "Username, if it needs one", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
    HyleField(token, { token = it }, label = "Access token", modifier = Modifier.fillMaxWidth(), visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
    HylePill("Save the sign-in", onClick = {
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
            Text("${k.label}, ${if (k.hosts.isEmpty()) "any host" else k.hosts.joinToString()}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            WireButton("Remove", onClick = { access.removeKey(k.id) })
        }
    }
    Hint("Paste a private key. It is kept encrypted on this phone and never shown again. It takes the place of a key saved before for the same hosts. A key for one host is used before one for any host.")
    HyleField(label, { label = it }, label = "Label", modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
    HyleField(pem, { pem = it }, label = "Private key", singleLine = false, modifier = Modifier.fillMaxWidth(), visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
    Spacer(Modifier.height(4.dp))
    HyleField(pass, { pass = it }, label = "Its passphrase, if it has one", modifier = Modifier.fillMaxWidth(), visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
    Spacer(Modifier.height(4.dp))
    HyleField(keyHosts, { keyHosts = it }, label = "Only for these hosts", placeholder = "Any host", modifier = Modifier.fillMaxWidth())
    HylePill("Save the key", onClick = {
        keyErr = runCatching {
            access.saveKey(label, pem, pass.ifEmpty { null }, keyHosts.split(',').map { it.trim() }.filter { it.isNotEmpty() }, null)
            label = ""; pem = ""; pass = ""; keyHosts = ""
        }.exceptionOrNull()?.message
    }, enabled = pem.isNotBlank())
    keyErr?.let { Hint(it) }
}

/* ------------------------------------------------------------------ one project */

@Composable
private fun ProjectScreen(c: ProjectController, project: ProjectRecord) {
    val status by c.status.collectAsState()
    val branches by c.branches.collectAsState()
    val conflicts by c.conflicts.collectAsState()
    val busy by c.busy.collectAsState()
    val at = c.place.collectAsState().value ?: return
    val ws = c.workspace ?: return
    val finder = remember(project.id) { dev.fonebrew.domain.project.ProjectFinder(java.io.File(c.path(project))) }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        com.asystemofcells.hyle.cells.HyleGlyphButton(com.asystemofcells.hyle.cells.HyleGlyph.BACK, "All projects", { c.close() })
        Text(project.name, style = MaterialTheme.typography.titleSmall)
    }
    val st = status
    Hint(
        listOfNotNull(
            st?.branch?.let { "On $it" } ?: st?.let { "Not on a branch" } ?: "Reading",
            st?.upstream?.let { if (st.ahead == 0 && st.behind == 0) "same as $it" else listOfNotNull("${st.ahead} to push".takeIf { st.ahead > 0 }, "${st.behind} to pull".takeIf { st.behind > 0 }).joinToString(", ") },
            st?.let(dev.fonebrew.domain.project.OnlyHere::short),
        ).joinToString(", ") + ".",
    )
    val toFile = rememberSaveToFile(c)
    val behind = st?.inner.orEmpty().filter { !it.atItsVersion }
    if (behind.isNotEmpty()) Hint("Not here, or not at the version this project asks for: ${behind.joinToString { it.path }}. If one needs a sign-in, add it under Git access.")
    if (project.remoteUrl == null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SendTo(c, enabled = busy == null)
        WireButton("Save to a file", enabled = busy == null, onClick = { toFile(project) })
        if (behind.isNotEmpty()) WireButton("Get what is missing", enabled = busy == null, onClick = { c.getInner() })
    } else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (behind.isNotEmpty()) WireButton("Get what is missing", enabled = busy == null, onClick = { c.getInner() })
        WireButton("Fetch", enabled = busy == null, onClick = { c.fetch() })
        WireButton("Pull", enabled = busy == null && st?.operation == null, onClick = { c.pull() })
        WireButton("Push", enabled = busy == null && st?.operation == null, onClick = { c.push() })
        WireButton("Refresh", enabled = busy == null, onClick = { c.refresh() })
        WireButton("Save to a file", enabled = busy == null, onClick = { toFile(project) })
    }
    Spacer(Modifier.height(8.dp))

    if (st?.operation != null) {
        ConflictPanel(c, st, conflicts)
        return
    }

    val open = remember(project.id, at.file) { c.currentFile() }
    if (open != null) {
        EditorScreen(open, onClose = { c.closeFile() }, onAskAgent = { c.closeFile(); c.showPart(ProjectPart.AGENT) })
        return
    }

    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ProjectPart.entries.forEach { s ->
            val n = if (s == ProjectPart.CHANGES) st?.files?.count { it.staged != null || it.unstaged != null }?.takeIf { it > 0 }?.let { " ($it)" } ?: "" else ""
            WireButton(s.label + n, selected = at.part == s, onClick = { c.showPart(s) })
        }
    }
    Spacer(Modifier.height(8.dp))
    when (at.part) {
        ProjectPart.FILES -> FilesSection(c, ws, finder, at.folder)
        ProjectPart.CHANGES -> ChangesSection(c, project, st)
        ProjectPart.BRANCHES -> BranchesSection(c, branches, busy == null)
        ProjectPart.AGENT -> ProjectAgentPanel(c, project, ws)
    }
}

@Composable
private fun ChangesSection(c: ProjectController, project: ProjectRecord, st: ProjectStatus?) {
    if (st == null) { Hint("Reading"); return }
    val kept = c.commitWords.collectAsState().value[project.id]
    var message by remember(project.id) { mutableStateOf(kept.orEmpty()) }
    // Gone from the controller means committed. It is asked again, as a letter may have been typed since.
    LaunchedEffect(project.id, kept == null) { if (c.commitWords.value[project.id] == null) message = "" }
    val busy by c.busy.collectAsState()
    val staged = st.files.filter { it.staged != null }
    val unstaged = st.files.filter { it.unstaged != null }
    var confirmDiscard by remember { mutableStateOf<FileState?>(null) }
    var looking by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val inside = st.inner.filter { it.edited }
    if (inside.isNotEmpty()) Hint("There are changes in ${inside.joinToString { it.path }}. ${if (inside.size == 1) "That is a project of its own" else "Those are projects of their own"} inside this one, and Fonebrew can't commit there yet. To keep them, use Save to a file.")
    if (staged.isEmpty() && unstaged.isEmpty()) if (inside.isEmpty()) Hint("Nothing has changed since the last commit.") else Unit else Hint("Tap a file to see what changed in it.")
    if (staged.isNotEmpty()) {
        Text("Goes into the next commit", style = MaterialTheme.typography.labelMedium)
        staged.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChangedFile(f.path + ", " + f.staged!!.name.lowercase().replace('_', ' '), Modifier.weight(1f)) { looking = f.path to true }
                WireButton("Leave out", enabled = busy == null, onClick = { c.unstage(listOf(f.path)) })
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    if (unstaged.isNotEmpty()) {
        Text("Changed", style = MaterialTheme.typography.labelMedium)
        WireButton("Put all in", enabled = busy == null, onClick = { c.stage(unstaged.map { it.path }) })
        unstaged.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChangedFile(f.path + if (f.unstaged == Change.UNTRACKED) ", new" else ", ${f.unstaged!!.name.lowercase().replace('_', ' ')}", Modifier.weight(1f)) { looking = f.path to false }
                WireButton("Put in", enabled = busy == null, onClick = { c.stage(listOf(f.path)) })
                if (f.unstaged != Change.UNTRACKED) WireButton("Discard", enabled = busy == null, onClick = { confirmDiscard = f })
            }
        }
        confirmDiscard?.let { f ->
            AskSheet(
                "Drop your changes to ${f.path.substringAfterLast('/')}?", if (f.staged != null) "It goes back to what you have put in the next commit. This can't be undone." else "It goes back to how it was at the last commit. This can't be undone.",
                "Drop them", { c.discard(listOf(f.path)); confirmDiscard = null }, { confirmDiscard = null },
                other = "See what changed" to { looking = f.path to false },
            )
        }
        Spacer(Modifier.height(6.dp))
    }
    HyleField(message, { message = it; c.keepCommitWords(project.id, it) }, label = "Commit message", singleLine = false, modifier = Modifier.fillMaxWidth())
    if (c.identity == null) Hint("Commits need your name. Set it under Git access, on the list of projects.")
    HylePill(if (staged.size == 1) "Commit 1 file" else "Commit ${staged.size} files", enabled = busy == null && staged.isNotEmpty() && message.isNotBlank(), onClick = { c.commit(message) })
    looking?.let { (file, staged) ->
        val seen by androidx.compose.runtime.produceState<dev.fonebrew.domain.project.SeenChange?>(null, file, staged) { value = c.changeOf(file, staged) }
        dev.fonebrew.ui.develop.WholePage({ looking = null }) { dev.fonebrew.ui.ide.SeenChangePage(file, seen) { looking = null } }
    }
}

/** A changed file by name, which opens its change. */
@Composable
private fun ChangedFile(words: String, modifier: Modifier, onLook: () -> Unit) = androidx.compose.foundation.layout.Box(
    modifier.heightIn(min = 48.dp).clickable(onClickLabel = "See what changed", role = androidx.compose.ui.semantics.Role.Button, onClick = onLook), contentAlignment = Alignment.CenterStart,
) { Text(words, style = MaterialTheme.typography.bodySmall) }

@Composable
private fun BranchRow(name: String, actions: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    actions()
}

@Composable
private fun BranchesSection(c: ProjectController, b: dev.fonebrew.domain.project.BranchList?, idle: Boolean) {
    if (b == null) { Hint("Reading"); return }
    var name by remember { mutableStateOf("") }
    var joining by remember { mutableStateOf<String?>(null) }
    Text("On this phone", style = MaterialTheme.typography.labelMedium)
    b.local.sortedByDescending { it == b.current }.forEach { br ->
        BranchRow(br) {
            if (br == b.current) Hint("Open")
            else {
                WireButton("Switch to it", enabled = idle, onClick = { c.checkout(br) })
                if (b.current != null) WireButton("Bring it in", enabled = idle, onClick = { joining = br })
            }
        }
    }
    joining?.let { br ->
        AskSheet(
            "Bring $br into ${b.current}?", "The commits on $br become part of ${b.current}. $br stays as it is. If both changed the same lines, you choose which to keep.",
            "Bring it in", { c.bringIn(br); joining = null }, { joining = null },
        )
    }
    if (b.remote.isNotEmpty()) {
        Spacer(Modifier.height(6.dp)); Text("At your Git host, when last asked", style = MaterialTheme.typography.labelMedium)
        b.remote.filter { !it.endsWith("/HEAD") }.forEach { br ->
            BranchRow(br) { if (br.substringAfter('/') in b.local) Hint("Also here") else WireButton("Open it here", enabled = idle, onClick = { c.openRemote(br) }) }
        }
    }
    Spacer(Modifier.height(8.dp))
    HyleField(name, { name = it }, label = "New branch from here", modifier = Modifier.fillMaxWidth())
    HylePill("Create and switch", enabled = idle && name.isNotBlank(), onClick = { c.createBranch(name); name = "" })
}
