// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.cells.rememberHyleHaptics
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.data.loop.LoopCommandYes
import dev.fonebrew.domain.loop.KeptDraft
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.rooms.RoomHeader
import dev.fonebrew.ui.rooms.relativeTime

/** The one line under a loop's name: whether it has run, and when it last changed. */
internal fun loopDetail(loop: Loop, ago: (Long) -> String = ::relativeTime): String {
    val ran = loop.lastRunAt
    return when {
        loop.state == LoopState.RETIRED -> "Retired  ·  ${ago(loop.updatedAt)}"
        ran != null -> "Last run ${ago(ran)}"
        else -> "Not run yet  ·  ${ago(loop.updatedAt)}"
    }
}

/**
 * Where Loops opens: the ones you have, newest change first, and the ways to start another. Making
 * one from a document or a chat leads, because that is what most people have in hand.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LoopLibrary(
    loops: List<Loop>,
    canDistill: Boolean,
    /** What was changed and not saved: a change to one of [loops], or a loop of its own. */
    drafts: List<KeptDraft>,
    onDraft: (KeptDraft) -> Unit,
    onDropDraft: (KeptDraft) -> Unit,
    syncNote: String?,
    /** The loop at work right now, if any. */
    runningId: String?,
    onOpen: (Loop) -> Unit,
    onDuplicate: (Loop) -> Unit,
    onDelete: (Loop) -> Unit,
    onFromDocument: () -> Unit,
    onBlank: () -> Unit,
    onTemplate: () -> Unit,
    onImport: () -> Unit,
    onPush: () -> Unit,
    onPull: () -> Unit,
    onPastRuns: () -> Unit = {},
    /** What the loop at work is waiting to hear, if anything. */
    question: LoopQuestion? = null,
    onAnswer: (Boolean) -> Unit = {},
    /** When the loops that run by themselves do so, by loop id. */
    timings: Map<String, String> = emptyMap(),
    onTry: (Loop) -> Unit = {},
    onTiming: (Loop) -> Unit = {},
    onTimings: () -> Unit = {},
    /** The commands each loop may run, where a yes can be taken back. */
    commandYes: LoopCommandYes? = null,
) {
    val c = LocalHyleColors.current
    var starting by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Loop?>(null) }
    var commandsOf by remember { mutableStateOf<Loop?>(null) }
    var pickedDraft by remember { mutableStateOf<KeptDraft?>(null) }
    /** What is about to be deleted, by name, and how. */
    var deleting by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val alone = drafts.filter { d -> loops.none { it.id == d.loopId } }
    val changed = drafts.mapNotNull { it.loopId }.toSet()
    val haptics = rememberHyleHaptics()

    Column(Modifier.fillMaxSize()) {
        RoomHeader("Loops", subtitle = syncNote, actions = { HyleGlyphButton(HyleGlyph.MORE, "More for loops", { more = true }) })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (loops.isEmpty() && alone.isEmpty()) {
                    item {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Steps that run themselves", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, modifier = Modifier.semantics { heading() })
                            Text(
                                "A loop is a set of steps your model works through, checking its own answer until it holds up.",
                                style = MaterialTheme.typography.bodyLarge, color = c.textMid,
                            )
                        }
                    }
                }
                if (question != null) item { Column(Modifier.padding(12.dp)) { LoopQuestionPanel(question, onAnswer) } }
                items(alone, key = { "draft " + it.key }) { d ->
                    LoopRow(d.name.ifBlank { "Untitled loop" }, if (d.key == runningId) "Running now" else "Not saved yet  ·  ${relativeTime(d.at)}", { onDraft(d) }, onMore = { haptics.tap(); pickedDraft = d })
                }
                items(loops, key = { it.id }) { loop ->
                    LoopRow(
                        loop.name.ifBlank { "Untitled loop" }, if (loop.id == runningId) (if (question != null) "Waiting for you" else "Running now") else listOfNotNull("Changes not saved".takeIf { loop.id in changed }, loopDetail(loop), timings[loop.id]).joinToString("  ·  "), { onOpen(loop) },
                        onMore = { haptics.tap(); picked = loop },
                    )
                }
            }
            HylePill(
                "New loop", { starting = true }, glyph = HyleGlyph.ADD, height = 56.dp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp),
            )
        }
    }

    if (starting) {
        ChatSheet({ starting = false }) {
            SheetRow(
                "From a document", HyleGlyph.DOCUMENT,
                if (canDistill) "A file, a web page or pasted text. Your model reads it and suggests loops" else "Needs a model first",
                enabled = canDistill, onClick = { starting = false; onFromDocument() },
            )
            SheetRow("From a template", HyleGlyph.COPY, onClick = { starting = false; onTemplate() })
            SheetRow("Draw it yourself", HyleGlyph.EDIT, onClick = { starting = false; onBlank() })
            SheetRow("Open a loop file", HyleGlyph.FORWARD, "You see what it can reach before anything runs", onClick = { starting = false; onImport() })
        }
    }
    if (more) {
        ChatSheet({ more = false }) {
            SheetRow("Loops that run by themselves", HyleGlyph.LOOP, onClick = { more = false; onTimings() })
            SheetRow("Past runs", HyleGlyph.RETRY, "What each one did, and where", onClick = { more = false; onPastRuns() })
            SheetRow("Send to your Git host", HyleGlyph.UP, onClick = { more = false; onPush() })
            SheetRow("Get from your Git host", HyleGlyph.DOWN, onClick = { more = false; onPull() })
        }
    }
    picked?.let { loop ->
        ChatSheet({ picked = null }) {
            SheetRow("Open", HyleGlyph.LOOP, onClick = { picked = null; onOpen(loop) })
            SheetRow("Try it out", HyleGlyph.PLAY, "See where it goes, with no model and no cost", onClick = { picked = null; onTry(loop) })
            SheetRow("Run by itself", HyleGlyph.RETRY, timings[loop.id] ?: "At a time you set", onClick = { picked = null; onTiming(loop) })
            if (commandYes?.of(loop.id).orEmpty().isNotEmpty()) SheetRow("Commands it may run", HyleGlyph.CHECK, "See them, or take your yes back", onClick = { picked = null; commandsOf = loop })
            SheetRow("Duplicate", HyleGlyph.COPY, onClick = { picked = null; onDuplicate(loop) })
            SheetRow("Delete", HyleGlyph.DELETE, onClick = { picked = null; deleting = loop.name to { onDelete(loop) } })
        }
    }
    commandYes?.let { yes -> commandsOf?.let { LoopCommandsSheet(it.name, it.id, yes) { commandsOf = null } } }
    pickedDraft?.let { d ->
        ChatSheet({ pickedDraft = null }) {
            SheetRow("Open", HyleGlyph.LOOP, onClick = { pickedDraft = null; onDraft(d) })
            SheetRow("Delete", HyleGlyph.DELETE, onClick = { pickedDraft = null; deleting = d.name to { onDropDraft(d) } })
        }
    }
    deleting?.let { (name, delete) ->
        ChatSheet({ deleting = null }) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    "Delete ${name.ifBlank { "this loop" }}?", style = MaterialTheme.typography.headlineSmall, color = c.textHigh,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                HylePill("Delete", { deleting = null; delete() }, tone = HylePillTone.DANGER, height = 56.dp)
                HylePill("Take me back", { deleting = null }, tone = HylePillTone.TEXT)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LoopRow(name: String, detail: String, onOpen: () -> Unit, onMore: (() -> Unit)?) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clip(RoundedCornerShape(20.dp))
            .combinedClickable(role = Role.Button, onClick = onOpen, onLongClick = onMore)
            .semantics {
                if (onMore != null) customActions = listOf(CustomAccessibilityAction("More for this loop") { onMore(); true })
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HyleGlyphIcon(HyleGlyph.LOOP, c.textMid)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = c.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
