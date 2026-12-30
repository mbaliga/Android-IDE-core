package dev.fonebrew.ui.remote

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.fonebrew.ui.rooms.RoomHeader
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleFocusLens
import com.asystemofcells.hyle.cells.HyleLensActions
import com.asystemofcells.hyle.cells.HyleLensHeading
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.remote.TerminalSessionHolder
import dev.fonebrew.domain.remote.ExecRequest
import dev.fonebrew.domain.remote.Identity
import dev.fonebrew.domain.remote.RemoteHost
import dev.fonebrew.domain.remote.RemoteSessionDriver
import dev.fonebrew.domain.remote.SessionState
import dev.fonebrew.domain.remote.Trust
import dev.fonebrew.ui.wire.WireBox
import dev.fonebrew.ui.wire.WireButton
import dev.fonebrew.ui.wire.WireField
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

/**
 * Wireframe **Remote** screen — the device-testable face of the remote-exec spine (Sprint 1).
 * Add an SSH host, connect (the **trust** decision is yours, shown with the real fingerprint),
 * run a command, and read the remote's raw output verbatim — it is a watched object, never our
 * paraphrase (THE LAW). Boxy/wireframe; the design system reskins later. Runtime is
 * owner-verified (no SSH server in CI).
 *
 * **This screen no longer builds a terminal of its own.** It used to: its own
 * `PtyChannel(24, 80)`, its own [dev.fonebrew.domain.remote.ShellSession], its own screen
 * version, its own input draft and its own Send/Ctrl-C/Close — every one of them per-mount
 * `remember {}`, disposed on navigation. That is exactly the shape
 * [dev.fonebrew.data.remote.TerminalSessionHolder] was written to end, so the owner's report of
 * "two terminals" was in fact three. The Terminal section below drives THE one session on the
 * app container; opening a host's terminal here is the same live shell Chat and Develop show,
 * with the same scrollback.
 *
 * The one-shot **Run a command** box keeps its own [RemoteSessionDriver]: that is a different
 * thing from a terminal — a single exec against a host you are administering, with its output
 * captured whole — and folding it into the interactive session would conflate them.
 */
