package dev.fonebrew.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.asystemofcells.hyle.cells.HyleChoicePill
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.mikepenz.markdown.m3.Markdown
import dev.fonebrew.domain.ask.AskSource
import dev.fonebrew.domain.markdown.StreamingMarkdown
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.search.SnippetText
import dev.fonebrew.domain.search.ExplainField
import dev.fonebrew.domain.search.GraphAdjacentRecall
import dev.fonebrew.domain.search.MatchExplanation
import dev.fonebrew.domain.search.SearchKind
import dev.fonebrew.domain.search.query.Diagnostic
import dev.fonebrew.domain.search.query.unbackedReason
import dev.fonebrew.domain.thread.ThreadGraph
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetHeading
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.components.GraphRecallCitationRow
import dev.fonebrew.ui.components.SlashCommand
import dev.fonebrew.ui.components.SlashCommandPopup
import dev.fonebrew.ui.theme.ModelMark
import kotlinx.coroutines.launch

/**
 * One box for finding and asking. Words narrow the list as you type; a question can also be answered
 * from every chat and document here, with the places it was read from under it. The search operators
 * stay out of the way behind the info mark and in the suggestions (owner ask: concealed, not removed).
 */
@Composable
fun SearchOverlay(
    viewModel: SearchViewModel,
    /** The conversation to open, and the plain words for its find bar (S9 continuity), without any
     *  filter syntax. For the loop and task kinds see [onOpenLoop] and [onOpenTask]. */
    onOpenConversation: (convId: String, findText: String) -> Unit,
    /** Opens a conversation at one message, whichever branch it is on. */
    onOpenMessage: (convId: String, messageId: String) -> Unit = { id, _ -> onOpenConversation(id, "") },
    /** Shows places in a document, as [dev.fonebrew.ui.docs.PlacesSheet] does under a reply. */
    onOpenPlace: @Composable (source: AskSource, onDismiss: () -> Unit) -> Unit = { _, _ -> },
    onOpenLoop: (loopId: String) -> Unit = {},
    onOpenTask: (taskId: String) -> Unit = {},
    /** A fresh graph for "What it's connected to". Only called when that is opened. */
    onLoadThreadGraph: suspend () -> ThreadGraph,
    onDismiss: () -> Unit,
) {
    val c = LocalHyleColors.current
    val state by viewModel.uiState.collectAsState()
    val answer by viewModel.answer.collectAsState()
    val askable by viewModel.askable.collectAsState()
    val model by viewModel.answerModel.collectAsState()
    var saving by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf<SearchResultsPresenter.ResultRow?>(null) }
    var reading by remember { mutableStateOf<AskSource?>(null) }
    var related by remember { mutableStateOf<Related?>(null) }
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = { viewModel.onOverlayClosed(); onDismiss() }
    val open: (SearchResultsPresenter.ResultRow) -> Unit = { row ->
        viewModel.onResultOpened(row.convId)
        when (row.kind) {
            SearchKind.LOOP -> onOpenLoop(row.convId)
            SearchKind.TASK -> onOpenTask(row.convId)
            SearchKind.TEXT, SearchKind.IMAGE, SearchKind.MIXED -> onOpenConversation(row.convId, state.findText)
        }
    }
    fun relate(row: SearchResultsPresenter.ResultRow) {
        related = Related(row.title)
        scope.launch {
            related = runCatching {
                val graph = onLoadThreadGraph()
                val recall = GraphAdjacentRecall.expand(GraphAdjacentRecallPresenter.seedsFor(row), graph, cap = GraphAdjacentRecallPresenter.DEFAULT_CAP)
                Related(row.title, GraphAdjacentRecallPresenter.present(recall, graph))
            }.getOrElse { Related(row.title, problem = dev.fonebrew.domain.net.Trouble.of(it, "That couldn't be looked up.")) }
        }
    }
    // Esc closes, Ctrl+S saves, Ctrl+Enter opens the first result. Plain Enter and Tab stay the field's.
    val focus = remember { FocusRequester() }

    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler(enabled = answer != null) { viewModel.leaveAnswer() }
        // In here, not beside the dialog: its content is put together later than this function, and asking
        // for focus before the box exists closes the app.
        LaunchedEffect(Unit) { focus.requestFocus() }
        // The dialog is a window of its own, and only its own controller can put its keyboard away.
        val keyboard = LocalSoftwareKeyboardController.current
        Surface(
            modifier = Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    event.key == Key.Escape -> { if (answer != null) viewModel.leaveAnswer() else dismiss(); true }
                    event.isCtrlPressed && event.key == Key.S && !state.isZeroState -> { saving = true; true }
                    event.isCtrlPressed && event.key == Key.Enter -> { state.rows.firstOrNull()?.let(open); true }
                    else -> false
                }
            },
            color = c.ink,
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    HyleGlyphButton(HyleGlyph.BACK, "Back", { if (answer != null) viewModel.leaveAnswer() else dismiss() })
                    HyleField(state.queryText, viewModel::onQueryChange, placeholder = "Search, or ask a question", modifier = Modifier.weight(1f), fieldModifier = Modifier.focusRequester(focus),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }))
                    HyleGlyphButton(HyleGlyph.INFO, if (state.operatorsExpanded) "Hide ways to narrow it down" else "Ways to narrow it down", viewModel::toggleOperators, tint = c.textMid, glyphSize = 18.dp)
                }
                Column(Modifier.padding(horizontal = 24.dp)) {
                    if (state.operatorsExpanded) Operators()
                    if (state.suggestions.isNotEmpty()) {
                        SlashCommandPopup(
                            commands = state.suggestions.map { s -> SlashCommand(s.label, s.detail) { viewModel.applySuggestion(s) } },
                            onPick = { it.run() },
                        )
                    }
                    // Plain words are already in the box; only filters earn a pill to take them off with.
                    if (state.hasFacets) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.chips.forEachIndexed { i, chip -> HyleChoicePill(true, { viewModel.removeChip(i) }, chip.text + "  \u00d7") }
                        }
                    }
                    if (state.hasLossyDisjunction) Quiet("A filter joined to words with OR can miss some results. Two searches find them all.")
                    state.diagnostics.forEach { Quiet(diagnosticMessage(it), strong = true) }
                    state.facetCaveats.forEach { Quiet(it) }
                }
                val said = answer
                when {
                    said != null -> AnswerPane(said, onAgain = viewModel::ask, onOpen = { s ->
                        val chat = s.chatId
                        val message = s.messageId
                        if (chat != null && message != null) { viewModel.onResultOpened(chat); onOpenMessage(chat, message) } else reading = s
                    })
                    state.indexing -> Middle(if (state.indexedCount > 0) "Reading your chats, ${countPhrase(state.indexedCount)} so far" else "Reading your chats", busy = true)
                    state.isZeroState -> ZeroState(state, viewModel::applySavedSearch, viewModel::deleteSavedSearch, viewModel::clearRecentSearches)
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
                        if (askable) item("ask") { AskRow(model) { keyboard?.hide(); viewModel.ask() } }
                        if (state.isNoResults) item("none") { NoResults(state, viewModel::dropFacets) }
                        items(state.rows, key = { it.convId }) { row -> ResultRowView(row, onOpen = { open(row) }, onMore = { more = row }) }
                        if (state.rows.isNotEmpty()) item("save") {
                            HylePill("Save this search", { saving = true }, tone = HylePillTone.TEXT, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
        reading?.let { s -> onOpenPlace(s) { reading = null } }
        more?.let { row ->
            ChatSheet({ more = null }) {
                SheetHeading(row.title)
                SheetRow("Open it", HyleGlyph.FORWARD, onClick = { more = null; open(row) })
                // Only chats are in the graph; a loop or a task has nothing there to be connected to.
                if (kindWord(row.kind) == null) SheetRow("What it's connected to", HyleGlyph.TREE, onClick = { more = null; relate(row) })
                row.explanation?.let { why ->
                    val shown = state.expandedResultId == row.convId
                    SheetRow("Why it's here", HyleGlyph.INFO, onClick = { viewModel.toggleExplain(row.convId) })
                    if (shown) Explanation(why)
                }
            }
        }
        related?.let { r -> RelatedSheet(r, onJump = { id -> related = null; viewModel.onResultOpened(id); onOpenConversation(id, state.findText) }) { related = null } }
        if (saving) SaveSearch({ saving = false }) { viewModel.saveCurrentQuery(it); saving = false }
    }
}

/** The way from finding to asking. It names the model, because that decides who gets to read. */
@Composable
private fun AskRow(model: ModelSpec?, onAsk: () -> Unit) {
    val cloud = model?.isOnDevice == false
    SheetRow(
        "Answer it from my chats and documents",
        detail = when {
            model == null -> "Choose a model in Chat first"
            cloud -> "${model.displayName}, in the cloud. The parts it needs are sent there."
            else -> "${model.displayName}, on this phone"
        },
        enabled = model != null,
        lead = { if (model != null) ModelMark(cloud) else HyleGlyphIcon(HyleGlyph.CELL, LocalHyleColors.current.textMid) },
        trailing = { HyleGlyphIcon(HyleGlyph.FORWARD, LocalHyleColors.current.textMid, size = 18.dp) },
        onClick = onAsk,
    )
}

@Composable
private fun AnswerPane(state: AskState, onAgain: () -> Unit, onOpen: (AskSource) -> Unit) {
    val c = LocalHyleColors.current
    when (state) {
        AskState.Looking -> Middle("Looking through your chats and documents", busy = true)
        AskState.NothingFound -> Middle("Nothing in your chats or documents mentions this.")
        is AskState.Failed -> Middle(state.reason) { HylePill("Try again", onAgain, secondary = true) }
        is AskState.Answer -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp)) {
            item("answer") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).semantics { if (state.done) liveRegion = LiveRegionMode.Polite }) {
                    if (state.text.isBlank()) Text("Reading ${state.given.size} ${if (state.given.size == 1) "place" else "places"}", style = MaterialTheme.typography.bodyLarge, color = c.textMid)
                    else Markdown(content = StreamingMarkdown.reconcile(state.text).text)
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModelMark(cloud = !state.model.isOnDevice)
                        Text(state.model.displayName + if (state.model.isOnDevice) ", on this phone" else ", in the cloud", style = MaterialTheme.typography.bodySmall, color = c.textMid)
                    }
                    if (state.done && state.text.isNotBlank()) dev.fonebrew.ui.ReportAnswer({ dev.fonebrew.domain.report.AnswerReport.Made(state.text, state.model.displayName) })
                }
            }
            // While it is being written the places can still change under a finger, so they wait.
            if (state.done) {
                item("from") { SheetHeading(if (state.named) "From" else "It was given these to read") }
                items(state.sources, key = { it.number }) { SourceRow(it) { onOpen(it) } }
            }
        }
    }
}

