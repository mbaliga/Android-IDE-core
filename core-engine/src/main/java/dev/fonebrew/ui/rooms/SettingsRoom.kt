@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.fonebrew.ui.rooms

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.net.Trouble
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.asystemofcells.hyle.component.HyleContextMenu
import com.asystemofcells.hyle.component.HyleTree
import dev.fonebrew.data.GitBrowse
import dev.fonebrew.data.GitTransport
import dev.fonebrew.domain.builds.Build
import dev.fonebrew.domain.builds.CiTrigger
import dev.fonebrew.domain.builds.Workflow
import dev.fonebrew.domain.builds.WorkflowRun
import androidx.compose.material3.LinearProgressIndicator
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cost.UsagePricing
import dev.fonebrew.domain.codelens.CodeLens
import dev.fonebrew.domain.council.Generator
import dev.fonebrew.domain.council.SeveralModels
import dev.fonebrew.ui.codelens.CodeLensScreen
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.inference.EngineGenerator
import dev.fonebrew.domain.cloud.KnownProvider
import dev.fonebrew.domain.cloud.OfferedModel
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.cloud.ServerAddress
import dev.fonebrew.domain.image.ImageProviderKind
import dev.fonebrew.domain.object3d.Object3dCloudProvider
import dev.fonebrew.flavor.InvocationFeatures
import dev.fonebrew.ui.SettingsViewModel
import com.asystemofcells.hyle.cells.HyleField as DesktopHyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.cells.HyleDropdownField
import dev.fonebrew.ui.theme.ThemePicker
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import dev.fonebrew.domain.git.GitLookupApi

/** The four settings pages. Shared with whatever sends someone here for one specific thing. */
internal enum class SettingsTab(val label: String) {
    GENERAL("General"), MODELS("Models"), DEV("Dev"), ABOUT("About")
}

// Providers split by where they run: on-device (the default, rule 2) vs watched cloud.
private enum class ProviderScope { LOCAL, CLOUD }

private enum class ModelModality(val label: String) {
    TEXT("Text"), IMAGE("Image"), VIDEO("Video"), OBJECT3D("3D")
}

/**
 * The room parked off the RIGHT edge (IA §C): **configuration only, never a launcher.** Every cloud
 * provider is a **watched object**: opt-in, isolated, never a hidden default; keys stay in the
 * Android Keystore.
 *
 * Full-screen sub-surfaces (Me · Myself · I, Free tiers, Remote, Git) render in a hoisted
 * [overlay] slot at the room root, OUTSIDE the scrolling content: a scrollable child measured
 * inside a verticalScroll parent gets an infinite height constraint and crashes (the PR #39 fix).
 *
 * [extraGlobalRows] mirrors [dev.fonebrew.ui.rooms.ProductRoomFree]'s `extraTabs` seam: it lets an
 * above-core layer append rows to the bottom of the General tab without this file referencing it.
 * [tabRequest] opens one page from elsewhere ("Use my own key" lands on Models).
 */
@Composable
internal fun SettingsRoom(
    onShowSpatialMap: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
    extraGlobalRows: List<@Composable () -> Unit> = emptyList(),
    tabRequest: SettingsTab? = null,
    onTabRequestConsumed: () -> Unit = {},
    onOpenTerminal: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(SettingsTab.GENERAL) }
    var overlay by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    BackHandler(enabled = overlay != null) { overlay = null }
    LaunchedEffect(tabRequest) {
        if (tabRequest != null) {
            overlay = null
            tab = tabRequest
            onTabRequestConsumed()
        }
    }
    val pages = rememberSaveableStateHolder()

    Box(Modifier.fillMaxSize()) {
        RoomWithTabs(
            title = "Settings",
            tabs = SettingsTab.entries.map { it.label },
            selected = tab.ordinal,
            onSelect = { tab = SettingsTab.entries[it] },
        ) {
            // Each page keeps its own place, so coming back to one doesn't start it from the top.
            pages.SaveableStateProvider(tab.name) { key(tab) { // key: a page is built anew, never drawn over the one before
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp).padding(bottom = 48.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val open: (@Composable () -> Unit) -> Unit = { overlay = it }
                    val close = { overlay = null }
                    when (tab) {
                        SettingsTab.GENERAL -> GeneralSettings(onShowSpatialMap, open, close, extraGlobalRows)
                        SettingsTab.MODELS -> ModelsSettings(viewModel, open, close)
                        SettingsTab.DEV -> DevSettings(open, close, onOpenTerminal)
                        SettingsTab.ABOUT -> AboutSettings(open, close)
                    }
                }
            } }
        }
        overlay?.invoke()
    }
}

/**
 * The Models tab: what the models make, then where they run. On-device is the default (rule 2).
 * Video has no engine wired yet and says so (rule 6); 3D has both an on-device path (the active
 * chat model, [Object3dOnDeviceSettings]) and watched cloud providers ([Object3dCloudSettings]).
 */
@Composable
private fun ColumnScope.ModelsSettings(
    viewModel: SettingsViewModel,
    openOverlay: (@Composable () -> Unit) -> Unit,
    closeOverlay: () -> Unit,
) {
    var modality by rememberSaveable { mutableStateOf(ModelModality.TEXT) }
    var scope by rememberSaveable { mutableStateOf(ProviderScope.LOCAL) }
    val wanted = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container.ownKeyWanted
    val keyWanted by wanted.collectAsState()
    LaunchedEffect(keyWanted) { if (keyWanted) { modality = ModelModality.TEXT; scope = ProviderScope.CLOUD; wanted.value = false } }
    SettingsSection("Models") {
        SettingsChoice(null, ModelModality.entries.map { it to it.label }, modality) { modality = it }
        SettingsChoice(
            null,
            listOf(ProviderScope.LOCAL to "On this phone", ProviderScope.CLOUD to "Cloud, your key"),
            scope,
        ) { scope = it }
    }
    when (modality) {
        ModelModality.TEXT -> {
            if (scope == ProviderScope.CLOUD) TextSettings(viewModel)
            else LocalModels("chat")
            SettingsLink("Let this phone choose", { openOverlay { ChooserScreen(onClose = closeOverlay) } }, "Who answers what")
        }
        ModelModality.IMAGE ->
            if (scope == ProviderScope.CLOUD) ImageSettings(viewModel)
            else LocalModels("image")
        ModelModality.VIDEO ->
            if (scope == ProviderScope.CLOUD) VideoSettings()
            else SettingsNote("Models that make video need more memory than a phone gives an app, so none is offered here. A cloud provider with your own key can make one.")
        ModelModality.OBJECT3D ->
            if (scope == ProviderScope.CLOUD) Object3dCloudSettings(viewModel) else Object3dOnDeviceSettings()
    }
    if (scope == ProviderScope.CLOUD) {
        SettingsLink("Free tiers", { openOverlay { FreeTiersScreen(onClose = closeOverlay) } }, "What is free today")
    }
    dev.fonebrew.ui.semantic.SemanticSettingsSection()
}


/**
 * On-device models for a modality — the cards render directly here now (owner ask: "the model
 * cards are still hidden behind a button"), no extra tap into a separate overlay screen.
 * [ChatOnDeviceShelf]/[ImageOnDeviceShelf]'s [Coverflow] pager used to need [SettingsRoom]'s
 * hoisted `overlay` slot because a `HorizontalPager` measured inside a `verticalScroll` parent
 * (this room's own scrolling content) gets an infinite height constraint and crashes (PR #39);
 * [Coverflow] now gives its own pager an explicit bounded height instead (see its KDoc in
 * ModelsRoom.kt), so it no longer needs a dedicated full-screen host and renders straight into
 * this already-scrolling column — no Chat/Image/Bring-your-own tabs and no On-device/Cloud
 * toggle to re-pick (owner-flagged as duplicative: both choices were already made one level up,
 * in this very screen).
 */
@Composable
private fun LocalModels(kind: String) {
    val container = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container
    when (kind) {
        "image" -> {
            val imagesVm: dev.fonebrew.ui.ImagesViewModel =
                viewModel(factory = dev.fonebrew.ui.ImagesViewModel.Factory)
            ImageOnDeviceShelf(
                downloads = container.downloadCenter,
                imagesViewModel = imagesVm,
            )
        }
        else -> {
            val modelsVm: dev.fonebrew.ui.ModelsViewModel =
                viewModel(factory = dev.fonebrew.ui.ModelsViewModel.Factory)
            ChatOnDeviceShelf(
                downloads = container.downloadCenter,
                modelsViewModel = modelsVm,
            )
        }
    }
}

/** Who answers when a chat starts, and which of that leaves the phone. */
@Composable
private fun NewChatsSection(container: dev.fonebrew.di.AppContainer) {
    val session = container.sessionStore
    val council by session.councilDefault.collectAsState()
    val activeId by session.activeModelId.collectAsState()
    val voices by container.councilStore.participants.collectAsState()
    val added by container.councilStore.cloudModels.collectAsState()
    val cloud = remember(council, activeId, voices, added) {
        val specs = container.modelRegistry.allSpecs().filter { container.engineProvider.isRunnable(it) }
        val active = activeId?.let { container.modelRegistry.byId(it) }
        SeveralModels.cloudNames(
            if (council == "MODELS") SeveralModels.asked(specs, active, added)
            else voices.filter { it.on }.ifEmpty { voices }.mapNotNull { v -> v.modelId?.let { container.modelRegistry.byId(it) } ?: active }.filter { container.engineProvider.isRunnable(it) },
        )
    }
    SettingsSection("New chats", info = "Who answers when a conversation starts. You can change it in any chat, from its menu under Who answers.") {
        SettingsChoice(null, listOf("SINGLE" to "One model", "PERSONAS" to "Personas", "MODELS" to "Several models"), council, session::setCouncilDefault)
        SeveralModels.forNewChats(council, cloud)?.let { SettingsNote(it) }
    }
}

