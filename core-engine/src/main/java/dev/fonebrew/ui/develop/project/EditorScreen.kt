package dev.fonebrew.ui.develop.project

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.editor.lex.Languages
import dev.fonebrew.domain.project.DocumentSession
import dev.fonebrew.domain.project.ExternalState
import dev.fonebrew.domain.project.SaveOutcome
import dev.fonebrew.ui.develop.AskSheet
import dev.fonebrew.ui.develop.Hint
import kotlinx.coroutines.delay

/** What the editor shows of a [DocumentSession]: the text field's own copy, and what there is to say about the file. */
private class EditorState(val file: OpenFile, val session: DocumentSession) {
    var field by mutableStateOf(session.text.let { TextFieldValue(it, TextRange(file.cursorStart.coerceAtMost(it.length), file.cursorEnd.coerceAtMost(it.length))) })
    var dirty by mutableStateOf(session.isDirty)
    var note by mutableStateOf(if (file.wordsPutBack) "What you hadn't saved is back. Undo takes it out." else null)
    var external by mutableStateOf<ExternalState>(ExternalState.Unchanged)
    var clash by mutableStateOf(false)

    /** Words from another time are still waiting for an answer: writing over them would lose them. */
    val fixed: Boolean get() = session.readOnly || file.recovered != null

    fun type(v: TextFieldValue) {
        if (fixed) return
        field = v
        if (v.text != session.text) {
            session.setText(v.text, System.currentTimeMillis()); note = null
            // In a file with Windows line ends, Enter becomes one of those.
            session.text.let { t -> if (t != v.text) field = TextFieldValue(t, TextRange((v.selection.end + t.length - v.text.length).coerceIn(0, t.length))) }
        }
        dirty = session.isDirty
    }

    fun fromSession() { session.text.let { t -> field = TextFieldValue(t, TextRange(field.selection.end.coerceAtMost(t.length))) }; dirty = session.isDirty }

    fun save() {
        when (val r = session.save()) {
            is SaveOutcome.Saved -> { note = "Saved."; clash = false; dirty = false; external = ExternalState.Unchanged }
            is SaveOutcome.Conflict -> { clash = true; note = null }
            SaveOutcome.ReadOnly -> note = "This file is too long to change safely here."
            is SaveOutcome.Unrepresentable -> note = "Not saved. The character at ${r.offset} can't be written in this file's encoding, ${session.encodingLabel}."
            is SaveOutcome.Failed -> note = "Not saved. ${r.message}"
        }
    }

    fun saveOver() {
        if (session.saveOverExternal() is SaveOutcome.Saved) { clash = false; dirty = false; external = ExternalState.Unchanged; note = "Saved. Yours is the one that stays." } else note = "That could not be saved."
    }

    fun reload() {
        if (session.reloadFromDisk()) { fromSession(); external = ExternalState.Unchanged; clash = false; note = null } else note = "The file could not be read again."
    }

    fun lookAgain() {
        external = session.checkExternal()
        val e = external
        if (file.recovered == null && e is ExternalState.Changed && !e.bufferIsDirty && session.reloadFromDisk()) {
            fromSession(); note = "This file changed elsewhere, so it was read again."; external = ExternalState.Unchanged
        }
    }
}

/**
 * The project editor: the editor engine (rope buffer, encoding and line-ending preserving, undo) behind a
 * plain text field. Typing, undo and redo all enter the same [DocumentSession]; Save is a compare-and-set
 * against the revision the buffer started from, so a change made by a terminal, a pull or the agent is
 * noticed instead of written over. Unsaved text is copied to a journal about a second after each edit.
 * Ctrl+S saves with a hardware keyboard. Feel, IME behaviour and long-file scrolling are owner-verified.
 */
@Composable
fun EditorScreen(file: OpenFile, onClose: () -> Unit, onAskAgent: () -> Unit) {
    when (val opened = file.opened) {
        is DocumentSession.Companion.Opened.Refused -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HyleGlyphButton(HyleGlyph.BACK, "Back to the files", onClose)
                Text(file.spot.path, style = MaterialTheme.typography.titleSmall)
            }
            Hint("This isn't a file the editor can show. ${opened.detail}")
        }
        is DocumentSession.Companion.Opened.Ok -> EditorBody(remember(file) { EditorState(file, opened.session) }, onClose, onAskAgent)
    }
}