@Composable
private fun SourceRow(source: AskSource, onOpen: () -> Unit) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open", onClick = onOpen).padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("${source.number}", style = MaterialTheme.typography.bodyLarge, color = c.textMid, modifier = Modifier.heightIn(min = 24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(source.passage.docTitle, style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text((if (source.chatId != null) "Chat  \u00b7  " else "Document  \u00b7  ") + source.passage.label, style = MaterialTheme.typography.bodySmall, color = c.textMid)
            Text(SnippetText.clean(source.passage.text), style = MaterialTheme.typography.bodyMedium, color = c.textMid, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class Related(val title: String, val found: GraphAdjacentRecallPresenter.SheetState? = null, val problem: String? = null)

/** Every place one step away in the thread graph, each with the recorded reason it is there. */
@Composable
private fun RelatedSheet(state: Related, onJump: (String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalHyleColors.current
    ChatSheet(onDismiss) {
        Text("Connected to ${state.title}", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() })
        val found = state.found
        when {
            state.problem != null -> Quiet(state.problem, Modifier.padding(horizontal = 24.dp), strong = true)
            found == null -> Row(Modifier.padding(24.dp)) { CircularProgressIndicator(Modifier.size(20.dp), color = c.violet, strokeWidth = 2.dp) }
            found.rows.isEmpty() -> Quiet("Nothing is recorded as connected to it.", Modifier.padding(horizontal = 24.dp))
            else -> {
                found.rows.forEach { row ->
                    val jump = row.jumpRootId
                    Column(
                        Modifier.fillMaxWidth().then(if (jump != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open") { onJump(jump) } else Modifier).padding(horizontal = 24.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(row.label?.takeIf { it.isNotBlank() } ?: "A message", style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        row.citations.forEach { GraphRecallCitationRow(it) }
                    }
                }
                if (found.truncated) Quiet("${found.cutCount} more not shown.", Modifier.padding(horizontal = 24.dp))
            }
        }
    }
}

@Composable
private fun Operators() {
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "\"exact words\"" to "just as written",
            "one OR other" to "either",
            "-word" to "without it",
            "is:starred  has:image  project:name" to "only these",
            "after:-7d  before:2026-01-01" to "by date",
            "/pattern/" to "a regular expression",
        ).forEach { (op, means) ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(op, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.weight(1f))
                Text(means, style = MaterialTheme.typography.bodyMedium, color = c.textMid)
            }
        }
    }
}