@Composable
private fun GeneralSettings(
    onShowSpatialMap: () -> Unit,
    openOverlay: (@Composable () -> Unit) -> Unit,
    closeOverlay: () -> Unit,
    extraGlobalRows: List<@Composable () -> Unit> = emptyList(),
) {
    val context = LocalContext.current
    val container = (context.applicationContext as dev.fonebrew.FonebrewApp).container
    val session = container.sessionStore

    SettingsLink("Me · Myself · I", { openOverlay { MeScreen(onClose = closeOverlay) } }, "Accounts and usage")

    SettingsSection("Look") { ThemePicker() }

    SettingsSection("Getting around") {
        val mode by container.interactionMode.mode.collectAsState()
        var picking by remember { mutableStateOf(false) }
        SettingsLink(
            "Layout",
            { picking = true },
            if (mode == com.asystemofcells.interactionmode.InteractionMode.ASOC) "asoc: rooms" else "Regular: tabs",
        )
        if (picking) InteractionModePickerSheet(onDismiss = { picking = false })
        if (LocalOpenMap.current != null) SettingsLink("How the rooms fit together", onShowSpatialMap)
        val tabs by session.tabBarPosition.collectAsState()
        SettingsChoice("Tabs inside a room", listOf("TOP" to "Top", "BOTTOM" to "Bottom"), tabs, session::setTabBarPosition)
        val fact by session.headerIndicator.collectAsState()
        SettingsChoice(
            "Under the chat's title",
            listOf("NONE" to "Model only", "SOVEREIGNTY" to "Kept on phone", "QUOTA" to "Cloud requests today", "TIME" to "Chat age"),
            fact,
            session::setHeaderIndicator,
        )
    }

    SettingsSection("While you're away", info = "A loop, the agent and a reply carry on when you leave Fonebrew. This tells you when one finishes or needs you. If your phone hides sensitive notifications, its locked screen shows only that something finished, and not what.") {
        val tell by session.finishedNotices.collectAsState()
        var allowed by remember { mutableStateOf(dev.fonebrew.service.WorkNoticePoster.allowed(context)) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
        SettingsSwitch("Tell me when work finishes", tell && allowed, { on ->
            session.setFinishedNotices(on)
            if (on && !allowed && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        })
        if (tell && !allowed) {
            SettingsLink("Android is holding these back", {
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }
            }, "Allow in settings")
        }
    }

    NewChatsSection(container)

    // One switch per gesture the message drag detector arbitrates: every gesture can be turned off,
    // and its action is always still on the message's own menu.
    SettingsSection("Message gestures", info = "Hold a message for a moment, then pull. Everything a gesture does is also on the message's menu.") {
        val verdict by session.gestureVerdictDragEnabled.collectAsState()
        SettingsSwitch("Pull up or down to rate", verdict, session::setGestureVerdictDragEnabled)
        val quote by session.gestureQuoteReplyEnabled.collectAsState()
        SettingsSwitch("Pull left to reply, right to quote", quote, session::setGestureQuoteReplyEnabled)
        val fan by session.gestureRadialFanEnabled.collectAsState()
        SettingsSwitch("Pull right and hold to branch", fan, session::setGestureRadialFanEnabled)
    }

    SettingsSection(
        "From other apps",
        info = "Select text anywhere and choose Fonebrew, or share text and pictures to it. To use the assist gesture, " +
            "make Fonebrew the digital assistant app in Android's own settings, under Apps, Default apps.",
    ) {
        if (InvocationFeatures.BUBBLE_AVAILABLE) {
            var bubbleOn by remember { mutableStateOf(InvocationFeatures.bubbleOn()) }
            SettingsSwitch(
                "Floating bubble",
                bubbleOn,
                { on ->
                    if (!on) {
                        InvocationFeatures.stopBubble(context)
                        bubbleOn = false
                    } else if (!android.provider.Settings.canDrawOverlays(context)) {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:${context.packageName}"),
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } else {
                        InvocationFeatures.startBubble(context)
                        bubbleOn = true
                    }
                },
                info = "Tap it to open Fonebrew. Hold it to read the text on the screen behind it. Android asks you to allow it first. Then come back and turn it on.",
            )
        }
        // Widgets are glanced at by anyone holding the phone: your own words stay off them until
        // you turn them on here. Default OFF.
        val widgets by container.widgetPrivacy.state.collectAsState()
        SettingsSwitch(
            "Task names on the home screen", widgets.showTaskTitles, container.widgetPrivacy::setShowTaskTitles,
            info = "Off, the widget shows when things are due and how many. Tasks made from a chat never show their name.",
        )
        SettingsSwitch(
            "Loop names on the home screen", widgets.showLoopNames, container.widgetPrivacy::setShowLoopNames,
            info = "Off, the widget shows only whether loops are running and what they spent.",
        )
    }

    SettingsSection("Your data", info = dev.fonebrew.domain.backup.COPY_IS) {
        val copies = container.copyOfEverything
        val busy by copies.busy.collectAsState()
        val note by copies.note.collectAsState()
        val app = context.applicationContext
        val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) copies.save({ runCatching { android.provider.DocumentsContract.deleteDocument(app.contentResolver, uri) } }) { app.contentResolver.openOutputStream(uri, "wt") }
        }
        val bringFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) copies.bringBack { app.contentResolver.openInputStream(uri) }
        }
        SettingsLink("Save a copy", { if (!busy) saveTo.launch("Fonebrew ${java.time.LocalDate.now()}.zip") })
        SettingsLink("Bring back a copy", { if (!busy) bringFrom.launch(arrayOf("application/zip", "application/json", "application/octet-stream")) })
        note?.let { SettingsNote(it) }
        val observer by session.observerEnabled.collectAsState()
        SettingsSwitch(
            "Describe the shape of my chats", observer, session::setObserverEnabled,
            info = "Counts messages, forks and hand-offs on this phone and shows them in Tree, under Map. It interprets nothing.",
        )
    }

    CopiesByItselfSection()
    dev.fonebrew.ui.SetAsideSection()

    if (extraGlobalRows.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        for (row in extraGlobalRows) row()
    }
}

/**
 * The "Interaction style" row's picker (bifurcation wave 1, owner ruling 2026-09-15) — the same
 * [HyleModePicker] + [dev.fonebrew.ui.mode.InteractionModeOptions] copy the onboarding
 * mode-choice page uses (see that file's KDoc), in a [ModalBottomSheet] rather than this room's
 * own full-screen `overlay` slot (matches [GitHostActionsSheet]'s idiom below — a small,
 * self-dismissing pick doesn't need the room-root overlay). Switching updates live: [onDismiss]
 * fires on selection, and [dev.fonebrew.data.InteractionModeBridge.setMode] recomposes
 * [dev.fonebrew.ui.AppRoot]'s shell choice on the next frame, with no restart.
 */
@Composable
private fun InteractionModePickerSheet(onDismiss: () -> Unit) {
    val container = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container
    val currentMode by container.interactionMode.mode.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Layout", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            com.asystemofcells.hyle.cells.HyleModePicker(
                selected = currentMode.name,
                options = dev.fonebrew.ui.mode.InteractionModeOptions,
                onSelect = { id ->
                    container.interactionMode.setMode(com.asystemofcells.interactionmode.InteractionMode.valueOf(id))
                    onDismiss()
                },
            )
        }
    }
}

/** Your repositories, your own machines and the instruments: everything Develop leans on. */
@Composable
private fun DevSettings(
    openOverlay: (@Composable () -> Unit) -> Unit,
    closeOverlay: () -> Unit,
    onOpenTerminal: () -> Unit,
) {
    val container = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container
    val session = container.sessionStore

    SettingsSection("Git hosts", info = "Connect a repository you own on GitHub, GitLab, Bitbucket, Gitea, Forgejo or any Git address, to keep your chats and loops there and give the coding assistant your code. The app talks only to that host, and your token is encrypted on this phone.") {
        GitConnect()
    }
    SettingsSection("Builds", info = "App builds from your connected host. The full build installs them from here; the Play build can't.") {
        BuildsSection()
    }
    SettingsSection(
        "Your machines",
        trailing = { dev.fonebrew.ui.guide.HelpIcon(dev.fonebrew.domain.guide.Guides.CONNECT_SSH) },
    ) {
        val hosts by container.remoteHostStore.hosts.collectAsState()
        SettingsLink(
            "Connect over SSH",
            { openOverlay { dev.fonebrew.ui.remote.RemoteScreen(onClose = closeOverlay, onOpenTerminal = { closeOverlay(); onOpenTerminal() }) } },
            if (hosts.isEmpty()) "None yet" else "${hosts.size} saved",
        )
    }
    SettingsSection("Instruments") {
        val entropy by session.entropyColoring.collectAsState()
        SettingsSwitch("Tint words by how sure the model was", entropy, session::setEntropyColoring)
        val ctrlC by session.terminalCtrlCButton.collectAsState()
        SettingsSwitch(
            "Ctrl-C button in the terminal", ctrlC, session::setTerminalCtrlCButton,
            info = "Turn it off if your keyboard has a control key. Typing /ctrlc works either way.",
        )
    }
}

