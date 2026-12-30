package dev.fonebrew.ui.ide

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.component.HyleOnOffToggle
import com.asystemofcells.hyle.cells.HyleTitle
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.ChangeOp
import dev.fonebrew.domain.diff.Decision
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.diff.LineDiff
import dev.fonebrew.domain.diff.ReviewSession
import dev.fonebrew.domain.project.SeenChange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The shared **diff-review** sheet (agentic-ide §2/§5), now **per-hunk** over the tested
 * `ReviewSession`: each file's change is split into minimal hunks you approve or reject
 * independently; only approved hunks are applied. Review-first — every hunk is approved by
 * default but any can be dropped. Reused by the agentic repo loop (#1) and editable CodeLens (#2).
 */
@Composable
fun ReviewSheet(
    changeSet: ChangeSet,
    title: String,
    commitLabel: String = "Commit",
    busy: Boolean = false,
    /** What the button says with everything turned off, where leaving it all out is a choice of its own. */
    noneLabel: String? = null,
    onCommit: (ChangeSet) -> Unit,
    onCancel: () -> Unit,
) {
    val files = remember(changeSet) { changeSet.effective }
    // One ReviewSession per file (for the hunk structure) + a Compose-observable approve flag/hunk.
    val sessions = remember(changeSet) { files.map { ReviewSession(it.path, it.oldText, it.newText) } }
    val approved = remember(changeSet) {
        sessions.map { s -> mutableStateListOf<Boolean>().apply { repeat(s.hunks.size) { add(true) } } }
    }

    fun approvedChangeSet(): ChangeSet {
        val out = sessions.mapIndexedNotNull { i, s ->
            s.hunks.indices.forEach { j -> s.decide(j, if (approved[i][j]) Decision.APPROVED else Decision.REJECTED) }
            if (s.anyApproved) s.approvedChange().takeIf { !it.isNoop } else null
        }
        return ChangeSet(out)
    }

    val anyApproved = approved.any { it.any { a -> a } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HyleTitle(title)
        if (files.isEmpty()) {
            Text(
                "There is nothing to change.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        } else {
            val totalHunks = sessions.sumOf { it.hunks.size }
            Text(
                (if (files.size == 1) "1 file" else "${files.size} files") + (if (totalHunks == 1) ", changed in one place" else ", changed in $totalHunks places") + ". Turn off what you don't want.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
            ) {
                files.indices.forEach { i ->
                    item(key = files[i].path) { FileHunks(files[i], sessions[i], approved[i]) }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HylePill("Take me back", onClick = onCancel, tone = HylePillTone.TEXT)
            Spacer(Modifier.weight(1f))
            HylePill(
                if (busy) "Working" else if (!anyApproved && noneLabel != null) noneLabel else commitLabel,
                onClick = { onCommit(approvedChangeSet()) },
                enabled = (anyApproved || noneLabel != null) && !busy && files.isNotEmpty(),
            )
        }
    }
}

@Composable
private fun FileHunks(fc: FileChange, session: ReviewSession, approved: MutableList<Boolean>) {
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxWidth()) {
        Text(fc.path, style = MaterialTheme.typography.titleMedium, color = c.textHigh, modifier = Modifier.semantics { heading() })
        Text(
            when (fc.op) { ChangeOp.CREATE -> "New file, ${lines(fc.stat.added)}"; ChangeOp.DELETE -> "Deleted, ${lines(fc.stat.removed)}"; else -> "${lines(fc.stat.added)} in, ${lines(fc.stat.removed)} out" },
            style = MaterialTheme.typography.bodySmall, color = c.textMid,
        )
        if (session.hunks.isEmpty()) Text("There are no single lines to show for this change.", style = MaterialTheme.typography.bodySmall, color = c.textMid)
        session.hunks.forEachIndexed { j, hunk ->
            val at = placeOf(hunk)
            Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(at, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.weight(1f))
                Text(if (approved[j]) "Keep" else "Leave out", style = MaterialTheme.typography.bodySmall, color = c.textMid)
                HyleOnOffToggle(checked = approved[j], onCheckedChange = { approved[j] = it }, description = "Keep $at of ${fc.path}")
            }
            HunkLines(hunk, approved[j])
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** One change to look at, with nothing to decide. [seen] is null while it is being read. */
@Composable
internal fun SeenChangePage(file: String, seen: SeenChange?, onClose: () -> Unit) {
    val c = LocalHyleColors.current
    // Comparing two long files takes a moment, and this is drawn on the thread that answers the finger.
    val hunks by produceState<List<LineDiff.Hunk>?>(null, seen) { value = (seen as? SeenChange.Lines)?.let { s -> withContext(Dispatchers.Default) { LineDiff.diff(s.change.oldText, s.change.newText) } } }
    Column(Modifier.fillMaxSize()) {
        HyleTitle(file.substringAfterLast('/'))
        if ('/' in file) Text(file, style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.padding(horizontal = 24.dp))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
        ) {
            val shown = hunks
            val line = when {
                seen is SeenChange.NoLines -> seen.why
                shown == null -> "Reading"
                shown.isEmpty() -> "There are no single lines to show for this change."
                else -> null
            }
            if (line != null) item { Text(line, style = MaterialTheme.typography.bodyMedium, color = c.textMid) }
            items(shown.orEmpty()) { h ->
                Column {
                    Text(placeOf(h), style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.padding(bottom = 8.dp))
                    HunkLines(h, kept = true)
                }
            }
        }
        HylePill("Take me back", onClick = onClose, tone = HylePillTone.TEXT, modifier = Modifier.padding(16.dp))
    }
}

private fun placeOf(hunk: LineDiff.Hunk) = if (hunk.newCount > 1) "Lines ${hunk.newStart} to ${hunk.newStart + hunk.newCount - 1}" else "Line ${hunk.newStart.coerceAtLeast(1)}"

private fun lines(n: Int) = if (n == 1) "1 line" else "$n lines"

/** New lines are bright, old ones dim and struck through, so nothing hangs on telling red from green. */
@Composable
private fun HunkLines(hunk: LineDiff.Hunk, kept: Boolean) {
    val c = LocalHyleColors.current
    Column(
        Modifier.fillMaxWidth().background(c.inset, RoundedCornerShape(12.dp)).horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp).alpha(if (kept) 1f else 0.5f),
    ) {
        hunk.lines.forEach { line ->
            val (mark, color) = when (line) {
                is LineDiff.Line.Add -> "+" to c.textHigh
                is LineDiff.Line.Remove -> "−" to c.textMid
                is LineDiff.Line.Context -> " " to c.textMid
            }
            Text(
                buildAnnotatedString {
                    append("$mark ")
                    if (line is LineDiff.Line.Remove) withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(line.text) } else append(line.text)
                },
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                fontWeight = if (line is LineDiff.Line.Add) FontWeight.Medium else FontWeight.Normal, color = color, maxLines = 1, softWrap = false,
            )
        }
    }
}
