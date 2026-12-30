package dev.fonebrew.ui.develop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import dev.fonebrew.FonebrewApp
import dev.fonebrew.ui.rooms.RoomWithTabs
import kotlinx.coroutines.launch

/** Develop's tabs by id. The order they show in is [developTabs]. */
const val DEVELOP_TAB_PROJECT: Int = 0
const val DEVELOP_TAB_HARDWARE: Int = 1
const val DEVELOP_TAB_AGENT: Int = 2
const val DEVELOP_TAB_TERMINAL: Int = 3
const val DEVELOP_TAB_AUDIT: Int = 4
const val DEVELOP_TAB_WORKBENCH: Int = 5

private const val DEVELOP_CORE_TABS: Int = 6

/**
 * Develop, the room below Chat: your repositories, the agent that proposes changes to them, the
 * boards you flash, the terminal and the checks. This is the only place the terminal lives.
 *
 * Loops is a room of its own, reached from here with [onOpenLoops]. The docked workbench needs the
 * width of a tablet or a monitor, so it shows only there; on a phone its panes are these same tabs.
 * What this build can do sits under Settings, About. The paid Studio layer contributes tabs through
 * [DevelopTabs] (S2), so core never references that code.
 */
@Composable
fun DevelopRoom(
    onClose: () -> Unit,
    onOpenLoops: () -> Unit = {},
    /** A tab to switch to once (a home-screen widget tap opening Develop on Agent); consumed via
     *  [onTabRequestConsumed], the same one-shot shape as ChatScreen's findRequest. */
    tabRequest: Int? = null,
    onTabRequestConsumed: () -> Unit = {},
    /** Opens a chat by where it starts, for a run carried on as one. */
    onOpenChat: ((rootId: String) -> Unit)? = null,
) {
    BackHandler(onBack = onClose)
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    var tab by rememberSaveable { mutableStateOf(DEVELOP_TAB_PROJECT) }
    LaunchedEffect(tabRequest) {
        if (tabRequest != null) {
            tab = tabRequest
            onTabRequestConsumed()
        }
    }
    val studioTabs = remember { DevelopTabs.provider() }
    val wide = dev.fonebrew.ui.layout.LocalScreenClass.current != dev.fonebrew.domain.layout.ScreenClass.PHONE
    // Tabs are named by id, not by place, so a request for the terminal lands on it whatever shows.
    val tabs = developTabs(wide) + studioTabs.mapIndexed { i, st -> (DEVELOP_CORE_TABS + i) to st.label }
    // Folding the phone shut takes the workbench away: land on the project it was showing.
    if (tabs.none { it.first == tab }) tab = DEVELOP_TAB_PROJECT
    val pages = rememberSaveableStateHolder()
    var runs by rememberSaveable { mutableStateOf(false) }
    if (runs) {
        dev.fonebrew.ui.rooms.RunsScreen(onBack = { runs = false }, onOpenChat = onOpenChat)
        return
    }

    RoomWithTabs(
        title = "Develop",
        tabs = tabs.map { it.second },
        selected = tabs.indexOfFirst { it.first == tab },
        onSelect = { tab = tabs[it].first },
        actions = { HyleGlyphButton(HyleGlyph.LOOP, "Open Loops", onOpenLoops) },
    ) {
        pages.SaveableStateProvider(tab) { key(tab) { // key: a page is built anew, never drawn over the one before
            when (tab) {
                // Both own their whole height: a terminal is measured by the box it is given.
                DEVELOP_TAB_TERMINAL -> TerminalFacet()
                DEVELOP_TAB_WORKBENCH -> WorkbenchFacet()
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 48.dp),
                ) {
                    when (tab) {
                        DEVELOP_TAB_PROJECT -> dev.fonebrew.ui.develop.project.ProjectFacet()
                        DEVELOP_TAB_HARDWARE -> HardwareFacet(onOpenTerminal = { tab = DEVELOP_TAB_TERMINAL })
                        DEVELOP_TAB_AGENT -> {
                            AgentFacet()
                            Spacer(Modifier.height(20.dp))
                            dev.fonebrew.ui.rooms.SettingsLink("Past runs", { runs = true })
                        }
                        DEVELOP_TAB_AUDIT -> AuditFacet(
                            onRunPrompt = { prompt ->
                                container.sharedIntake.offer(dev.fonebrew.data.Intake(text = prompt, source = "audit"))
                                onClose()
                            },
                            onGiveAgent = { project, words ->
                                container.forTheAgent.value = project.id to words
                                container.projectDesk.open(project, dev.fonebrew.domain.project.ProjectPart.AGENT)
                                tab = DEVELOP_TAB_PROJECT
                            },
                        )
                        else -> studioTabs[tab - DEVELOP_CORE_TABS].content()
                    }
                }
            }
        } }
    }
}