/** Version + local-first blurb, plus (debug builds only) a long-press to preview the
 *  crash-recovery screen without a real crash. Fonebrew leads the About text (owner instruction,
 *  reunification-merge session) — the Konkani-etymology sentence for the Aarso mirror lens, when
 *  it's kept at all, only ever follows it, never opens the paragraph.
 *
 *  :core-engine deliberately carries no versionName/DEBUG flag of its own that a future
 *  Studio :app consuming this same module could rely on having the same value for (see
 *  [dev.fonebrew.core_engine.BuildConfig] — an application-module concern), so the shipping
 *  app's own versionName is read live via PackageManager rather than a baked-in BuildConfig
 *  constant from a specific :app. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AboutSettings(openOverlay: (@Composable () -> Unit) -> Unit, closeOverlay: () -> Unit) {
    val context = LocalContext.current
    val appVersionName = remember(context) { dev.fonebrew.ui.appVersion(context) }
    Text(
        "Fonebrew $appVersionName\n\n" +
            "Your conversations, models and keys live on this phone. No analytics, no telemetry. " +
            "Cloud models run only when you use them, and only with the provider you set up.\n\n" +
            "Its self-reflection lens is Aarso, Konkani for “mirror”.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        // Debug-only: long-press the version to preview the crash-recovery screen without
        // actually crashing (com.asystemofcells:crash-recovery — see that repo's README). Never
        // reachable from a release build.
        modifier = if (dev.fonebrew.core_engine.BuildConfig.DEBUG) {
            Modifier.combinedClickable(
                onClick = {},
                onLongClick = {
                    context.startActivity(
                        com.asystemofcells.crashrecovery.CrashRecovery.previewIntent(
                            context,
                            appLabel = "Fonebrew",
                            style = dev.fonebrew.ui.theme.FonebrewCrashRecoveryStyle,
                        ),
                    )
                },
            )
        } else {
            Modifier
        },
    )

    SettingsLink("What leaves this phone", { openOverlay { WhatLeavesScreen(onClose = closeOverlay) } }, "Every connection, listed")

    SettingsSection("What this build can do") { dev.fonebrew.ui.develop.CapabilitiesFacet() }

    // S-new seam: license/entitlement status is Studio-side (validate-now/deactivate) — see
    // SettingsEntitlementSlot's KDoc. Renders nothing (not even a divider) in the bare open
    // core, where content is always null.
    SettingsEntitlementSlot.content?.let { installed ->
        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        installed()
    }
}

@Composable
private fun TextSettings(viewModel: SettingsViewModel) {
    val providers by viewModel.providers.collectAsState()
    var editing by remember { mutableStateOf<CloudProvider?>(null) }
    // Nothing connected yet is the one time the form is what someone came for.
    var adding by rememberSaveable { mutableStateOf(false) }
    SettingsSection("Your providers", info = "A cloud model runs only when you choose it. Keys are encrypted on this phone and sent only to the provider you use.") {
        for (p in providers) {
            ProviderLine(
                p.displayName, p.model, viewModel.hasKey(p),
                onEdit = { editing = p; adding = false },
                onRemove = { if (editing?.id == p.id) editing = null; viewModel.remove(p.id) },
            )
        }
        if (editing == null && !adding && providers.isNotEmpty()) {
            HylePill("Add a provider", { adding = true }, secondary = true, glyph = HyleGlyph.ADD)
        } else {
            Text(
                editing?.let { "Edit ${it.displayName}" } ?: "Add a provider",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 12.dp),
            )
            ProviderForm(
                editing = editing,
                onSave = { id, name, kind, baseUrl, model, ctx, vision, key ->
                    viewModel.save(id, name, kind, baseUrl, model, ctx, vision, key)
                    editing = null
                    adding = false
                },
                onCancelEdit = { editing = null; adding = false },
            )
        }
    }

    if (providers.isNotEmpty()) {
        MonthlyLimits(providers)
        ProviderPricingSection(viewModel, providers)
    }
}

/**
 * The "Provider pricing" form (Cost epic, last mile — `docs/design/cost.md`'s binding
 * sovereignty stance: **the engine never invents the numbers**). One row per configured cloud
 * text provider, keyed by the exact [dev.fonebrew.domain.model.ModelSpec.tokenizerId]
 * (`cloud:$model`, [dev.fonebrew.inference.toSpec]) a real chat/loop turn on that provider
 * prices against — so a rate set here is guaranteed to be the rate that turn actually gets
 * charged, never a parallel number that silently drifts from what
 * [dev.fonebrew.domain.cost.PricingBook.priceFor] resolves at generation time. Plus one
 * fallback-price row (used for any priced-elsewhere model with no row of its own) and a
 * display-currency preference — a plain ISO-4217 code; this never fetches an exchange rate
 * (binding rule 1). Also hosts the **"Per-turn cost in chat"** toggle (Lane G / owner ruling
 * 2026-09-06, item G G1-MODIFIED) — same region, since it governs how the currency/rates below
 * ever surface inline in Chat.
 *
 * [dev.fonebrew.ui.state.PricingFormPresenter] does the actual derivation/parsing (pure,
 * JVM-tested); this composable is thin glue over it plus [SettingsViewModel]'s [PricingStore]
 * passthrough. The per-turn-cost toggle itself reads/writes [dev.fonebrew.data.SessionStore]
 * directly (same idiom as every other boolean Settings switch in this file) since it isn't part
 * of [PricingBook] state.
 */
@Composable
private fun ProviderPricingSection(viewModel: SettingsViewModel, providers: List<CloudProvider>) {
    val book by viewModel.pricingBook.collectAsState()
    val currencyCode by viewModel.currencyCode.collectAsState()

    SettingsSection(
        "What it costs",
        info = "Fonebrew never looks up a price. Enter what your provider charges for a million tokens, the way its price page " +
            "lists it, such as 3 and 15. Every figure in the app is worked out from what you typed. Without a price, a spending limit can't be kept.",
    ) {
        // Lane G / owner ruling 2026-09-06 (open-ux-decisions.md item G, G1-MODIFIED): the per-turn
        // line exists only behind this intentional, default-OFF toggle.
        val session = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container.sessionStore
        val perTurn by session.perTurnCostInChat.collectAsState()
        SettingsSwitch(
            "Show cost under cloud replies", perTurn, session::setPerTurnCostInChat,
            info = "Only when the provider reported what the reply used. Replies from this phone cost nothing and show nothing.",
        )
    }

    CurrencyChoice(currencyCode)

    val rows = dev.fonebrew.ui.state.PricingFormPresenter.rows(
        book,
        providers.map { "cloud:${it.model}" to "${it.displayName} · ${it.model}" },
    )
    SettingsNote("Prices are in $currencyCode for a million tokens. Input is what you send, output is what it answers.")
    rows.forEach { row ->
        val own = row.origin == dev.fonebrew.ui.state.PriceOrigin.EXPLICIT
        PriceEditor(
            title = row.label, from = if (row.asksIfFree) "Is it free?" else priceOriginBadge(row.origin),
            price = row.pricing.takeIf { own }, currency = currencyCode,
            onSave = { pricing -> viewModel.setModelPrice(row.tokenizerId, pricing) },
            onClear = { viewModel.clearModelPrice(row.tokenizerId) }.takeIf { own },
        )
    }

    Text("Any other cloud model", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val guess = book.fallback == UsagePricing.CONSERVATIVE_DEFAULT
    PriceEditor(
        title = "Its price", from = if (guess) "A guess. Set your own" else "Set by you",
        price = book.fallback, currency = currencyCode, onSave = viewModel::setFallbackPrice,
        onClear = { viewModel.setFallbackPrice(UsagePricing.CONSERVATIVE_DEFAULT) }.takeIf { !guess },
    )
}

/** The currency every amount is typed and shown in. Changing it takes off what was typed in the old one, so it asks first. */
@Composable
private fun CurrencyChoice(currencyCode: String) {
    val money = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container.moneySettings
    var draft by remember(currencyCode) { mutableStateOf(currencyCode) }
    var asking by remember { mutableStateOf<Pair<String, String>?>(null) }
    val known = dev.fonebrew.domain.cost.CurrencyPref.isValid(draft)
    val to = draft.trim().uppercase(java.util.Locale.ROOT)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DesktopHyleField(
            value = draft,
            onValueChange = { draft = it.take(3) },
            label = "Currency code",
            isError = draft.isNotBlank() && !known,
            supportingText = if (draft.isNotBlank() && !known) "Not a recognised code" else null,
            modifier = Modifier.width(180.dp),
        )
        HylePill("Set", onClick = { asking = to to money.atStake().words(to) }, enabled = known && to != currencyCode)
    }
    asking?.let { (code, words) ->
        dev.fonebrew.ui.develop.AskSheet("Change to $code?", words, "Change to $code", { asking = null; money.changeCurrency(code) }, { asking = null })
    }
}

