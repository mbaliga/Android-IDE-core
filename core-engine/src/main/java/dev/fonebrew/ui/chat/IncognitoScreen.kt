package dev.fonebrew.ui.chat

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleComposer
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.mikepenz.markdown.m3.Markdown
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.incognito.IncognitoChat
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.text.Thinking
import dev.fonebrew.domain.report.AnswerReport
import dev.fonebrew.ui.ReportAnswer
import dev.fonebrew.ui.theme.ModelMark

/** The chat that is never kept, over everything else while it is open. Shows nothing when none is. */
@Composable
fun IncognitoHost(modifier: Modifier = Modifier) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val state by container.incognito.state.collectAsState()
    state?.let { IncognitoScreen(container.incognito, it, container.modelRegistry.allSpecs().filter { s -> container.engineProvider.isRunnable(s) }, modifier) }
}

@Composable
private fun IncognitoScreen(chat: IncognitoChat, state: IncognitoChat.State, models: List<ModelSpec>, modifier: Modifier) {
    val c = LocalHyleColors.current
    val spec = models.firstOrNull { it.id == state.modelId }
    var leaving by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    fun leave() { if (state.turns.isEmpty() && state.draft.isBlank()) chat.close() else leaving = true }
    BackHandler { leave() }
    KeepOffScreenshots()

    PrivateClipboard { Column(modifier.fillMaxSize().background(c.ink).systemBarsPadding().imePadding().padding(6.dp).border(2.dp, c.textMid, RoundedCornerShape(28.dp))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 20.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Incognito", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium, color = c.textHigh, modifier = Modifier.semantics { heading() })
                Text("Nothing here is kept", style = MaterialTheme.typography.bodySmall, color = c.textMid)
            }
            HyleGlyphButton(HyleGlyph.CLOSE, "Close this incognito chat", { leave() })
        }
        val list = rememberLazyListState()
        // It follows what is written for as long as nobody scrolls away from the end.
        var following by remember { mutableStateOf(true) }
        LaunchedEffect(list) { androidx.compose.runtime.snapshotFlow { list.isScrollInProgress }.collect { if (!it) following = !list.canScrollForward } }
        LaunchedEffect(state.turns.size) { following = true }
        LaunchedEffect(state.turns.size, state.writing?.length) {
            val last = state.turns.size + (if (state.writing != null) 1 else 0) - 1
            if (last >= 0 && following && !list.isScrollInProgress) list.requestScrollToItem(last, Int.MAX_VALUE / 2)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (state.turns.isEmpty()) item("about") {
                Text(
                    "It stays out of your chats, search, records and copies, and out of the watch and the home screen. The keyboard is asked not to learn from it, and the screen can't be captured. It goes when you close it, or when the app does.",
                    style = MaterialTheme.typography.bodyLarge, color = c.textMid,
                )
            }
            itemsIndexed(state.turns) { _, t -> if (t.mine) Mine(t.text) else Answer(t.text, t.stopped, by = t.model) }
            state.writing?.let { w -> item("writing") { if (w.isBlank()) Text("Thinking", style = MaterialTheme.typography.bodyLarge, color = c.textMid) else Answer(w, stopped = false, done = false) } }
        }
        state.problem?.let { p ->
            ComposerNotice(p, if (state.turns.lastOrNull()?.mine == true) "Try again" else null) { chat.again() }
        }
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (spec != null) ModelMark(cloud = spec.watched)
            Text(
                when {
                    spec == null -> "No model yet"
                    spec.watched -> "${modelName(spec.displayName)}, in the cloud. It gets everything said here, and may keep it"
                    else -> "${modelName(spec.displayName)}, on this phone"
                },
                style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.weight(1f),
            )
            HylePill("Change", { choosing = true }, enabled = state.writing == null, tone = HylePillTone.TEXT)
        }
        NoLearning {
            HyleComposer(
                state.draft, chat::draft, "Message", Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                trailing = {
                    if (state.writing != null) HyleGlyphButton(HyleGlyph.STOP, "Stop", chat::stop, fill = c.textHigh, tint = c.ink)
                    else {
                        val ready = state.draft.isNotBlank() && spec != null
                        HyleGlyphButton(HyleGlyph.SEND, "Send", chat::send, enabled = ready, fill = if (ready) c.violet else c.inset, tint = if (ready) c.onViolet else c.textMid)
                    }
                },
            )
        }
    }

    }

    if (choosing) ChatSheet({ choosing = false }) {
        val (cloud, here) = models.partition { it.watched }
        @Composable
        fun rows(of: List<ModelSpec>) = of.forEach { m ->
            SheetRow(modelName(m.displayName), lead = { ModelMark(cloud = m.watched, size = 11.dp) }, onClick = { chat.use(m.id); choosing = false })
        }
        if (here.isNotEmpty()) { SheetHeading("On this phone"); rows(here) }
        if (cloud.isNotEmpty()) { SheetHeading("In the cloud. What you send leaves this phone, and is not incognito there"); rows(cloud) }
    }
    if (leaving) ChatSheet({ leaving = false }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Close this chat? It can't be brought back.", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center)
            HylePill("Close it", { leaving = false; chat.close() })
            HylePill("Take me back", { leaving = false }, tone = HylePillTone.TEXT)
        }
    }
}