/** Before anything is typed: what you looked for last, and what you kept. Nothing else. */
@Composable
private fun ZeroState(state: SearchPresenter.UiState, onApply: (String) -> Unit, onDeleteSaved: (String) -> Unit, onClearRecent: () -> Unit) {
    val c = LocalHyleColors.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
        if (state.showIndexStatus) item { Quiet("Once you've chatted, you can find and ask about anything you said.", Modifier.padding(horizontal = 24.dp)) }
        if (state.recentSearches.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f)) { SheetHeading("Recent") }
                    HylePill("Clear", onClearRecent, tone = HylePillTone.TEXT, height = 40.dp)
                }
            }
            items(state.recentSearches) { q -> SheetRow(q, HyleGlyph.SEARCH, onClick = { onApply(q) }) }
        }
        if (state.savedSearches.isNotEmpty()) {
            item { SheetHeading("Saved") }
            items(state.savedSearches, key = { it.id }) { s ->
                SheetRow(
                    s.name, HyleGlyph.BOOKMARK, s.query.takeIf { it != s.name },
                    trailing = { HyleGlyphButton(HyleGlyph.CLOSE, "Remove ${s.name}", { onDeleteSaved(s.id) }, size = 40.dp, glyphSize = 16.dp, tint = c.textMid) },
                    onClick = { onApply(s.query) },
                )
            }
        }
    }
}