/** Where a price comes from, in words. */
private fun priceOriginBadge(origin: dev.fonebrew.ui.state.PriceOrigin): String = when (origin) {
    dev.fonebrew.ui.state.PriceOrigin.EXPLICIT -> "Set by you"
    dev.fonebrew.ui.state.PriceOrigin.CUSTOM_FALLBACK -> "No price. Counted as any other"
    dev.fonebrew.ui.state.PriceOrigin.DEFAULT_PLACEHOLDER -> "No price yet"
}

/** One model's two prices for a million tokens, or that it is free. [price] is null while none is set, and
 *  then the fields are empty: a guess is never shown as if it had been typed. */
@Composable
private fun PriceEditor(
    title: String,
    from: String,
    price: UsagePricing?,
    currency: String,
    onSave: (UsagePricing) -> Unit,
    onClear: (() -> Unit)?,
) {
    val form = dev.fonebrew.ui.state.PricingFormPresenter
    var input by remember(price, currency) { mutableStateOf(form.draft(price?.input, currency)) }
    var output by remember(price, currency) { mutableStateOf(form.draft(price?.output, currency)) }
    var free by remember(price, currency) { mutableStateOf(price?.saidFree == true) }
    val parsed = form.parsePricing(input, output, free, currency)

    HylePanel(modifier = Modifier.padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(from, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        if (!free) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PriceField(input, { input = it }, "Input, per million", currency, Modifier.weight(1f))
            PriceField(output, { output = it }, "Output, per million", currency, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.asystemofcells.hyle.cells.HyleChoicePill(free, { free = !free }, "Free")
            HylePill("Save", onClick = { parsed?.let(onSave) }, enabled = parsed != null && parsed != price)
            onClear?.let { HylePill("Clear", it, tone = HylePillTone.TEXT) }
        }
    }
}

@Composable
private fun PriceField(value: String, onValue: (String) -> Unit, label: String, currency: String, modifier: Modifier) {
    val wrong = dev.fonebrew.ui.state.PricingFormPresenter.parseRate(value, currency).error
    DesktopHyleField(
        value = value, onValueChange = onValue, label = label, isError = wrong != null, supportingText = wrong,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = modifier,
    )
}

@Composable
private fun ImageSettings(viewModel: SettingsViewModel) {
    val imageProviders by viewModel.imageProviders.collectAsState()
    SettingsSection("Your providers", info = "Pictures are made on this phone unless you choose one of these. Keys are encrypted on this phone and sent only to the provider you use.") {
        for (p in imageProviders) ProviderLine(p.displayName, p.model, viewModel.hasImageKey(p.id), null) { viewModel.removeImage(p.id) }
        ImageProviderForm(onSave = viewModel::saveImage)
    }
}

/** docs/design/objects-3d.md §1/§4: "On-device explains the procedural path (uses the active
 *  chat model — nothing extra to download)." Unlike Image/Text, there is no separate on-device
 *  3D model to manage — [dev.fonebrew.inference.object3d.ProceduralObjectEngine] prompts whatever
 *  chat model is already active, so this tab is explanatory only, not another Models shelf. */
@Composable
private fun Object3dOnDeviceSettings() {
    SettingsNote("Your chat model draws 3D objects, so there is nothing extra to download. Start one from the + in Chat.")
}

/** docs/design/objects-3d.md §1/§5: Meshy/Tripo provider configs, each a watched object
 *  (binding rule 2) — same shape as [ImageSettings], key encrypted via [KeystoreSecret] on save. */
@Composable
private fun Object3dCloudSettings(viewModel: SettingsViewModel) {
    val object3dProviders by viewModel.object3dProviders.collectAsState()
    SettingsSection("Your providers", info = "3D objects are made on this phone unless you choose one of these. Keys are encrypted on this phone and sent only to the provider you use.") {
        for (p in object3dProviders) ProviderLine(p.displayName, p.kind.label, viewModel.hasObject3dKey(p.id), null) { viewModel.removeObject3d(p.id) }
        Object3dProviderForm(onSave = viewModel::saveObject3d)
    }
}

@Composable
private fun Object3dProviderForm(onSave: (Object3dCloudProvider, String, String, String) -> Unit) {
    var kind by remember { mutableStateOf<Object3dCloudProvider?>(null) }
    var apiKey by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsChoice(null, Object3dCloudProvider.entries.map { it to it.label }, kind) { kind = it }
        val who = kind ?: return@Column
        KeyField(apiKey) { apiKey = it }
        HylePill("Add", onClick = { onSave(who, who.label, who.apiBaseUrl, apiKey.trim()); apiKey = ""; kind = null }, enabled = apiKey.isNotBlank())
    }
}

/** Who can make a video, with the person's own key. Each is a watched object, asked for one video at a time. */
@Composable
private fun VideoSettings() {
    val store = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container.videoProviderStore
    val providers by store.providers.collectAsState()
    var kind by remember { mutableStateOf<dev.fonebrew.domain.video.VideoProviderKind?>(null) }
    var key by remember { mutableStateOf("") }
    SettingsSection("Your providers", info = "Making a video always uses one of these, and you see what it costs before you start. Keys are encrypted on this phone and sent only to the provider you use.") {
        for (p in providers) ProviderLine(p.name, "from " + dev.fonebrew.domain.video.VideoPrice.of(p.kind, p.kind.seconds.first()).removePrefix("about ") + " a video", store.hasKey(p.id), null) { store.remove(p.id) }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsChoice(null, dev.fonebrew.domain.video.VideoProviderKind.entries.map { it to it.label }, kind) { kind = it }
            val who = kind ?: return@Column
            SettingsNote("You get a key at ${who.keyPage}.")
            KeyField(key) { key = it }
            HylePill("Add", onClick = { store.add(who, key.trim()); key = ""; kind = null }, enabled = key.isNotBlank())
        }
    }
}

/** Connect a Git host you own (watched): tree backup + the coding assistant. The
 *  token is encrypted on-device; the app talks only to your host. */
@Composable
private fun GitConnect() {
    val container = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container
    val store = container.gitHostStore
    val transport = container.gitTransport
    val hosts by store.hosts.collectAsState()
    val scope = rememberCoroutineScope()
    val gate = rememberChatSendGate()
    gate.Sheet()

    for (h in hosts) {
        var status by remember(h.id) { mutableStateOf<String?>(null) }
        var browsing by remember(h.id) { mutableStateOf(false) }
        var ciOpen by remember(h.id) { mutableStateOf(false) }
        if (browsing) {
            // The lens reads as it is moved, with no tap in between, so only a model on this phone is ever behind it.
            val generator: Generator? = remember {
                container.modelRegistry.allSpecs().firstOrNull { reads(it) && container.engineProvider.isRunnable(it) }
                    ?.let { s -> container.engineProvider.engineFor(s)?.let { engine -> EngineGenerator(engine, s.modelPath, markCut = true) } }
            }
            GitBrowser(h, store.token(h.id).orEmpty(), container.gitBrowse, generator, container.gitFileCommit) { browsing = false }
        }
        if (ciOpen) {
            CiPanel(h, store.token(h.id).orEmpty(), transport) { ciOpen = false }
        }
        var showActions by remember(h.id) { mutableStateOf(false) }
        SettingsLink(h.displayName, { showActions = true }, h.kind.label + ", " + (if (h.kind == GitHostKind.PLAIN) h.branch else "${h.owner}/${h.repo}") + if (store.canSignIn(h)) "" else ", needs a token")
        status?.let { SettingsNote(it) }
        val byItself by container.gitCopiesByItself.kept.collectAsState()
        if (byItself.folder == h.id) dev.fonebrew.domain.backup.CopySchedule.line(byItself, java.time.ZoneId.systemDefault())?.let { SettingsNote("Saves there by itself. $it") }
        if (showActions) {
            GitHostActionsSheet(
                title = h.displayName, hasBuilds = h.kind.hasBuilds,
                byItself = byItself.every.takeIf { byItself.folder == h.id },
                onByItself = { every ->
                    showActions = false
                    when {
                        every == null -> container.gitCopiesByItself.set(h.id, h.displayName, null)
                        !store.canSignIn(h) -> status = "Add a token first."
                        else -> gate.before(h, { status = it }) { container.gitCopiesByItself.set(h.id, h.displayName, every) }
                    }
                },
                onTest = {
                    showActions = false
                    val token = store.token(h.id).orEmpty()
                    if (!store.canSignIn(h)) {
                        status = "Add a token first."
                    } else {
                        status = "Checking"
                        scope.launch {
                            val r = if (h.kind.usesGitForFiles) dev.fonebrew.data.kept { container.gitMirrors.look(h, token) } else transport.testConnection(h, token)
                            status = r.fold({ "Connected." }, { "Couldn't connect: ${it.message}" })
                        }
                    }
                },
                onBackUp = {
                    showActions = false
                    val token = store.token(h.id).orEmpty()
                    if (!store.canSignIn(h)) {
                        status = "Add a token first."
                    } else gate.before(h, { status = it }) {
                        status = "Saving your chats and loops there"
                        // Goes on when this screen closes. If the app does, the next time carries on from there.
                        container.syncScope.launch {
                            status = container.gitBackup.backUp(h, token) { done -> status = "Saving, $done messages so far" }.fold(
                                { sent ->
                                    container.loopSyncRepo.push(h to token).fold(
                                        { loops -> dev.fonebrew.domain.sync.GitSyncWords.sent(sent, loops) },
                                        { "Your chats are saved. The loops didn't go: ${it.message}" },
                                    )
                                },
                                { dev.fonebrew.domain.sync.GitSyncWords.stopped(it) },
                            )
                        }
                    }
                },
                onPull = {
                    showActions = false
                    val token = store.token(h.id).orEmpty()
                    if (!store.canSignIn(h)) {
                        status = "Add a token first."
                    } else {
                        status = "Looking at what is there"
                        container.syncScope.launch {
                            status = container.gitBackup.pull(h, token) { done, of -> status = "Bringing them here, $done of $of" }.fold(
                                { got ->
                                    container.loopSyncRepo.pull(h to token).fold(
                                        { loops -> dev.fonebrew.domain.sync.GitSyncWords.received(got, loops) },
                                        { dev.fonebrew.domain.sync.GitSyncWords.received(got, 0) + " The loops didn't come: ${it.message}" },
                                    )
                                },
                                { dev.fonebrew.domain.sync.GitSyncWords.stopped(it) },
                            )
                        }
                    }
                },
                onBrowse = {
                    showActions = false
                    if (!store.canSignIn(h)) status = "Add a token first." else browsing = true
                },
                onCi = {
                    showActions = false
                    if (!store.canSignIn(h)) status = "Add a token first." else ciOpen = true
                },
                onRemove = {
                    showActions = false
                    store.remove(h.id)
                    container.gitCopiesByItself.hostGone(h.id)
                    container.syncScope.launch { container.gitMirrors.remove(h.id) }
                },
                onDismiss = { showActions = false },
            )
        }
    }
    Text(if (hosts.isEmpty()) "Add a host" else "Add another", style = MaterialTheme.typography.titleSmall)
    GitConnectForm(newId = store.newId(), transport = transport, look = container.gitMirrors::look) { host, token -> store.upsert(host, token) }
}

