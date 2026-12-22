package dev.fonebrew.ui.develop.project

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.project.DocumentSession
import dev.fonebrew.domain.project.ExternalState
import dev.fonebrew.domain.project.SaveOutcome
import dev.fonebrew.ui.develop.Hint
import dev.fonebrew.ui.develop.WireButton
import kotlinx.coroutines.delay

/**
 * The project editor: the existing editor engine (rope buffer, encoding/line-ending preserving,
 * undo) behind a plain text field. Typing, undo/redo and an approved agent hunk all enter the same
 * [DocumentSession]; Save is a compare-and-set against the revision the buffer started from, so an
 * edit made by a terminal, a pull or the agent is detected instead of overwritten. Unsaved text is
 * mirrored to a crash journal ~1s after each edit and offered back on the next open.
 * Ctrl+S saves with a hardware keyboard. Feel, IME behaviour and large-file scrolling are owner-verified.
 */
@Composable
fun EditorScreen(file: OpenFile, onClose: () -> Unit, onAskAgent: () -> Unit) {
    when (val opened = file.opened) {
        is DocumentSession.Companion.Opened.Refused -> {
            Text(file.spot.path, style = MaterialTheme.typography.titleSmall)
            Hint("This file is not opened as text: ${opened.detail}")
            WireButton("‹ Back", onClick = onClose)
        }
        is DocumentSession.Companion.Opened.Ok -> EditorBody(file, opened.session, onClose, onAskAgent)
    }
}