@Composable
fun RemoteScreen(onClose: () -> Unit, onOpenTerminal: () -> Unit) {
    BackHandler(onBack = onClose)
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val store = container.remoteHostStore
    val hosts by store.hosts.collectAsState()
    val scope = rememberCoroutineScope()

    // One live session driver, rebuilt per connection over a fresh sshj transport.
    var driver by remember { mutableStateOf<RemoteSessionDriver?>(null) }
    var phase by remember { mutableStateOf<SessionState>(SessionState.Disconnected) }
    var output by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("uname -a") }
    var error by remember { mutableStateOf<String?>(null) }
    var ended by remember { mutableStateOf<String?>(null) }

    // Trust prompt: connect suspends here until the user accepts/rejects a non-vetted key.
    var forgetting by remember { mutableStateOf<String?>(null) }
    // The connection made here ends with this page.
    val open by androidx.compose.runtime.rememberUpdatedState(driver)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { open?.let { d -> container.syncScope.launch { runCatching { d.close() } } } } }
    /** The question, and the name of the machine it is about. */
    var pendingTrust by remember { mutableStateOf<Pair<Trust, String>?>(null) }
    var trustGate by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }

    // The one terminal lives in Develop: this screen only points it at a machine and goes there,
    // where its own trust question is asked and answered.
    val term = container.terminalSession

    fun connect(host: RemoteHost, identity: Identity) {
        error = null; output = ""; ended = null
        // Said from the first tap. A machine that doesn't answer takes a while, and the one before it is let go here.
        phase = SessionState.Connecting
        driver?.let { old -> container.syncScope.launch { runCatching { old.close() } } }
        val d = RemoteSessionDriver(container.newSshTransport(), store.knownHosts.value)
        driver = d
        // A question about the one before has nobody to answer to any more.
        trustGate?.complete(false); pendingTrust = null; trustGate = null
        scope.launch {
            var trusted = true
            runCatching {
                d.open(host, identity) { verdict ->
                    // Another machine was picked before this one answered, and its question may be up.
                    if (driver !== d) return@open false
                    val gate = CompletableDeferred<Boolean>()
                    pendingTrust = verdict to host.alias; trustGate = gate
                    val ok = gate.await()
                    if (trustGate === gate) { pendingTrust = null; trustGate = null }
                    if (ok && verdict !is Trust.Vetted) {
                        // Persist the pin the driver just accepted so it's vetted next time.
                        val key = (verdict as? Trust.Unknown)?.presented
                            ?: (verdict as Trust.Changed).presented
                        store.pin(host.endpoint, key)
                    }
                    trusted = ok
                    ok
                }
            }.onFailure { if (driver === d) error = dev.fonebrew.domain.net.Trouble.of(it, "That didn't work. Check the address, the name and the password or key.") }
            // Another machine may have been picked while this one was still being asked.
            if (driver !== d) return@launch
            if (!trusted) error = "You didn't trust the key ${host.alias} showed, so Fonebrew let go of it before signing in. Connect again to look at the key once more."
            phase = d.state
        }
    }

    fun run() {
        val d = driver ?: return
        phase = SessionState.Running // one at a time, from the first tap
        scope.launch {
            runCatching {
                output = ""; ended = null
                val code = d.exec(ExecRequest(command.trim())) { chunk ->
                    if (driver === d) output = (output + String(chunk.bytes)).takeLast(60_000)
                }.exitCode
                if (driver === d) ended = if (code == 0) "It worked" else if (code < 0) "It ended without saying how" else "It didn't work. It ended with code $code"
            }.onFailure { if (driver === d) error = dev.fonebrew.domain.net.Trouble.of(it, "That didn't work. Check the address, the name and the password or key.") }
            if (driver === d) phase = d.state
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        RoomHeader("Your machines", subtitle = phaseLabel(phase), onBack = onClose)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 48.dp)) {
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(12.dp))

        AddHostForm(taken = hosts.mapTo(HashSet()) { it.alias.lowercase() }, onAdd = { host, secretPlain, isKey, passphrase ->
            store.upsert(host)
            if (secretPlain.isNotBlank()) store.setHostSecret(host.alias, secretPlain, isKey, passphrase)
        })
        Spacer(Modifier.height(12.dp))

        Text("Saved hosts", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (hosts.isEmpty()) {
            Text("No remotes yet. Add one above.", color = MaterialTheme.colorScheme.outline)
        }
        for (host in hosts) {
            WireBox {
                Text("${host.alias} · ${host.username}@${host.endpoint}")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WireButton("Connect", onClick = {
                        connect(host, store.identityOf(host.alias))
                    })
                    // Points the shared session at this host, with its own connection.
                    WireButton("Open in terminal", onClick = {
                        term.switchTo(TerminalSessionHolder.REMOTE, host.alias)
                        term.ensureOpen()
                        onOpenTerminal()
                    })
                    WireButton("Forget", onClick = { forgetting = host.alias })
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        forgetting?.let { name ->
            dev.fonebrew.ui.develop.AskSheet(
                "Forget $name?", "Its address and its saved password or key are deleted from this phone. Nothing changes on the machine.",
                "Forget it", { store.remove(name); forgetting = null }, { forgetting = null }, safeFirst = true,
            )
        }

        if (phase is SessionState.Ready || phase is SessionState.Running) {
            Spacer(Modifier.height(12.dp))
            Text("Run a command", style = MaterialTheme.typography.titleMedium)
            WireField("Command", command, { command = it })
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WireButton("Run", onClick = ::run, enabled = phase is SessionState.Ready)
                WireButton("Disconnect", onClick = { scope.launch { driver?.close(); phase = driver?.state ?: SessionState.Disconnected } })
            }
        }

        ended?.let { Spacer(Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (output.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            // The remote's raw voice — verbatim, monospace, a watched object.
            WireBox(Modifier.heightIn(min = 80.dp)) {
                Text(output, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
        }
    }

    // Trust dialog — the user's call, with the real fingerprint shown (never auto-accepted).
    pendingTrust?.let { (verdict, machine) ->
        TrustDialog(
            verdict = verdict,
            machine = machine,
            onAccept = { trustGate?.complete(true) },
            onReject = { trustGate?.complete(false) },
        )
    }
}

@Composable
private fun AddHostForm(taken: Set<String>, onAdd: (RemoteHost, String, Boolean, String) -> Unit) {
    var alias by remember { mutableStateOf("") }
    var hostname by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }
    var username by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var isKey by remember { mutableStateOf(true) }

    WireBox {
        Text("Add host", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        WireField("A name for it", alias, { alias = it })
        WireField("Address", hostname, { hostname = it })
        WireField("Port", port, { port = it.filter { c -> c.isDigit() } }, number = true)
        WireField("User name", username, { username = it })
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WireButton("Private key", onClick = { isKey = true }, selected = isKey)
            WireButton("Password", onClick = { isKey = false }, selected = !isKey)
        }
        WireField(if (isKey) "Private key, the whole text of its file" else "Password", secret, { secret = it }, secret = true)
        if (isKey) WireField("What unlocks the key, if it has a passphrase", passphrase, { passphrase = it }, secret = true)
        Spacer(Modifier.height(8.dp))
        val used = alias.trim().lowercase() in taken
        val portOk = port.toIntOrNull() in 1..65535
        if (port.isNotEmpty() && !portOk) Text("A port is a number from 1 to 65535. For SSH it is usually 22.", style = MaterialTheme.typography.bodySmall)
        if (used) Text("There is already a machine called ${alias.trim()}. Pick another name, or forget that one first.", style = MaterialTheme.typography.bodySmall)
        WireButton(
            "Save host",
            enabled = !used && portOk && alias.isNotBlank() && hostname.isNotBlank() && username.isNotBlank(),
            onClick = {
                onAdd(
                    RemoteHost(alias.trim(), hostname.trim(), port.toIntOrNull() ?: 22, username.trim()),
                    secret,
                    isKey,
                    passphrase,
                )
                alias = ""; hostname = ""; port = "22"; username = ""; secret = ""; passphrase = ""
            },
        )
    }
}

@Composable
internal fun TrustDialog(verdict: Trust, machine: String? = null, onAccept: () -> Unit, onReject: () -> Unit) {
    // A security decision: dismissal must be an explicit Reject, never a stray tap,
    // so onDismiss stays null and the lens cannot be dismissed by touching the ground.
    HyleFocusLens(visible = true, onDismiss = null) {
        HyleLensHeading(if (verdict is Trust.Changed) "Host key CHANGED" else "Unknown host")
        Column {
            machine?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
            when (verdict) {
                is Trust.Unknown -> {
                    Text("First time connecting. Verify this fingerprint matches the server:")
                    Spacer(Modifier.height(8.dp))
                    Text(verdict.presented.fingerprint, fontFamily = FontFamily.Monospace)
                }
                is Trust.Changed -> {
                    Text("This machine's key is not the one you accepted before. It may have been reinstalled, or someone may be in between. Accept only if you know why it changed.")
                    Spacer(Modifier.height(8.dp))
                    Text("pinned:    ${verdict.pinned.fingerprint}", fontFamily = FontFamily.Monospace)
                    Text("presented: ${verdict.presented.fingerprint}", fontFamily = FontFamily.Monospace)
                }
                Trust.Vetted -> Text("Vetted.")
            }
        }
        HyleLensActions {
            WireButton("Reject", onClick = onReject)
            Spacer(Modifier.width(8.dp))
            WireButton(if (verdict is Trust.Changed) "Accept anyway" else "Accept", onClick = onAccept)
        }
    }
}

private fun phaseLabel(s: SessionState): String = when (s) {
    SessionState.Disconnected -> "disconnected"
    SessionState.Connecting -> "connecting"
    is SessionState.TrustCheck -> "checking trust"
    SessionState.Authenticating -> "authenticating"
    SessionState.Ready -> "ready"
    SessionState.Running -> "running"
    SessionState.Closed -> "closed"
    is SessionState.Failed -> "failed: ${s.reason}"
}
