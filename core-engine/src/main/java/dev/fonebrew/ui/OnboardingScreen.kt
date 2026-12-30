package dev.fonebrew.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleModePicker
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.asystemofcells.interactionmode.InteractionMode
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.DeviceInfo
import dev.fonebrew.domain.catalog.ModelCatalogMapper
import dev.fonebrew.domain.catalog.ModelSizing
import dev.fonebrew.flavor.GeminiNano
import dev.fonebrew.flavor.InvocationFeatures
import dev.fonebrew.ui.chat.ModelSizes
import dev.fonebrew.ui.mode.InteractionModeOptions
import dev.fonebrew.widget.WidgetDestination
import dev.fonebrew.widget.WidgetRoute
import kotlinx.coroutines.launch

/**
 * First run, in three pages: what Fonebrew is, a model to talk to, and how to move around. The model
 * page starts a real download that runs on while the rest is read, so the first chat has something
 * to answer with. Every page can be passed; nothing here is a trap.
 *
 * Passing the layout page records no choice, and rooms stay the default (see
 * [dev.fonebrew.di.AppContainer.interactionModeStore]).
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pager = rememberPagerState { ONBOARDING_PAGES }
    val scope = rememberCoroutineScope()
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val downloads by container.downloadCenter.active.collectAsState()
    val c = LocalHyleColors.current
    val last = pager.currentPage == ONBOARDING_PAGES - 1
    // Asked for a key or a model of their own: the first run ends where those are added, unless a download was started after all.
    var ownModel by rememberSaveable { mutableStateOf(false) }
    var ownKey by rememberSaveable { mutableStateOf(false) }
    val toModels = ownModel && downloads.isEmpty()
    BackHandler(enabled = pager.currentPage > 0) { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }

    Column(Modifier.fillMaxSize().background(c.ink).systemBarsPadding()) {
        HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 48.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                when (page) {
                    0 -> WelcomePage()
                    1 -> ModelPage(onOwn = { key -> ownModel = true; ownKey = key; scope.launch { pager.animateScrollToPage(2) } })
                    else -> LayoutPage()
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${pager.currentPage + 1} of $ONBOARDING_PAGES",
                style = MaterialTheme.typography.bodyMedium, color = c.textMid,
            )
            HylePill(
                when {
                    last && toModels -> "Add my model"
                    last -> "Start chatting"
                    pager.currentPage == 1 && downloads.isEmpty() -> "Not now"
                    else -> "Next"
                },
                { if (last) { if (toModels) container.ownKeyWanted.value = ownKey; if (toModels) container.widgetRoutes.offer(WidgetRoute(WidgetDestination.MODELS)); onDone() } else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                secondary = pager.currentPage == 1 && downloads.isEmpty(),
                height = 56.dp,
            )
        }
    }
}

private const val ONBOARDING_PAGES = 3

@Composable
private fun PageTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium,
        color = LocalHyleColors.current.textHigh, modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun Fact(title: String, detail: String) {
    val c = LocalHyleColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, color = c.textHigh)
        Text(detail, style = MaterialTheme.typography.bodyLarge, color = c.textMid)
    }
}

@Composable
private fun WelcomePage() {
    PageTitle("AI that runs on your phone")
    Fact("Your words stay here", "Models run on this phone. No account, no analytics.")
    Fact("The cloud is your choice", "Add your own key if you want a cloud model. It's always marked.")
    Fact("Nothing gets lost", "Every retry and every change of direction is kept, and you can go back to it.")
}

/** The same size picker a new chat shows, plus the phone's own model where it has one. */
@Composable
private fun ModelPage(onOwn: (key: Boolean) -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as FonebrewApp).container
    val c = LocalHyleColors.current
    val device = remember { DeviceInfo.read(context.applicationContext) }
    val sizes = remember(device) {
        ModelSizing.choices(
            ModelCatalogMapper.chatModels(container.modelCatalogStore.catalog(), InvocationFeatures.CATALOG_POLICY_SAFE_ONLY), device,
        )
    }
    val downloads by container.downloadCenter.active.collectAsState()
    val builtInOn by container.sessionStore.aiCoreEnabled.collectAsState()
    // Null until it's asked. Asking can make Android fetch Google's model, so it waits for a tap.
    var builtIn by remember { mutableStateOf<Boolean?>(null) }
    var looking by remember { mutableStateOf(false) }
    if (looking) LaunchedEffect(Unit) { builtIn = GeminiNano.worksHere(context.applicationContext); looking = false }

    if (builtIn == true) {
        PageTitle("Your phone has a model already")
        Text("Gemini Nano is built in, with nothing to download.", style = MaterialTheme.typography.bodyLarge, color = c.textMid)
        if (builtInOn) {
            Text("Ready to use", style = MaterialTheme.typography.titleMedium, color = c.textHigh)
        } else {
            HylePill("Use Gemini Nano", { container.sessionStore.setAiCoreEnabled(true) }, height = 52.dp)
        }
    }
    ModelSizes(
        choices = sizes,
        preselected = ModelSizing.preselect(sizes, device),
        device = device,
        downloads = downloads,
        onDownload = { m -> m.downloadUrl?.let { container.downloadCenter.enqueue(m.id, it, m.fileName, container.modelDownloader, m.sizeBytes) } },
        onPause = container.downloadCenter::pause,
        onResume = container.downloadCenter::retry,
        onCancel = container.downloadCenter::cancel,
        onUseKey = { onOwn(true) }, onAddFile = { onOwn(false) },
        title = if (builtIn == true) "Or download a stronger one" else "Pick a model to talk to",
    )
    if (GeminiNano.IN_THIS_BUILD && builtIn != true) {
        HylePill(
            when { looking -> "Looking for one"; builtIn == false -> "This phone has none built in"; else -> "Does this phone have one built in?" },
            { looking = true }, enabled = !looking && builtIn == null, tone = HylePillTone.TEXT,
        )
    }
}

@Composable
private fun LayoutPage() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val mode by container.interactionMode.mode.collectAsState()
    PageTitle("How do you want to move around?")
    HyleModePicker(
        selected = mode.name,
        options = InteractionModeOptions,
        onSelect = { id ->
            val picked = InteractionMode.valueOf(id)
            container.interactionMode.setMode(picked)
            // The map introduces the rooms the first time someone lands in them.
            if (picked == InteractionMode.ASOC) container.sessionStore.setSpatialMapSeen(false)
        },
    )
    Text("You can change this in Settings.", style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textMid)
}