private val GIT_TIMES = listOf(null to "Never", dev.fonebrew.domain.backup.CopyEvery.DAY to "Every day", dev.fonebrew.domain.backup.CopyEvery.WEEK to "Every week")

/** What can be done with a connected Git host. Taking it out asks first, since its token goes too. */
@Composable
private fun GitHostActionsSheet(
    title: String,
    hasBuilds: Boolean,
    byItself: dev.fonebrew.domain.backup.CopyEvery?,
    onByItself: (dev.fonebrew.domain.backup.CopyEvery?) -> Unit,
    onTest: () -> Unit,
    onBackUp: () -> Unit,
    onPull: () -> Unit,
    onBrowse: () -> Unit,
    onCi: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var removing by remember { mutableStateOf(false) }
    var timing by remember { mutableStateOf(false) }
    dev.fonebrew.ui.chat.ChatSheet(onDismiss) {
        if (timing) {
            dev.fonebrew.ui.chat.SheetHeading("Save my chats and loops there")
            GIT_TIMES.forEach { (every, label) ->
                dev.fonebrew.ui.chat.SheetRow(
                    label, trailing = if (every == byItself) { { com.asystemofcells.hyle.cells.HyleGlyphIcon(HyleGlyph.CHECK, LocalHyleColors.current.textHigh) } } else null,
                    onClick = { onByItself(every) },
                )
            }
        } else if (removing) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    "Remove $title and its token?", style = MaterialTheme.typography.headlineSmall, color = LocalHyleColors.current.textHigh,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                HylePill("Remove", onRemove, tone = HylePillTone.DANGER, height = 56.dp)
                HylePill("Take me back", onDismiss, tone = HylePillTone.TEXT)
            }
        } else {
            dev.fonebrew.ui.chat.SheetRow("Save my chats and loops there", HyleGlyph.UP, "Only what isn't there yet. Names, tags, ratings, photos, pictures and documents stay here", onClick = onBackUp)
            dev.fonebrew.ui.chat.SheetRow("Save there by itself", HyleGlyph.LOOP, GIT_TIMES.first { it.first == byItself }.second, onClick = { timing = true })
            dev.fonebrew.ui.chat.SheetRow("Bring chats and loops from there", HyleGlyph.DOWN, "Your chats stay as they are. A loop that changed only there takes the place of yours", onClick = onPull)
            dev.fonebrew.ui.chat.SheetRow("Look through its files", HyleGlyph.SEARCH, onClick = onBrowse)
            if (hasBuilds) dev.fonebrew.ui.chat.SheetRow("Its builds and checks", HyleGlyph.LOOP, onClick = onCi)
            dev.fonebrew.ui.chat.SheetRow("Check the connection", HyleGlyph.INFO, onClick = onTest)
            dev.fonebrew.ui.chat.SheetRow("Remove", HyleGlyph.DELETE, onClick = { removing = true })
        }
    }
}

/**
 * Shows APK builds from every connected Git host: name, version, a one-line
 * summary, and an Install button that downloads and sideloads. In the play build
 * the install returns an error (Play forbids REQUEST_INSTALL_PACKAGES) — the
 * error is shown inline so the flow is honest rather than silent.
 *
 * Network and install calls are owner-verified on device.
 */