@Composable
private fun Mine(text: String) {
    val c = LocalHyleColors.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        SelectionContainer(Modifier.padding(start = 40.dp).background(c.inset, RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
        }
    }
}

@Composable
private fun Answer(text: String, stopped: Boolean, done: Boolean = true, by: String? = null) {
    val c = LocalHyleColors.current
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val answer = Thinking.answer(text)
        if (done) Markdown(content = answer) else Text(answer, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
        if (stopped) Text("Stopped here", style = MaterialTheme.typography.bodySmall, color = c.textMid)
        if (done) Row(Modifier.offset(x = (-15).dp), verticalAlignment = Alignment.CenterVertically) {
            HyleGlyphButton(HyleGlyph.COPY, "Copy", {
                // Marked as private, so the clipboard shows no preview of it.
                val clip = ClipData.newPlainText("", answer).hushed()
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
            }, tint = c.textMid, glyphSize = 18.dp)
            ReportAnswer({ AnswerReport.Made(answer, by) })
        }
    }
}

/** Asks the phone to show no preview of it, and keyboards not to keep it. */
private fun ClipData.hushed(): ClipData = apply { description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) } }

/** Whatever is selected and copied in here goes to the clipboard marked as private, like the Copy button's. */
@Suppress("DEPRECATION")
@Composable
private fun PrivateClipboard(content: @Composable () -> Unit) {
    val board = LocalClipboard.current
    val old = LocalClipboardManager.current
    val marked = remember(board) {
        object : Clipboard by board {
            override suspend fun setClipEntry(clipEntry: ClipEntry?) = board.setClipEntry(clipEntry?.also { it.clipData.hushed() })
        }
    }
    val oldMarked = remember(old) {
        object : androidx.compose.ui.platform.ClipboardManager by old {
            override fun setText(annotatedString: AnnotatedString) = old.setClip(ClipEntry(ClipData.newPlainText("", annotatedString.text).hushed()))
        }
    }
    CompositionLocalProvider(LocalClipboard provides marked, LocalClipboardManager provides oldMarked, content = content)
}

/** Screenshots, screen recordings and the picture in Recents come out blank for as long as this is showing. */
@Composable
private fun KeepOffScreenshots() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** Asks the keyboard not to learn from what is typed here. A keyboard can ignore this; Android offers nothing stronger. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NoLearning(content: @Composable () -> Unit) = InterceptPlatformTextInput(
    { request, next ->
        next.startInputMethod(PlatformTextInputMethodRequest { info ->
            request.createInputConnection(info).also { info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING }
        })
    },
    content,
)