@Composable
private fun EditorBody(file: OpenFile, session: DocumentSession, onClose: () -> Unit, onAskAgent: () -> Unit) {
    val spot = file.spot.takeIf { it.line > 0 && !file.spotSeen }
    val c = LocalHyleColors.current
    var field by remember(session) { mutableStateOf(session.text.let { TextFieldValue(it, TextRange(file.cursorStart.coerceAtMost(it.length), file.cursorEnd.coerceAtMost(it.length))) }) }
    var dirty by remember(session) { mutableStateOf(session.isDirty) }
    var note by remember(session) { mutableStateOf(if (file.wordsPutBack) "What you hadn't saved is back. Undo takes it out." else null) }
    LaunchedEffect(session) { file.wordsPutBack = false }
    var external by remember(session) { mutableStateOf<ExternalState>(ExternalState.Unchanged) }
    var conflictOnSave by remember(session) { mutableStateOf(false) }
    var confirmClose by remember(session) { mutableStateOf(false) }

    fun syncFromSession() { field = TextFieldValue(session.text, TextRange(session.text.length.coerceAtMost(field.selection.end))); dirty = session.isDirty }

    fun save() {
        when (val r = session.save()) {
            is SaveOutcome.Saved -> { note = "Saved."; conflictOnSave = false; dirty = false; external = ExternalState.Unchanged }
            is SaveOutcome.Conflict -> { conflictOnSave = true; note = "This file changed on disk since you opened it. Nothing was overwritten." }
            SaveOutcome.ReadOnly -> note = "This file is too large to edit safely here; it is read-only."
            is SaveOutcome.Unrepresentable -> note = "Cannot save: the character at position ${r.offset} cannot be stored in this file's encoding (${session.encodingLabel})."
            is SaveOutcome.Failed -> note = "Save failed: ${r.message}"
        }
    }

    // crash journal: ~1s after the last edit
    LaunchedEffect(field.text) {
        if (field.text != session.text) return@LaunchedEffect
        delay(1000)
        file.keep(System.currentTimeMillis())
    }
    // external change check on every resume (cheap: one digest)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, session) {
        val obs = LifecycleEventObserver { _, ev ->
            // Android may close the app any time after this, without another word.
            if (ev == Lifecycle.Event.ON_STOP) file.keep(System.currentTimeMillis())
            if (ev == Lifecycle.Event.ON_RESUME) {
                external = session.checkExternal()
                if (file.recovered == null && external is ExternalState.Changed && !(external as ExternalState.Changed).bufferIsDirty && session.reloadFromDisk()) {
                    syncFromSession(); note = "Reloaded: the file changed outside the editor."; external = ExternalState.Unchanged
                }
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); file.keep(System.currentTimeMillis()) }
    }

    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WireButton("‹ Files", onClick = { if (dirty) confirmClose = true else onClose() })
        Text(session.path + if (dirty) "  ●" else "", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
    }
    Hint(session.encodingLabel + if (session.encodingIsGuess) " - encoding was GUESSED (the file is not valid UTF-8); saving keeps its original bytes where unchanged" else "")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WireButton("Save", enabled = dirty && !session.readOnly, onClick = { save() })
        WireButton("Undo", onClick = { if (session.undo()) syncFromSession() })
        WireButton("Redo", onClick = { if (session.redo()) syncFromSession() })
        WireButton("Ask the agent", onClick = onAskAgent)
    }
    note?.let { Hint(it) }

    file.recovered?.let { d ->
        Spacer(Modifier.height(4.dp))
        Hint("Unsaved text from an earlier session was recovered.")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WireButton("Restore it", onClick = { session.adoptDraft(d); syncFromSession(); file.recovered = null })
            WireButton("Discard it", onClick = { file.recovered = null; file.keep(0) })
        }
    }
    when (val e = external) {
        is ExternalState.Changed -> {
            Hint("⚠ This file was changed outside the editor.")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WireButton("Reload from disk (discard mine)", onClick = { if (session.reloadFromDisk()) { syncFromSession(); external = ExternalState.Unchanged; conflictOnSave = false } })
                WireButton("Keep mine", onClick = { external = ExternalState.Unchanged })
            }
        }
        ExternalState.Deleted -> Hint("⚠ This file was deleted outside the editor. Saving will create it again.")
        ExternalState.Unchanged -> Unit
    }
    if (conflictOnSave) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WireButton("Overwrite theirs with mine", onClick = {
                when (session.saveOverExternal()) { is SaveOutcome.Saved -> { conflictOnSave = false; dirty = false; note = "Saved over the external change." } else -> note = "Could not save." }
            })
            WireButton("Reload theirs (discard mine)", onClick = { if (session.reloadFromDisk()) { syncFromSession(); conflictOnSave = false } })
        }
    }
    if (confirmClose) {
        Hint("You have unsaved edits.")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WireButton("Save and close", onClick = { save(); if (!session.isDirty) onClose() })
            WireButton("Close, keep draft", onClick = onClose)
            WireButton("Cancel", onClick = { confirmClose = false })
        }
    }
    Spacer(Modifier.height(6.dp))
    val scroll = rememberScrollState(file.scroll)
    DisposableEffect(session) { onDispose { file.scroll = scroll.value; file.cursorStart = field.selection.start; file.cursorEnd = field.selection.end } }
    var layout by remember(session) { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    // The mark stays until the text changes, because then the place it pointed at may be somewhere else.
    val mark = remember(session) { spot?.let { rangeOf(session.text, it) } }
    var marking by remember(session) { mutableStateOf(mark != null) }
    LaunchedEffect(layout != null, mark) {
        val at = layout ?: return@LaunchedEffect
        if (mark != null && marking) scroll.scrollTo((at.getLineTop(at.getLineForOffset(mark.start)) - 120f).toInt().coerceAtLeast(0))
        file.spotSeen = true
    }
    // Words from another time are still waiting for an answer: writing over them would lose them.
    val fixed = session.readOnly || file.recovered != null
    Box(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 560.dp).background(c.ink).padding(8.dp).verticalScroll(scroll)) {
        BasicTextField(
            value = field,
            onValueChange = { v ->
                if (fixed) return@BasicTextField
                if (v.text != field.text) marking = false
                field = v
                if (v.text != session.text) session.setText(v.text, System.currentTimeMillis())
                dirty = session.isDirty
            },
            readOnly = fixed,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = c.textHigh),
            cursorBrush = SolidColor(c.violet),
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth().drawBehind {
                val at = layout
                if (marking && mark != null && at != null && mark.end <= at.layoutInput.text.length) drawPath(at.getPathForRange(mark.start, mark.end), c.violetDim)
            }.onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.isCtrlPressed && ev.key == Key.S) { save(); true } else false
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