@Composable
private fun BuildsSection() {
    val container = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container
    val store = container.gitHostStore
    val hosts by store.hosts.collectAsState()
    val scope = rememberCoroutineScope()

    if (hosts.isEmpty()) {
        Text(
            "No Git host connected. Add one above to see its builds here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    for (host in hosts.filter { it.kind.hasBuilds }) {
        var builds by remember(host.id) { mutableStateOf<List<Build>?>(null) }
        var loadError by remember(host.id) { mutableStateOf<String?>(null) }
        LaunchedEffect(host.id) {
            if (!store.hasToken(host.id)) { loadError = "${host.displayName} needs a token. Add one in Settings, Dev."; return@LaunchedEffect }
            container.buildsRepo.look(host).let { (found, why) -> builds = found; if (found.isEmpty()) loadError = why }
        }

        Text(
            "${host.owner}/${host.repo}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 8.dp),
        )

        val err = loadError
        val list = builds
        when {
            err != null -> Text("✗ $err", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            list == null -> Text("Loading…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.isEmpty() -> Text("No builds yet. Push a release, or set up apk-dist in your repository.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (build in list.take(5)) {
                    var installProgress by remember(build.id) { mutableStateOf<Float?>(null) }
                    var installError by remember(build.id) { mutableStateOf<String?>(null) }
                    HylePanel {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(build.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${build.version}  ·  ${build.source.name.lowercase().replace('_', ' ')}" +
                                        (if (build.sizeBytes > 0) "  ·  ${build.sizeBytes / (1024 * 1024)} MB" else ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val url = container.buildsRepo.findApkUrl(build)
                            if (url != null) {
                                val prog = installProgress
                                if (prog != null) {
                                    Text(
                                        if (prog < 0f) "✗" else "${(prog * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (prog < 0f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                } else {
                                    HylePill(text = "Install", onClick = {
                                        installProgress = 0f
                                        installError = null
                                        scope.launch {
                                            container.apkInstaller.downloadAndInstall(url, build.name, container.buildsRepo.headersFor(host, url), build.id) { p ->
                                                installProgress = if (p.error != null) { installError = p.error; -1f } else if (p.done) null else p.fraction
                                            }
                                        }
                                    }, tone = HylePillTone.TEXT)
                                }
                            }
                        }
                        val p = installProgress
                        if (p != null && p >= 0f) {
                            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                        installError?.let {
                            Text("✗ $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

/** A model that may read a file nobody asked it about: one on this phone, and one that reads at all. */
private fun reads(spec: ModelSpec): Boolean = !codeLensWatched(spec) && spec.runtime != dev.fonebrew.domain.model.Runtime.ECHO_DEV

/** Full-screen repo browser: the desktop-class kit's `HyleTree` (docs/design/desktop-class-kit.md
 *  §3) — the whole fetched-so-far tree stays visible (not a single-level drill-down); a
 *  directory's chevron fetches + expands it lazily via the same [GitBrowse.list] call the old
 *  drill-down used, a file's row tap opens it via the same [GitBrowse.read] call as before.
 *  Long-press opens a per-row [HyleContextMenu] — see [gitBrowseMenuItems] — reachable from
 *  TalkBack via the standard long-click semantics action Compose's `combinedClickable` registers
 *  on each row (HyleTree owns row layout internally and exposes no per-row slot for this file to
 *  attach a named custom action to; see the inline note at the `HyleTree` call). [generator] is
 *  optional — if null the Lens shows the code without explanations. */
@Composable
private fun GitBrowser(host: GitHost, token: String, browse: GitBrowse, generator: Generator?, commit: dev.fonebrew.data.GitFileCommit, onClose: () -> Unit) {
    // path ("" = root) -> that directory's listing, populated lazily as chevrons open it.
    val childrenByPath = remember { mutableStateMapOf<String, List<GitBrowse.Entry>>() }
    var expandedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var file by remember { mutableStateOf<Pair<String, String>?>(null) }
    var status by remember { mutableStateOf("") }
    var menuPath by remember { mutableStateOf<String?>(null) }
    var unsaved by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun leave(how: () -> Unit) { if (unsaved) leaving = how else how() }
    // The header breadcrumb: the last path the user actually interacted with — a directory
    // they toggled (open OR closed; see [toggle]), or the parent directory of a file they
    // opened (see [openFile]). Unlike the old drill-down, "current location" is no longer a
    // single navigation cursor the whole pane is scoped to, so this is best-effort orientation,
    // not a scope — but it must still move live as the user works the tree, not sit fixed at "/".
    var currentPath by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    fun load(path: String) {
        if (path.isBlank()) status = "loading…"
        scope.launch {
            browse.list(host, token, path).fold(
                { childrenByPath[path] = it; if (path.isBlank()) status = if (it.isEmpty()) "empty" else "" },
                { status = "✗ ${it.message}" },
            )
        }
    }
    LaunchedEffect(host.id, host.repo) { childrenByPath.clear(); expandedIds = emptySet(); currentPath = ""; load("") }

    // Every entry seen so far, by path — lets a row's `id` (all HyleTree/HyleContextMenu
    // callbacks carry is the id) be resolved back to "is this a directory or a file".
    val entryByPath = remember(childrenByPath.toMap()) {
        buildMap { childrenByPath.values.forEach { list -> list.forEach { e -> put(e.path, e) } } }
    }
    val forest = remember(childrenByPath.toMap()) { buildGitBrowseForest(childrenByPath) }

    fun openFile(path: String) {
        currentPath = path.substringBeforeLast('/', "")
        status = "loading ${path.substringAfterLast('/')}…"
        scope.launch {
            browse.read(host, token, path).fold(
                { file = path to it; status = "" },
                { status = "✗ ${it.message}" },
            )
        }
    }
    fun toggle(path: String) {
        currentPath = path
        if (path in expandedIds) {
            expandedIds = expandedIds - path
        } else {
            expandedIds = expandedIds + path
            if (path !in childrenByPath) load(path)
        }
    }

    Dialog(onDismissRequest = { leave(if (file == null) onClose else { { file = null } }) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        leaving?.let { go ->
            dev.fonebrew.ui.develop.AskSheet(
                "Leave without committing?", "What you changed in this file is lost.",
                "Leave it", { leaving = null; unsaved = false; go() }, { leaving = null }, safeFirst = true,
            )
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${host.owner}/${host.repo} @ ${host.branch}", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        // Live breadcrumb: the last directory toggled or the parent of the last
                        // file opened (currentPath, kept by toggle()/openFile() above) — not a
                        // fixed "/". The old single-pane drill-down had one navigation cursor to
                        // show here; the tree has many open branches at once, so this names
                        // "where you last touched", not "where you are".
                        Text(
                            if (currentPath.isBlank()) "/" else "/$currentPath",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    HylePill("Close", { leave(onClose) }, tone = HylePillTone.TEXT)
                }
                HorizontalDivider()
                // Up removed: chevron collapse on each row is the visible replacement affordance
                // — the tree keeps every opened ancestor on screen, so collapsing a row's own
                // chevron does what "Up" used to (steps back out of that directory) without
                // discarding the rest of the tree the old single-pane drill-down had to.
                if (file != null) {
                    HylePill("Back", { leave { file = null } }, tone = HylePillTone.TEXT)
                }
                if (status.isNotBlank()) {
                    Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val f = file
                if (f != null) {
                    CodeLensScreen(
                        code = f.second,
                        fileName = f.first.substringAfterLast('/'),
                        filePath = f.first,
                        explain = generator?.let { g -> { lines, ext -> CodeLens.explain(lines, ext, g) } },
                        onUnsaved = { unsaved = it },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        onCommit = { newText, message ->
                            // On success the lens shows what is there now.
                            commit.commit(host, token, f.first, f.second, newText, message).onSuccess { file = f.first to newText }
                        },
                    )
                } else {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        HyleTree(
                            roots = forest,
                            expandedIds = expandedIds,
                            selectedId = null,
                            onToggleExpand = ::toggle,
                            // Row body tap: a directory "opens" by revealing its children (the
                            // tree's equivalent of the old descend-and-replace-the-pane
                            // navigation — the fetch is the same GitBrowse.list call, only the
                            // result now nests in place instead of swapping out the ancestors);
                            // a file opens exactly as it always did, via GitBrowse.read.
                            onSelect = { id ->
                                val e = entryByPath[id]
                                when {
                                    e == null -> {}
                                    e.isDir -> toggle(id)
                                    else -> openFile(id)
                                }
                            },
                            onLongPress = { id -> menuPath = id },
                            // NOTE: no per-row CustomAccessibilityAction here (unlike the
                            // combinedClickable sites this task added below in ChatsRoom/TreeRoom,
                            // where this file owns the row Modifier directly) — HyleTree lays out
                            // and long-press-wires every row internally (see HyleTree.kt's private
                            // HyleTreeRowView) and exposes no per-row modifier/semantics slot to
                            // attach a named action to. TalkBack still reaches the menu through the
                            // long-press Compose's `combinedClickable` already registers as a
                            // standard long-click semantics action on each row — just without a
                            // codebase-style custom label. Giving HyleTree that per-row hook is a
                            // Hyle-side change, out of scope here (the submodule stays untouched).
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val mp = menuPath
                        if (mp != null) {
                            val e = entryByPath[mp]
                            val isDir = e?.isDir == true
                            HyleContextMenu(
                                expanded = true,
                                onDismissRequest = { menuPath = null },
                                items = gitBrowseMenuItems(isDir = isDir, expanded = mp in expandedIds),
                                onItemClick = { id ->
                                    when (id) {
                                        "toggle" -> toggle(mp)
                                        "open" -> openFile(mp)
                                        "copy_path" -> clipboard.setText(AnnotatedString("/$mp"))
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Full-screen CI panel: lists recent workflow runs and lets the user trigger a run on
 *  the host's branch. All traffic goes only to the user's own host (watched). */
@Composable
private fun CiPanel(host: GitHost, token: String, transport: GitTransport, onClose: () -> Unit) {
    var workflows by remember { mutableStateOf<List<Workflow>>(emptyList()) }
    var runs by remember { mutableStateOf<List<WorkflowRun>>(emptyList()) }
    var selectedWorkflow by remember { mutableStateOf<Workflow?>(null) }
    var status by remember { mutableStateOf("loading…") }
    var triggering by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        try {
            val fixed = CiTrigger.fixedWorkflows(host.kind)
            val wResp = if (fixed == null) transport.execute(CiTrigger.listWorkflows(host, token)) else null
            if (fixed != null) workflows = fixed
            else if (wResp != null && wResp.code in 200..299) workflows = CiTrigger.parseWorkflows(wResp.body)
            selectedWorkflow = workflows.firstOrNull { it.state == "active" } ?: workflows.firstOrNull()
            val rResp = transport.execute(CiTrigger.listRuns(host, token))
            if (rResp.code in 200..299) runs = CiTrigger.parseRuns(rResp.body, host.kind)
            status = when {
                workflows.isNotEmpty() || runs.isNotEmpty() -> ""
                rResp.code in 200..299 || rResp.code == 404 -> "There are no builds here yet."
                else -> "✗ " + Trouble.answered(host.displayName, rResp.code, Trouble.reasonIn(rResp.body))
            }
        } catch (e: java.io.IOException) { status = "✗ " + Trouble.of(e, "${host.displayName} couldn't be reached. Try again.") }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Builds of ${host.owner}/${host.repo}", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text("Asks your host and nobody else", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HylePill("Close", onClose, tone = HylePillTone.TEXT)
                }
                HorizontalDivider()
                if (status.isNotBlank()) {
                    Text(
                        status,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (status.startsWith("✗")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
                if (workflows.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HyleDropdownField(
                            value = selectedWorkflow?.name ?: "None",
                            options = workflows.map { it.name },
                            onSelect = { selectedWorkflow = workflows[it] },
                            label = "Workflow",
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        HylePill(
                            "Trigger",
                            onClick = {
                                val wf = selectedWorkflow ?: return@HylePill
                                triggering = true
                                status = "triggering…"
                                scope.launch {
                                    try {
                                        val resp = transport.execute(CiTrigger.dispatch(host, wf.id, host.branch, token))
                                        if (resp.code in 200..299) {
                                            status = "✓ triggered on ${host.branch}"
                                            val r2 = transport.execute(CiTrigger.listRuns(host, token))
                                            if (r2.code in 200..299) runs = CiTrigger.parseRuns(r2.body, host.kind)
                                        } else {
                                            status = if (host.kind == GitHostKind.GITHUB || host.kind == GitHostKind.GITEA) "✗ ${host.kind.label} didn't start it (${resp.code}). The file that describes this build has to allow starting it by hand: it needs the line workflow_dispatch under on."
                                            else "✗ ${host.kind.label} didn't start it (${resp.code}). Check that the repository has a pipeline and that your token may run it."
                                        }
                                    } catch (e: java.io.IOException) { status = "✗ " + Trouble.of(e, "${host.displayName} couldn't be reached. Try again.") }
                                    triggering = false
                                }
                            },
                            enabled = selectedWorkflow != null && !triggering,
                        )
                    }
                }
                HorizontalDivider()
                Text(
                    "Recent runs",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                    if (runs.isEmpty() && status.isBlank()) {
                        Text(
                            "No runs yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    for (run in runs.take(20)) {
                        val isSuccess = run.conclusion == "success"
                        val isFailure = run.conclusion != null && !isSuccess
                        val isRunning = run.status == "in_progress"
                        val badge = when {
                            isSuccess -> "✓"
                            isFailure -> "✗"
                            isRunning -> "⟳"
                            else -> "·"
                        }
                        val badgeColor = when {
                            isSuccess -> MaterialTheme.colorScheme.tertiary
                            isFailure -> MaterialTheme.colorScheme.error
                            isRunning -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                badge,
                                color = badgeColor,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(run.workflowName.ifEmpty { run.name }, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "${run.headBranch} · ${run.event} · ${run.createdAt.take(10)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                run.conclusion ?: run.status,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Token-first connect wizard. Step 1: paste PAT (+ instance URL for Gitea) and
 * connect — the app resolves your identity and repo list from the host's API.
 * Step 2: pick the repo from a searchable list. No manual owner/branch/email
 * fields — those are inferred from the API response.
 */
private enum class ConnectStep { TOKEN, REPO_PICK }

@Composable
private fun GitConnectForm(
    newId: String,
    transport: GitTransport,
    look: suspend (GitHost, String) -> dev.fonebrew.domain.gitcore.client.RemoteListing,
    onSave: (GitHost, String) -> Unit,
) {
    var step        by remember { mutableStateOf(ConnectStep.TOKEN) }
    var kind        by remember { mutableStateOf(GitHostKind.GITHUB) }
    var baseUrl     by remember { mutableStateOf("") }
    var token       by remember { mutableStateOf("") }
    var resolvedUser by remember { mutableStateOf<GitLookupApi.UserInfo?>(null) }
    var repoList    by remember { mutableStateOf<List<GitLookupApi.RepoInfo>>(emptyList()) }
    var selected    by remember { mutableStateOf<GitLookupApi.RepoInfo?>(null) }
    var authorEmail by remember { mutableStateOf("") }
    var connecting  by remember { mutableStateOf(false) }
    var connectErr  by remember { mutableStateOf<String?>(null) }
    var repoSearch  by remember { mutableStateOf("") }
    var address     by remember { mutableStateOf("") }
    var signInName  by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun reset() {
        step = ConnectStep.TOKEN; token = ""; baseUrl = ""; repoSearch = ""
        selected = null; resolvedUser = null; repoList = emptyList(); connectErr = null
        address = ""; signInName = ""; authorEmail = ""
    }

    /** Bitbucket and a plain address name one repository, so asking Git for its branches is the whole check. */
    fun connectByAddress() {
        val named = if (kind == GitHostKind.BITBUCKET) dev.fonebrew.domain.git.RepoAddress.bitbucket(address) else null
        val name = if (kind == GitHostKind.PLAIN) dev.fonebrew.domain.git.RepoAddress.plainName(address) else named?.let { "${it.owner}/${it.repo}" }
        if (name == null) {
            connectErr = if (kind == GitHostKind.BITBUCKET) "Use the repository's address, like bitbucket.org/you/notes." else "Git can't use that address. It should look like https://example.org/you/notes.git or git@example.org:you/notes.git."
            return
        }
        val who = signInName.trim()
        val host = GitHost(
            id = newId, displayName = name, kind = kind, baseUrl = if (kind == GitHostKind.PLAIN) address.trim() else "",
            owner = named?.owner ?: who, repo = named?.repo ?: name, branch = "main",
            authorName = who.ifBlank { authorEmail.trim().substringBefore('@') }, authorEmail = authorEmail.trim(),
        )
        connecting = true; connectErr = null
        scope.launch {
            dev.fonebrew.data.kept { look(host, token.trim()) }.fold(
                { found ->
                    val branch = found.head?.removePrefix("refs/heads/")
                        ?: found.refs.map { it.name.removePrefix("refs/heads/") }.let { all -> all.firstOrNull { it == "main" || it == "master" } ?: all.firstOrNull { "/" !in it && it != "HEAD" } }
                    onSave(host.copy(branch = branch ?: "main"), token.trim())
                    reset()
                },
                { connectErr = it.message },
            )
            connecting = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (step) {

            ConnectStep.TOKEN -> {
                SettingsChoice(null, GitHostKind.entries.map { it to it.label }, kind) { kind = it; connectErr = null }
                val byAddress = kind == GitHostKind.BITBUCKET || kind == GitHostKind.PLAIN
                if (byAddress) {
                    DesktopHyleField(
                        address, { address = it },
                        label = "Repository address", mandatory = true,
                        placeholder = if (kind == GitHostKind.BITBUCKET) "bitbucket.org/you/notes" else "https://example.org/you/notes.git",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (kind == GitHostKind.PLAIN) {
                        DesktopHyleField(signInName, { signInName = it }, label = "Name you sign in with", modifier = Modifier.fillMaxWidth())
                    }
                    DesktopHyleField(authorEmail, { authorEmail = it }, label = "Git email", mandatory = true, modifier = Modifier.fillMaxWidth())
                } else if (kind.needsBaseUrl || kind == GitHostKind.GITLAB) {
                    DesktopHyleField(
                        baseUrl, { baseUrl = it },
                        label = if (kind == GitHostKind.GITLAB) "Your own server, if not gitlab.com" else "Address", mandatory = kind.needsBaseUrl,
                        placeholder = if (kind == GitHostKind.GITLAB) "https://gitlab.example.com" else "https://gitea.example.com",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                DesktopHyleField(
                    token, { token = it },
                    label = if (kind == GitHostKind.PLAIN) "Password or token" else "Access token", mandatory = kind != GitHostKind.PLAIN,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (connecting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                connectErr?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                if (kind == GitHostKind.PLAIN) SettingsNote("For an address that starts with git@ or ssh://, the key you saved under Develop, Projects is used.")
                HylePill(
                    "Connect",
                    onClick = {
                        if (byAddress) { connectByAddress(); return@HylePill }
                        connecting = true; connectErr = null
                        val url = baseUrl.trim()
                        scope.launch {
                            try {
                                val uResp = transport.execute(GitLookupApi.whoAmI(kind, url, token))
                                if (uResp.code !in 200..299) {
                                    connectErr = if (uResp.code == 401 || uResp.code == 403) "${kind.label} didn't accept that token." else "${kind.label} didn't answer as expected (${uResp.code})."
                                    return@launch
                                }
                                val user = runCatching { GitLookupApi.parseUser(uResp.body, kind) }.getOrElse {
                                    connectErr = Trouble.of(it, "${kind.label} gave an answer Fonebrew can't use."); return@launch
                                }
                                val rResp = transport.execute(GitLookupApi.listRepos(kind, url, token))
                                val repos = if (rResp.code in 200..299) {
                                    runCatching { GitLookupApi.parseRepos(rResp.body, kind) }.getOrDefault(emptyList())
                                } else emptyList()
                                resolvedUser = user; repoList = repos; authorEmail = user.email
                                step = ConnectStep.REPO_PICK
                            } catch (e: java.io.IOException) { connectErr = Trouble.of(e, "${kind.label} couldn't be reached. Check the address and the connection.")
                            } catch (e: IllegalArgumentException) { connectErr = "That address isn't written right. It starts with https:// and names your server."
                            } finally { connecting = false }
                        }
                    },
                    enabled = !connecting && if (byAddress) address.isNotBlank() && authorEmail.isNotBlank() && (token.isNotBlank() || kind == GitHostKind.PLAIN)
                    else token.isNotBlank() && (!kind.needsBaseUrl || baseUrl.isNotBlank()),
                )
            }

            ConnectStep.REPO_PICK -> {
                val user = resolvedUser!!
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HylePill("Back", { step = ConnectStep.TOKEN; connectErr = null }, tone = HylePillTone.TEXT)
                    Spacer(Modifier.weight(1f))
                    Text(
                        user.login + (if (user.name.isNotBlank()) " · ${user.name}" else ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DesktopHyleField(repoSearch, { repoSearch = it }, label = "Search repos", modifier = Modifier.fillMaxWidth())
                val filtered = repoList.filter {
                    repoSearch.isBlank() || it.fullName.contains(repoSearch, ignoreCase = true)
                }
                Column(
                    Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (filtered.isEmpty()) {
                        Text(
                            if (repoList.isEmpty()) "No repos found on this account."
                            else "No results for \"$repoSearch\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    for (r in filtered) {
                        val isSelected = selected?.fullName == r.fullName
                        HylePanel(selected = isSelected, onClick = { selected = r }) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(r.fullName, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(
                                    r.defaultBranch + if (r.isPrivate) " · private" else " · public",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (user.email.isBlank()) {
                    DesktopHyleField(
                        authorEmail, { authorEmail = it },
                        label = "Git email", mandatory = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                HylePill(
                    "Save",
                    onClick = {
                        val r = selected ?: return@HylePill
                        onSave(
                            GitHost(
                                id          = newId,
                                displayName = r.fullName,
                                kind        = kind,
                                baseUrl     = baseUrl.trim(),
                                owner       = r.owner,
                                repo        = r.name,
                                branch      = r.defaultBranch,
                                authorName  = user.name.ifBlank { user.login },
                                authorEmail = authorEmail.ifBlank { user.email },
                            ),
                            token,
                        )
                        reset()
                    },
                    enabled = selected != null && (user.email.isNotBlank() || authorEmail.isNotBlank()),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ImageProviderForm(onSave: (ImageProviderKind, String, String, String, String) -> Unit) {
    var kind by remember { mutableStateOf<ImageProviderKind?>(null) }
    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var details by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsChoice(null, ImageProviderKind.entries.map { it to it.label }, kind) { pick ->
            kind = pick
            if (pick != null) { baseUrl = pick.defaultBaseUrl; model = pick.defaultModel }
        }
        val who = kind ?: return@Column
        KeyField(apiKey) { apiKey = it }
        SettingsLink("Details", { details = !details }, if (details) "Hide" else "Name, model, address")
        if (details) {
            DesktopHyleField(name, { name = it }, label = "Name in the app", modifier = Modifier.fillMaxWidth())
            DesktopHyleField(model, { model = it }, label = "Model", modifier = Modifier.fillMaxWidth())
            DesktopHyleField(baseUrl, { baseUrl = it }, label = "Address", modifier = Modifier.fillMaxWidth())
        }
        HylePill(
            "Add",
            onClick = { onSave(who, name, baseUrl, model, apiKey.trim()); name = ""; apiKey = ""; kind = null; details = false },
            enabled = apiKey.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank(),
        )
    }
}

@Composable
private fun KeyField(value: String, onChange: (String) -> Unit) = DesktopHyleField(
    value, onChange, label = "Your key", mandatory = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
)

/** What each provider has used since the first of the month, and where to stop. */
@Composable
private fun MonthlyLimits(providers: List<CloudProvider>) {
    val store = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container.cloudUse
    val state by store.state.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }
    SettingsSection(
        "This month",
        info = "Tokens, as each provider reports them, counted on this phone for chats, councils, loops and the agent. At its limit a provider " +
            "is not asked again until the next month. The reply that reaches the limit still finishes. Pictures and 3D aren't counted.",
    ) {
        for (p in providers) {
            val used = state.of(p.id, java.time.YearMonth.now()).total
            val limit = state.limits[p.id]
            val words = dev.fonebrew.domain.cost.CloudUse.count(used) + if (limit == null) ", no limit" else " of ${dev.fonebrew.domain.cost.CloudUse.count(limit)}"
            SettingsLink(p.displayName, { editing = if (editing == p.id) null else p.id }, words)
            if (editing == p.id) {
                var draft by remember(p.id) { mutableStateOf(limit?.toString().orEmpty()) }
                DesktopHyleField(
                    draft, { draft = it.filter(Char::isDigit).take(12) }, label = "Stop at, in tokens (empty for no limit)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
                HylePill("Save", { store.setLimit(p.id, draft.toLongOrNull()); editing = null })
            }
        }
    }
}

/** One connected provider: its name, that it is a cloud one, and the way to take it out again. */
@Composable
private fun ProviderLine(name: String, detail: String, hasKey: Boolean, onEdit: (() -> Unit)?, onRemove: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().then(if (onEdit != null) Modifier.clickable(role = Role.Button, onClickLabel = "Change", onClick = onEdit) else Modifier).heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
            Text(
                "Cloud · $detail" + if (hasKey) "" else " · needs a key",
                style = MaterialTheme.typography.bodySmall, color = if (hasKey) c.textMid else c.textHigh,
            )
        }
        HyleGlyphButton(HyleGlyph.DELETE, "Remove $name", { asking = true }, tint = c.textMid, glyphSize = 20.dp)
    }
    if (asking) {
        dev.fonebrew.ui.chat.ChatSheet({ asking = false }) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    "Remove $name and its key?", style = MaterialTheme.typography.headlineSmall, color = c.textHigh,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                HylePill("Remove", { asking = false; onRemove() }, tone = HylePillTone.DANGER, height = 56.dp)
                HylePill("Take me back", { asking = false }, tone = HylePillTone.TEXT)
            }
        }
    }
}

/** What to know about an address before anything goes there. Says nothing while the address is still being typed. */
@Composable
private fun AddressNote(address: String) {
    if ("://" !in address || address.trim().substringAfter("://").isEmpty()) return
    (ServerAddress.refusal(address) ?: ServerAddress.caution(address))?.let { SettingsNote(it) }
}

@Composable
private fun ProviderForm(
    editing: CloudProvider?,
    onSave: (String?, String, ProviderKind, String, String, Int, Boolean, String) -> Unit,
    onCancelEdit: () -> Unit,
) {
    // Keyed on the provider being edited so tapping a card reloads the form.
    var known by remember(editing) { mutableStateOf(editing?.let(KnownProvider::of)) }
    var kind by remember(editing) { mutableStateOf(editing?.kind ?: ProviderKind.OPENAI_COMPATIBLE) }
    var name by remember(editing) { mutableStateOf(editing?.displayName ?: "") }
    var baseUrl by remember(editing) { mutableStateOf(editing?.baseUrl ?: "") }
    var model by remember(editing) { mutableStateOf(editing?.model ?: "") }
    var contextWindow by remember(editing) { mutableStateOf(editing?.contextWindow?.toString().orEmpty()) }
    var supportsVision by remember(editing) { mutableStateOf(editing?.supportsVision ?: true) }
    var apiKey by remember(editing) { mutableStateOf("") }
    var details by remember(editing) { mutableStateOf(false) }
    var offered by remember(editing) { mutableStateOf<List<OfferedModel>?>(null) }
    var choosing by remember(editing) { mutableStateOf(false) }
    var asking by remember(editing) { mutableStateOf(false) }
    var trouble by remember(editing) { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val lister = remember { dev.fonebrew.data.ProviderModels() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsChoice(null, KnownProvider.entries.map { it to it.label }, known) { pick ->
            if (pick != known && pick != null) {
                known = pick; kind = pick.kind; baseUrl = pick.baseUrl; offered = null; trouble = null; model = ""; contextWindow = ""
                if (name.isBlank() || KnownProvider.entries.any { it.label == name }) name = if (pick == KnownProvider.OTHER) "" else pick.label
            }
        }
        val who = known ?: return@Column
        // A stored key belongs to the address it was given for: a new address needs its own.
        val keepsKey = editing != null && editing.baseUrl.trimEnd('/') == baseUrl.trim().trimEnd('/') && editing.kind == kind
        if (who == KnownProvider.OTHER) {
            DesktopHyleField(baseUrl, { baseUrl = it }, label = "Address", placeholder = "http://192.168.1.4:11434/v1", mandatory = true, modifier = Modifier.fillMaxWidth())
        }
        AddressNote(baseUrl)
        val usable = baseUrl.isNotBlank() && ServerAddress.refusal(baseUrl) == null
        val keyOptional = keepsKey || ServerAddress.keyOptional(baseUrl)
        DesktopHyleField(
            apiKey, { apiKey = it; trouble = null },
            label = if (keepsKey) "Your key (empty keeps the one you have)" else if (keyOptional) "Your key, if it has one" else "Your key",
            mandatory = !keyOptional,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        DesktopHyleField(model, { model = it }, label = "Model", mandatory = true, modifier = Modifier.fillMaxWidth())
        HylePill(
            if (asking) "Asking" else "See its models",
            {
                asking = true; trouble = null
                scope.launch {
                    lister.list(kind, baseUrl, apiKey.trim()).fold({ offered = it; choosing = it.isNotEmpty(); if (it.isEmpty()) trouble = "It listed no models. You can type the name." }, { trouble = it.message })
                    asking = false
                }
            },
            enabled = !asking && usable && (apiKey.isNotBlank() || ServerAddress.keyOptional(baseUrl)), secondary = true,
        )
        trouble?.let { SettingsNote(it) }
        SettingsLink("Details", { details = !details }, if (details) "Hide" else "Name, memory, pictures")
        if (details) {
            DesktopHyleField(name, { name = it }, label = "Name in the app", modifier = Modifier.fillMaxWidth())
            if (who == KnownProvider.OTHER) {
                SettingsChoice("It speaks like", ProviderKind.entries.map { it to it.label }, kind) { kind = it }
            } else {
                DesktopHyleField(baseUrl, { baseUrl = it }, label = "Address", modifier = Modifier.fillMaxWidth())
            }
            DesktopHyleField(
                contextWindow, { contextWindow = it.filter(Char::isDigit) },
                label = "How much it can hold at once, in tokens", placeholder = who.contextWindow.toString(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            SettingsSwitch("It can see pictures", supportsVision, { supportsVision = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            HylePill(
                if (editing == null) "Add" else "Save",
                onClick = {
                    onSave(
                        editing?.id, name.ifBlank { model }, kind, baseUrl, model,
                        contextWindow.toIntOrNull()?.takeIf { it > 0 } ?: who.contextWindow, supportsVision, apiKey.trim(),
                    )
                    known = null; name = ""; model = ""; apiKey = ""; contextWindow = ""; supportsVision = true; offered = null
                },
                enabled = model.isNotBlank() && usable && (apiKey.isNotBlank() || keyOptional),
            )
            if (editing != null) HylePill("Leave it", onCancelEdit, tone = HylePillTone.TEXT)
        }
    }
    val list = offered
    if (choosing && list != null) {
        dev.fonebrew.ui.chat.ChatSheet({ choosing = false }) {
            var find by remember { mutableStateOf("") }
            if (list.size > 12) DesktopHyleField(find, { find = it }, label = "", placeholder = "Find a model", modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp))
            val shown = list.filter { find.isBlank() || it.name.contains(find.trim(), true) || it.id.contains(find.trim(), true) }
            // A few hundred names is normal for some providers; the rest are one more letter away.
            shown.take(40).forEach { m ->
                dev.fonebrew.ui.chat.SheetRow(m.name, null, m.id.takeIf { it != m.name }, onClick = {
                    model = m.id; contextWindow = m.contextWindow?.toString().orEmpty(); choosing = false
                })
            }
            if (shown.size > 40) SettingsNote("${shown.size - 40} more. Type to narrow it down.", Modifier.padding(horizontal = 24.dp))
        }
    }
}