@Composable
private fun EditorBody(e: EditorState, onClose: () -> Unit, onAskAgent: () -> Unit) {
    KeepWords(e)
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun leave(go: () -> Unit) { if (e.dirty) leaving = go else go() }
    BackHandler { leave(onClose) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        HyleGlyphButton(HyleGlyph.BACK, "Back to the files", { leave(onClose) })
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(e.session.path.substringAfterLast('/'), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Hint(if (e.session.readOnly) "Too long to change here" else if (e.dirty) "Not saved" else "Saved")
        }
        HyleGlyphButton(HyleGlyph.UNDO, "Undo", { if (!e.fixed && e.session.undo()) e.fromSession() })
        HyleGlyphButton(HyleGlyph.REDO, "Redo", { if (!e.fixed && e.session.redo()) e.fromSession() })
    }
    if (e.session.encodingIsGuess) Hint("This file isn't plain UTF-8, so its encoding is a guess (${e.session.encodingLabel}). Saving leaves what you didn't touch as it was.")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HylePill("Save", { e.save() }, enabled = e.dirty && !e.fixed, height = 44.dp)
        HylePill("Ask the agent", { leave(onAskAgent) }, tone = HylePillTone.TEXT, height = 44.dp)
    }
    e.note?.let { Hint(it) }
    if (e.file.notKept && e.dirty) Hint("There is no room on this phone to keep what you haven't saved. Save it before you leave.")
    EditorQuestions(e)
    CodeField(e)

    leaving?.let { go ->
        AskSheet(
            "You have words here you haven't saved", "Leave them for later and they are here when you open the file again.",
            "Save", { leaving = null; e.save(); if (!e.session.isDirty) go() }, { leaving = null }, other = "Leave them for later" to { leaving = null; go() },
        )
    }
}

/** Copies unsaved words out of memory after each pause in typing and whenever the screen goes, and looks for changes made elsewhere on the way back. */
@Composable
private fun KeepWords(e: EditorState) {
    LaunchedEffect(e) { e.file.wordsPutBack = false }
    LaunchedEffect(e.field.text) { delay(1000); e.file.keep(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, e) {
        val obs = LifecycleEventObserver { _, ev ->
            // Android may close the app any time after this, without another word.
            if (ev == Lifecycle.Event.ON_STOP) e.file.keep(System.currentTimeMillis())
            if (ev == Lifecycle.Event.ON_RESUME) e.lookAgain()
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); e.file.keep(System.currentTimeMillis()) }
    }
}

/** What has to be settled before going on: words from another time, or a file that changed under the editor. */
@Composable
private fun EditorQuestions(e: EditorState) {
    e.file.recovered?.let { d ->
        Question("There are words here from before that were never saved", "Put them back", { e.session.adoptDraft(d); e.file.recovered = null; e.fromSession() }, "Let them go", { e.file.recovered = null; e.file.keep(0) })
        return
    }
    val changed = e.external is ExternalState.Changed || e.clash
    if (changed) Question("This file changed elsewhere since you opened it. Yours isn't saved.", "Save mine over it", { e.saveOver() }, "Take the other, drop mine", { e.reload() })
    else if (e.external == ExternalState.Deleted) Hint("This file was deleted elsewhere. Saving makes it again.")
}

@Composable
private fun Question(words: String, first: String, onFirst: () -> Unit, second: String, onSecond: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(words, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HylePill(first, onFirst, secondary = true, height = 44.dp)
            HylePill(second, onSecond, tone = HylePillTone.TEXT, height = 44.dp)
        }
    }
}

@Composable
private fun CodeField(e: EditorState) {
    val c = LocalHyleColors.current
    val file = e.file
    val language = remember(e) { Languages.forFileName(e.session.path) }
    val (paint, plain) = rememberCodePaint(e.field.text, language)
    if (plain) Hint("Too long to show in color.")
    val scroll = rememberScrollState(file.scroll)
    DisposableEffect(e) { onDispose { file.scroll = scroll.value; file.cursorStart = e.field.selection.start; file.cursorEnd = e.field.selection.end } }
    var layout by remember(e) { mutableStateOf<TextLayoutResult?>(null) }
    // The mark stays until the text changes, because then the place it pointed at may be somewhere else.
    val mark = remember(e) { file.spot.takeIf { it.line > 0 && !file.spotSeen }?.let { rangeOf(e.session.text, it) } }
    var marking by remember(e) { mutableStateOf(mark != null) }
    LaunchedEffect(layout != null, mark) {
        val at = layout ?: return@LaunchedEffect
        if (mark != null && marking) scroll.scrollTo((at.getLineTop(at.getLineForOffset(mark.start)) - 120f).toInt().coerceAtLeast(0))
        file.spotSeen = true
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 560.dp).background(c.ink).padding(vertical = 8.dp).verticalScroll(scroll)) {
        BasicTextField(
            value = e.field,
            onValueChange = { v -> if (v.text != e.field.text) marking = false; e.type(v) },
            readOnly = e.fixed,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = c.textHigh),
            cursorBrush = SolidColor(c.violet),
            visualTransformation = paint,
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth().drawBehind {
                val at = layout
                if (marking && mark != null && at != null && mark.end <= at.layoutInput.text.length) drawPath(at.getPathForRange(mark.start, mark.end), c.violetDim)
            }.onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.isCtrlPressed && ev.key == Key.S) { e.save(); true } else false
            },
        )
    }
}

/** Where [spot] is in [text], or null when the file no longer has that line. */
internal fun rangeOf(text: String, spot: FileSpot): TextRange? {
    var from = 0
    repeat(spot.line - 1) { from = text.indexOf('\n', from).let { if (it < 0) return null else it + 1 } }
    val end = text.indexOf('\n', from).let { if (it < 0) text.length else it }
    return TextRange((from + spot.startCol).coerceAtMost(end), (from + spot.endCol).coerceAtMost(end))
}