/**
 * TODO(owner decision): the next offer here could be searching the rest of the phone's files. That
 * needs a standing permission to a folder and a copy of what is in it, which is his call to make.
 */
@Composable
private fun NoResults(state: SearchPresenter.UiState, onDropFacets: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            if (state.hasFacets) "Nothing matches with these filters." else "No chat has these words. For a loop or a to-do, type loop: or task: before them.",
            style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textMid,
        )
        if (state.hasFacets) HylePill("Search without filters", onDropFacets, secondary = true)
    }
}

@Composable
private fun Middle(text: String, busy: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val c = LocalHyleColors.current
    Column(
        Modifier.fillMaxSize().padding(32.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = c.violet)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = c.textMid, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier, strong: Boolean = false) {
    val c = LocalHyleColors.current
    Text(text, style = MaterialTheme.typography.bodySmall, color = if (strong) c.textHigh else c.textMid, modifier = modifier.padding(vertical = 6.dp))
}

@Composable
private fun ResultRowView(row: SearchResultsPresenter.ResultRow, onOpen: () -> Unit, onMore: () -> Unit) {
    val c = LocalHyleColors.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(highlighted(row.title, row.titleHighlights, c.textHigh), style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(highlighted(row.snippet, row.snippetHighlights, c.textHigh), style = MaterialTheme.typography.bodyMedium, color = c.textMid, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(kindWord(row.kind), row.relativeTime, row.provenanceChip?.label).joinToString("  \u00b7  "),
                style = MaterialTheme.typography.bodySmall, color = c.textMid,
            )
        }
        HyleGlyphButton(HyleGlyph.MORE, "More for ${row.title}", onMore, tint = c.textMid)
    }
}

/** The ranking's own arithmetic, for anyone who wants to know why one result beat another. */
@Composable
private fun Explanation(why: MatchExplanation) {
    val c = LocalHyleColors.current
    @Composable
    fun line(name: String, figure: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(name, style = MaterialTheme.typography.bodyMedium, color = c.textMid, modifier = Modifier.weight(1f))
        Text(figure, style = MaterialTheme.typography.bodyMedium, color = c.textHigh)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        why.termContributions.forEach { t ->
            line("\u201c${t.term}\u201d, ${t.rawCount} ${if (t.rawCount == 1) "time" else "times"} in the ${if (t.field == ExplainField.TITLE) "title" else "text"}", "+%.2f".format(t.subtotal))
        }
        line("How recent it is", "+%.2f".format(why.recencyFactor))
        line("Altogether", "%.2f".format(why.lexicalScore))
    }
}

@Composable
private fun SaveSearch(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    ChatSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            HyleField(name, { name = it }, label = "A name for this search", modifier = Modifier.fillMaxWidth())
            HylePill("Save", { onSave(name.trim()) }, enabled = name.isNotBlank())
        }
    }
}

/** What a result is, when it isn't a chat. */
private fun kindWord(kind: SearchKind): String? = when (kind) {
    SearchKind.LOOP -> "Loop"
    SearchKind.TASK -> "Task"
    SearchKind.TEXT, SearchKind.IMAGE, SearchKind.MIXED -> null
}

private fun countPhrase(count: Long): String = "%,d ".format(count) + if (count == 1L) "chat" else "chats"

private fun highlighted(text: String, ranges: List<IntRange>, color: androidx.compose.ui.graphics.Color) =
    buildAnnotatedString {
        append(text)
        ranges.forEach { r ->
            val start = r.first.coerceIn(0, text.length)
            val end = (r.last + 1).coerceIn(start, text.length)
            if (start < end) addStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold), start, end)
        }
    }

private fun diagnosticMessage(d: Diagnostic): String = when (d) {
    is Diagnostic.UnknownField -> "There is no filter called ${d.typed}." + (d.suggestion?.let { " Did you mean $it:?" } ?: "")
    // Says which pair, and why.
    is Diagnostic.UnindexedFacet ->
        "${d.field.key}:${d.value} " + (unbackedReason(d.field, d.value) ?: "isn't indexed yet")
    is Diagnostic.UnterminatedQuote -> "The quote was never closed, so it runs to the end."
    is Diagnostic.UnterminatedRegex -> "The /pattern/ was never closed, so it is read as a word."
    is Diagnostic.InvalidDate -> "\"${d.raw}\" isn't a date"
    is Diagnostic.SemanticUnavailable -> "Searching by meaning isn't set up. It is in Settings, Models."
}