/** The core tabs in the order they show, as id to name. */
internal fun developTabs(wide: Boolean): List<Pair<Int, String>> = buildList {
    add(DEVELOP_TAB_PROJECT to "Projects")
    add(DEVELOP_TAB_AGENT to "Agent")
    add(DEVELOP_TAB_TERMINAL to "Terminal")
    add(DEVELOP_TAB_HARDWARE to "Hardware")
    add(DEVELOP_TAB_AUDIT to "Audit")
    if (wide) add(DEVELOP_TAB_WORKBENCH to "Workbench")
}

/* ----------------------------------------------------------------- Builds */

/**
 * Builds (free/core): the APK artifacts your CI produced, with a sideload install. Viewing
 * builds + installing is part of the free dev loop — only the store-publish Launch tab is
 * the paid Studio layer. Reads through [dev.fonebrew.data.BuildsRepo]; install is sideload-only.
 */
@Composable
internal fun BuildsFacet() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val hosts by container.gitHostStore.hosts.collectAsState()
    var hostId by remember { mutableStateOf<String?>(null) }
    val host = hosts.firstOrNull { it.id == hostId } ?: hosts.firstOrNull()
    if (host == null) {
        Hint("No Git host connected. Add one in Settings, Dev, to see your builds.")
        return
    }
    val scope = rememberCoroutineScope()
    var builds by remember(host.id) { mutableStateOf<List<dev.fonebrew.domain.builds.Build>?>(null) }
    var why by remember(host.id) { mutableStateOf<String?>(null) }
    var tries by remember(host.id) { mutableStateOf(0) }
    LaunchedEffect(host.id, tries) { builds = null; container.buildsRepo.look(host).let { (all, trouble) -> builds = all; why = trouble } }
    if (hosts.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        hosts.forEach { h -> WireButton(h.displayName, selected = h.id == host.id, onClick = { hostId = h.id }) }
    }

    Text("${host.owner}/${host.repo}", style = MaterialTheme.typography.titleSmall)
    Text(
        if (dev.fonebrew.flavor.InvocationFeatures.INSTALLS_BUILDS) "What your Git host has built, ready to install on this phone." else "What your Git host has built. This version of Fonebrew can't install them. Open them on your Git host.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))

    when (val list = builds) {
        null -> Hint("Asking your Git host")
        else -> if (why != null) {
            Hint(why.orEmpty())
            WireButton("Try again", onClick = { tries++ })
        } else if (list.isEmpty()) {
            Hint("None yet. A release, or a branch called apk-dist with an APK in it, shows up here.")
        } else {
            for (build in list.take(8)) {
                var checks by remember(build.id) { mutableStateOf<dev.fonebrew.domain.builds.ChecksSummary?>(null) }
                LaunchedEffect(build.id) { checks = runCatching { container.buildsRepo.checks(host, build) }.getOrNull() }
                var prog by remember(build.id) { mutableStateOf<Float?>(null) }
                var failed by remember(build.id) { mutableStateOf<String?>(null) }
                WireBox {
                    Text(build.name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${build.version}, ${build.source.name.lowercase().replace('_', ' ')}" +
                            (if (build.sizeBytes > 0) ", ${build.sizeBytes / (1024 * 1024)} MB" else ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    checks?.let { c ->
                        Text(
                            "Checks: ${c.conclusion.name.lowercase()}. ${c.passed} passed, ${c.failed} failed",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    val url = container.buildsRepo.findApkUrl(build)
                    val p = prog
                    when {
                        !dev.fonebrew.flavor.InvocationFeatures.INSTALLS_BUILDS -> {}
                        url == null -> Hint("There is no file to install")
                        p == null -> WireButton("Install") {
                            prog = 0f; failed = null
                            scope.launch {
                                container.apkInstaller.downloadAndInstall(url, build.name, container.buildsRepo.headersFor(host, url), build.id) { pr ->
                                    failed = pr.error
                                    prog = if (pr.error != null || pr.done) null else pr.fraction
                                }
                            }
                        }
                        else -> Text("${(p * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                    }
                    failed?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    SelfBuildSection(host)
}

/**
 * A grouped-content box: [com.asystemofcells.hyle.cells.HylePanel].
 *
 * Public (not internal): a future dependent module's `StudioDevelopFacets` needs this
 * unqualified, the same as [WireButton]/[Hint] below. No behaviour change.
 */
@Composable
fun WireBox(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    com.asystemofcells.hyle.cells.HylePanel(modifier.padding(vertical = 4.dp), content = content)
}

/** A button that does something, or, when [selected] is given, one choice of several. */
@Composable
fun WireButton(
    label: String,
    selected: Boolean? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    if (selected == null) {
        com.asystemofcells.hyle.cells.HylePill(label, onClick, enabled = enabled, secondary = true, height = 44.dp)
    } else {
        com.asystemofcells.hyle.cells.HyleChoicePill(selected = selected, onClick = onClick, label = label, enabled = enabled)
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = com.asystemofcells.hyle.theme.LocalHyleColors.current.textMid)
}

/* ---------------------------------------------------------------- Devices */

/**
 * Devices (agentic-ide #3): run on a Pi/Dell over SSH, or flash an Arduino plugged into that
 * host via `arduino-cli` (the v1 delegate-to-Pi path — the phone never touches the board), or
 * push firmware to an ESP over the network. Recipes run through [dev.fonebrew.data.DeviceRepo];
 * the host's raw output is shown verbatim (watched object). All owner-verified — no host/board
 * in CI.
 *
 * The fourth path, direct phone↔board over USB (#4), lives here too — in [UsbFlashPanel], reached
 * by the "This phone (USB)" mode. This comment used to say it was "not here", which was the same
 * mistake the code made: the panel was mounted after an early return that fired whenever no SSH
 * host was saved, so the only host-less path was unreachable for exactly the users who needed it.
 */
@Composable
private fun HardwareFacet(onOpenTerminal: () -> Unit) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val repo = container.deviceRepo
    val store = container.remoteHostStore
    val hosts by store.hosts.collectAsState()
    val scope = rememberCoroutineScope()
    val usbAvailable = dev.fonebrew.flavor.InvocationFeatures.USB_FLASH_AVAILABLE

    // Supported boards + quick troubleshooting — the Arduino-IDE-grade framing (§7.1). All local
    // and sovereign; the four control paths below are Pi-over-SSH, Arduino-via-Pi, ESP-OTA, and
    // on-phone USB flash (CDC/Stk500/IntelHex). Device interaction is owner-verified on hardware.
    dev.fonebrew.ui.rooms.SettingsSection(
        "Boards",
        info = "A Raspberry Pi over SSH, an Arduino through a Pi running arduino-cli" +
            (if (usbAvailable) " or straight from this phone's USB port (a genuine Uno R3)" else "") +
            ", and an ESP32 or 8266 over the network. If no port shows, check the cable and the board's driver: CH340 and " +
            "CP210x clones need one this app doesn't carry. If a flash stops partway, run it again before you unplug the board.",
    ) {}

    // Audit (cluster F #1): this used to `return` right here whenever no SSH host was saved —
    // after printing a hint that promised "on-phone USB flash works without a host". UsbFlashPanel
    // is mounted below that return, so the one path that genuinely needs no host was the one path
    // a host-less user could not reach. Only the three SSH-mediated modes need a host; the USB mode
    // is now the default when there isn't one, and the SSH modes say what they're missing in place
    // instead of taking the whole screen with them.
    val hasHosts = hosts.isNotEmpty()
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hosts) {
        if (hosts.none { it.alias == selected }) selected = hosts.firstOrNull()?.alias
    }
    // Keyed on the boolean, not the list: the default mode is re-decided only when the host list
    // crosses empty↔non-empty, so an ordinary host edit never yanks you out of the mode you're in.
    var mode by remember(hasHosts) { mutableStateOf(HardwareModes.default(hasHosts, usbAvailable)) }
    // Bounded: a long compile streams thousands of chunks; a String `+=` per chunk is quadratic.
    // Append into a StringBuilder and publish the text only (same text shown as before).
    // It lives with the app, so whoever comes back to this page finds it as it is.
    val work = container.boardWork
    val outputBuf = work.heard
    var output by work::output
    var summary by work::said
    var running by work::busy
    var fqbn by remember { mutableStateOf("arduino:avr:uno") }
    var port by remember { mutableStateOf("/dev/ttyACM0") }
    var sketch by remember { mutableStateOf("~/sketches/blink") }
    var espIp by remember { mutableStateOf("") }
    var espBin by remember { mutableStateOf("") }

    fun identityFor(host: dev.fonebrew.domain.remote.RemoteHost) = store.identityOf(host.alias)
    fun runRecipe(recipe: dev.fonebrew.domain.remote.ExecRequest, parse: ((String, Int) -> String)?) {
        val host = hosts.firstOrNull { it.alias == selected } ?: return
        running = true; outputBuf.setLength(0); output = ""; summary = null
        // Not in this page's own scope: leaving it would stop the board halfway.
        container.workScope.launch {
            try { repo.exec(host, identityFor(host), store.knownHosts.value, recipe, { outputBuf.append(it); output = outputBuf.toString() }).fold(
                { code -> summary = parse?.invoke(outputBuf.toString(), code) ?: if (code == 0) "Done" else "It ended with code $code" },
                { summary = "That didn't work. " + dev.fonebrew.domain.net.Trouble.of(it, "The machine didn't do it.") + " If you have never connected to this machine, do it once in Settings, Dev." },
            ) } finally { running = false }
        }
    }
    val host = hosts.firstOrNull { it.alias == selected }
    fun arduinoTarget(): dev.fonebrew.domain.device.DeployTarget.Arduino? = runCatching {
        dev.fonebrew.domain.device.DeployTarget.Arduino(
            via = host ?: error("no host selected"),
            fqbn = dev.fonebrew.domain.device.Fqbn(fqbn.trim()),
            port = dev.fonebrew.domain.device.SerialPort(port.trim()),
        )
    }.getOrElse { summary = "The board or the port isn't written right. " + dev.fonebrew.domain.net.Trouble.of(it, "Look at the example in the box."); null }

    if (hasHosts) {
        Text("Host", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            hosts.forEach { h -> WireButton(h.alias, selected = h.alias == selected, onClick = { selected = h.alias }) }
        }
        Spacer(Modifier.height(8.dp))
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HardwareModes.available(usbAvailable).forEach { m ->
            val label = when (m) {
                HardwareMode.PI -> "Raspberry Pi"
                HardwareMode.ARDUINO -> "Arduino through a Pi"
                HardwareMode.ESP -> "ESP board"
                HardwareMode.USB -> "This phone's USB"
            }
            WireButton(label, selected = mode == m, onClick = { mode = m })
        }
    }
    Spacer(Modifier.height(6.dp))
    Hint(
        if (mode == HardwareMode.USB) {
            "On this phone. Flashes a board plugged into it, with no network."
        } else {
            "Over SSH, on the machine you picked. Your sign-in stays encrypted on this phone."
        },
    )
    Spacer(Modifier.height(8.dp))
    if (mode != HardwareMode.USB && !hasHosts) {
        Hint(
            "This runs over SSH and no machine is saved yet. Add one in Settings, Dev, and connect once to trust it. " +
                "Then a Pi, or an Arduino plugged into it, shows up here." +
                if (usbAvailable) " This phone's USB needs no other machine." else "",
        )
    } else when (mode) {
        HardwareMode.PI -> {
            WireButton("Open the terminal", onClick = onOpenTerminal)
        }
        HardwareMode.ARDUINO -> {
            com.asystemofcells.hyle.cells.HyleField(fqbn, { fqbn = it }, label = "Board, as arduino-cli names it", modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            com.asystemofcells.hyle.cells.HyleField(port, { port = it }, label = "Port on that machine", modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            com.asystemofcells.hyle.cells.HyleField(sketch, { sketch = it }, label = "Where the sketch is on that machine", modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WireButton("List boards", enabled = !running, onClick = {
                    runRecipe(dev.fonebrew.domain.device.recipe.DeviceRecipes.listBoards(), null)
                })
                WireButton("Compile", enabled = !running, onClick = {
                    arduinoTarget()?.let { t ->
                        runRecipe(dev.fonebrew.domain.device.recipe.DeviceRecipes.compile(t, sketch.trim()), dev.fonebrew.domain.device.ArduinoCli::compiled)
                    }
                })
                WireButton("Upload", enabled = !running, onClick = {
                    arduinoTarget()?.let { t ->
                        runRecipe(dev.fonebrew.domain.device.recipe.DeviceRecipes.upload(t, sketch.trim()), dev.fonebrew.domain.device.ArduinoCli::uploaded)
                    }
                })
                WireButton("Compile and upload", enabled = !running, onClick = {
                    arduinoTarget()?.let { t ->
                        runRecipe(dev.fonebrew.domain.device.recipe.DeviceRecipes.compileAndUpload(t, sketch.trim()), dev.fonebrew.domain.device.ArduinoCli::uploaded)
                    }
                })
            }
        }
        HardwareMode.ESP -> {
            com.asystemofcells.hyle.cells.HyleField(espIp, { espIp = it }, label = "Address of the ESP board", modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            com.asystemofcells.hyle.cells.HyleField(espBin, { espBin = it }, label = "Where the .bin file is on that machine", modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            WireButton(if (running) "Writing" else "Write it over the network", enabled = !running && espIp.isNotBlank() && espBin.isNotBlank(), onClick = {
                runRecipe(dev.fonebrew.domain.device.recipe.DeviceRecipes.espOta(espIp.trim(), espBin.trim()), null)
            })
        }
        HardwareMode.USB -> if (usbAvailable) UsbFlashPanel()
    }
    summary?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, style = MaterialTheme.typography.bodyMedium)
    }
    if (output.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        WireBox {
            Text(output, style = MaterialTheme.typography.labelSmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        }
    }
    if (usbAvailable) FlipperSection {
        val term = container.terminalSession
        if (term.mode.value != dev.fonebrew.data.remote.TerminalSessionHolder.FLIPPER) term.switchTo(dev.fonebrew.data.remote.TerminalSessionHolder.FLIPPER)
        onOpenTerminal()
    }
}

/** The Flipper's own command line, in the terminal. That is all this build does with one. */
@Composable
private fun FlipperSection(onOpen: () -> Unit) = dev.fonebrew.ui.rooms.SettingsSection(
    "Flipper Zero",
    info = "Plug it in with a USB cable. You type commands to it and read what it answers. Whatever the terminal is running now ends when you switch to it. Putting apps or firmware on a Flipper isn't in this build.",
) { dev.fonebrew.ui.rooms.SettingsLink("Open its console", onOpen) }

/**
 * Direct-USB flashing (agentic-ide #4) — the on-phone panel. Lists attached USB devices, takes a
 * `.hex` the user picks through SAF, has the flasher identify the board by its device signature,
 * and only then writes it via the tested STK500v1 over
 * [dev.fonebrew.data.device.CdcUsbSerialLink].
 *
 * The copy below is deliberately specific because the copy it replaces was not. That version said
 * "CDC boards only (Uno R3/Leonardo/Micro, ESP-CDC)", which reads as a support list and is not one:
 * a Leonardo/Micro is an ATmega32U4 that does enumerate as CDC and still cannot be flashed here,
 * because its Caterina bootloader speaks AVR109 rather than STK500v1; an ESP speaks the esptool ROM
 * protocol and never STK500 at all. Two independent things have to line up — the cable side (CDC)
 * and the protocol side (STK500v1) — and
 * [dev.fonebrew.domain.device.usb.AvrParts] is the table that holds both. This panel renders it
 * rather than paraphrasing it, so the list cannot drift back into optimism.
 *
 * Compilation is never on the phone — the `.hex` comes from the Arduino-via-Pi flow or a CI build.
 * Every claim about cables, resets and boards is owner-verified: there is no board, USB host or
 * emulator in this build environment (rule 6).
 */
@Composable
private fun UsbFlashPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val flasher = remember { dev.fonebrew.data.device.UsbFlasher(ctx) }
    var boards by remember { mutableStateOf(flasher.attached()) }
    var selected by remember { mutableStateOf(boards.firstOrNull { it.cdc }?.device?.deviceName ?: boards.firstOrNull()?.device?.deviceName) }
    // Android gives a board another name each time it is plugged in, and what it said of the old one no longer opens anything.
    fun lookAgain() {
        boards = flasher.attached()
        selected = dev.fonebrew.domain.device.usb.stillChosen(selected, boards.filter { it.cdc }.ifEmpty { boards }.map { it.device.deviceName }, boards.map { it.device.deviceName })
    }
    // Defaults to the one board this path can actually flash, so the wrong-board preflight is armed
    // by default instead of opt-in; "Not sure" turns it off, explicitly and visibly.
    var expected by remember { mutableStateOf<dev.fonebrew.domain.device.usb.ArduinoBoard?>(dev.fonebrew.domain.device.usb.AvrParts.DEFAULT_BOARD) }
    var hexUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var hexName by remember { mutableStateOf<String?>(null) }
    var hexPath by remember { mutableStateOf("") }
    var showPathField by remember { mutableStateOf(false) }
    val work = (ctx.applicationContext as FonebrewApp).container.cableWork
    var progress by work::said
    var mismatch by remember { mutableStateOf<dev.fonebrew.data.device.UsbFlasher.BoardMismatch?>(null) }
    var busy by work::busy

    // The picker is the primary way in. This panel's only input used to be a typed absolute path
    // read with java.io.File — and the app declares no storage permission in any manifest, so on
    // minSdk 31 that could only ever reach its own sandbox: a .hex in /sdcard/Download, which is
    // where one lands from a browser or a chat app, failed with EACCES shown as "can't read .hex".
    // SAF grants exactly the one file the user chose, which is the right amount of access for a
    // local-first app; a broad storage permission is not, and is deliberately still not requested.
    // "*/*" because .hex has no registered MIME type — filtering on text/* hides it in some pickers.
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri: android.net.Uri? ->
        if (uri != null) {
            hexUri = uri
            hexName = hexDisplayName(ctx, uri)
            hexPath = ""
            progress = null
            mismatch = null
        }
    }

    fun runFlash(overrideBoardCheck: Boolean) {
        lookAgain()
        val board = boards.firstOrNull { it.device.deviceName == selected }?.device ?: run {
            mismatch = null
            progress = if (boards.isEmpty()) "No board is plugged in now. Plug it in and try once more." else "More than one board is plugged in. Choose the one to write to above."
            return
        }
        busy = true; progress = "Asking for the USB cable"; mismatch = null
        // Not in this page's own scope: leaving it would stop the board halfway.
        (ctx.applicationContext as FonebrewApp).container.workScope.launch {
            try {
                if (!flasher.requestPermission(board)) { progress = "Android didn't let the app use the cable."; return@launch }
                val uri = hexUri
                val hex = if (uri != null) {
                    flasher.readHex(uri).getOrElse { progress = "That file can't be read. " + dev.fonebrew.domain.net.Trouble.of(it, "It should be a .hex file for this board."); return@launch }
                } else {
                    runCatching { java.io.File(hexPath.trim()).readText() }.getOrElse {
                        progress = "${hexPath.trim()} can't be read. Choose the file instead."
                        return@launch
                    }
                }
                flasher.flash(
                    board,
                    hex,
                    expectedPart = expected?.part,
                    allowBoardMismatch = overrideBoardCheck,
                ) { progress = it }.onFailure { e ->
                    // A wrong-board refusal is recoverable and gets its own confirm affordance; every
                    // other failure is just a message. Nothing was written in either case.
                    if (e is dev.fonebrew.data.device.UsbFlasher.BoardMismatch) mismatch = e
                    progress = if (e is dev.fonebrew.data.device.UsbFlasher.BoardMismatch) e.message else "That didn't work. " + dev.fonebrew.domain.net.Trouble.of(e, "Unplug the board, plug it in again and try once more.")
                }
            } finally {
                busy = false
            }
        }
    }

    dev.fonebrew.ui.rooms.SettingsSection(
        "Over the cable", trailing = { WireButton("Look again", onClick = ::lookAgain) },
        info = "Writes a finished .hex file to a board plugged into this phone. It works with a genuine Uno R3 and other ATmega328 or 168 boards that run Optiboot and appear as USB-CDC. " +
            "It can't write to a Micro, Leonardo, Pro Micro or LilyPad USB (they speak AVR109), a Mega 2560 (STK500v2), or boards with a CH340, CP210x or FTDI chip, which need a driver Fonebrew doesn't have. " +
            "The phone doesn't compile; the file comes from a computer or a build. Nothing is written until the board has said what it is. This is experimental.",
    ) {
    if (boards.isEmpty()) {
        Hint("No board yet. Plug one in with a USB cable.")
    } else {
        boards.forEach { b ->
            WireButton(
                b.label + if (b.cdc) "" else ", which the phone can't open",
                selected = b.device.deviceName == selected,
                onClick = { selected = b.device.deviceName },
            )
        }
        Spacer(Modifier.height(4.dp))
        Hint("What kind of board it is gets checked before anything is written.")
    }
    }

    Spacer(Modifier.height(10.dp))
    Text("What is the file built for?", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        dev.fonebrew.domain.device.usb.AvrParts.BOARDS.forEach { b ->
            WireButton(
                b.displayName,
                selected = expected?.displayName == b.displayName,
                onClick = { expected = b; mismatch = null },
            )
        }
        WireButton("Not sure", selected = expected == null, onClick = { expected = null; mismatch = null })
    }
    Spacer(Modifier.height(4.dp))
    val chosen = expected
    if (chosen == null) {
        Hint(
            "The board is still asked what it is, and anything that can't be written to is refused. What it can't catch is the wrong one of two boards that both work.",
        )
    } else {
        Hint(chosen.why)
        if (chosen.verdict != dev.fonebrew.domain.device.usb.UsbFlashVerdict.SUPPORTED) {
            Hint("This will stop when the board says what it is, and write nothing. You can still try, in case the label on the board is wrong.")
        }
    }

    Spacer(Modifier.height(10.dp))
    Text("The file", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WireButton(if (hexUri == null) "Choose the .hex file" else "Choose another file", enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) })
        WireButton(if (showPathField) "Hide the path" else "Type a path", selected = showPathField, onClick = { showPathField = !showPathField })
    }
    hexName?.let { Spacer(Modifier.height(4.dp)); Hint("Picked: $it") }
    if (showPathField) {
        Spacer(Modifier.height(6.dp))
        com.asystemofcells.hyle.cells.HyleField(
            hexPath,
            { hexPath = it; if (it.isNotBlank()) { hexUri = null; hexName = null } },
            label = "Path inside Fonebrew's storage",
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Hint("A path only reaches files inside Fonebrew's own storage. For anything else, choose the file.")
    }

    Spacer(Modifier.height(8.dp))
    WireButton(
        if (busy) "Writing" else "Write to the board",
        enabled = !busy && (hexUri != null || hexPath.isNotBlank()),
        onClick = { runFlash(overrideBoardCheck = false) },
    )
    mismatch?.let { m ->
        AskSheet(
            "This isn't the board the file is for", "It says it is a ${m.found.name}, and the file is for a ${m.expected.name}. Nothing has been written.",
            "Write it anyway", { mismatch = null; runFlash(overrideBoardCheck = true) }, { mismatch = null },
        )
    }
    progress?.let { Spacer(Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.bodyMedium) }
}

/** The picked document's own name, for the "Picked: …" line — a SAF uri's path is not showable. */
private fun hexDisplayName(context: android.content.Context, uri: android.net.Uri): String? =
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
