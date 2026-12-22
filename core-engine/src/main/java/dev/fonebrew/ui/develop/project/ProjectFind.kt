package dev.fonebrew.ui.develop.project

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.project.FindProgress
import dev.fonebrew.domain.project.ProjectFinder
import dev.fonebrew.domain.workspace.fuzzy.QuickOpenHit
import dev.fonebrew.domain.workspace.grep.SearchMatch
import dev.fonebrew.ui.develop.Hint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** A place in a file: [line] is 1-based, and the columns are where the words sit on it. */
data class FileSpot(val path: String, val line: Int, val startCol: Int, val endCol: Int)

/** What [typed] turns up in the project: files by name first, then lines by what they say. */
@Composable
internal fun FindResults(finder: ProjectFinder, typed: String, onOpen: (String) -> Unit, onOpenAt: (FileSpot) -> Unit) {
    var names by remember { mutableStateOf<List<QuickOpenHit>>(emptyList()) }
    var words by remember { mutableStateOf<FindProgress?>(null) }
    LaunchedEffect(typed) {
        names = withContext(Dispatchers.Default) { finder.byName(typed, System.currentTimeMillis()) }
        // Names keep up with typing; reading every file waits for a pause in it.
        delay(300)
        words = null
        finder.byWords(typed).collect { words = it }
    }
    val c = LocalHyleColors.current
    val found = words
    if (names.isNotEmpty()) Text("Files", style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.padding(top = 12.dp))
    names.forEach { hit ->
        val name = hit.path.substringAfterLast('/')
        val cut = hit.path.length - name.length
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open") { onOpen(hit.path) }.heightIn(min = 52.dp).padding(vertical = 8.dp)) {
            Text(marked(name, hit.positions.filter { it >= cut }.map { it - cut }), style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (cut > 0) Text(hit.path.take(cut).trimEnd('/'), style = MaterialTheme.typography.bodySmall, color = c.textMid, maxLines = 1, overflow = TextOverflow.StartEllipsis)
        }
    }
    if (found != null && found.files.isNotEmpty()) {
        Text("In files", style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.padding(top = 16.dp))
        found.files.take(MOST_FILES).forEach { f ->
            Text(f.path, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = c.textHigh, maxLines = 1, overflow = TextOverflow.StartEllipsis, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
            f.matches.take(MOST_LINES).forEach { m -> FoundLine(m) { onOpenAt(FileSpot(f.path, m.line, m.startCol, m.endCol)) } }
            if (f.more || f.matches.size > MOST_LINES) Hint("More in this file")
        }
    }
    val tail = when {
        typed.trim().length < 2 -> null
        found == null -> "Reading"
        !found.done -> "Reading. ${found.files.size} so far"
        found.files.isEmpty() && names.isEmpty() -> "Nothing here has that."
        found.files.size > MOST_FILES -> "${found.files.size} files have it. Type more to narrow it down."
        else -> found.cut
    }
    if (tail != null) {
        Text(tail, style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
private fun FoundLine(m: SearchMatch, onOpen: () -> Unit) {
    val c = LocalHyleColors.current
    val (text, marks) = remember(m) { excerpt(m.lineText, m.startCol, m.endCol) }
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open at this line", onClick = onOpen).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(m.line.toString(), style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.width(44.dp))
        Text(marked(text, marks.toList()), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = c.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The part of a long line around the words, without its indent. The second value is where the words are in it. */
internal fun excerpt(line: String, start: Int, end: Int): Pair<String, IntRange> {
    val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0).coerceAtMost(start)
    val from = if (start - indent > LEAD) start - LEAD else indent
    val lead = if (from > indent) "…" else ""
    val text = lead + line.substring(from, minOf(line.length, end + 120))
    return text to (start - from + lead.length until end - from + lead.length)
}

private const val LEAD = 24
private const val MOST_FILES = 40
private const val MOST_LINES = 5

/** Underlined as well as heavier: the match never rests on color alone. */
private fun marked(text: String, at: List<Int>): AnnotatedString = buildAnnotatedString {
    append(text)
    at.filter { it in text.indices }.forEach { addStyle(SpanStyle(fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline), it, it + 1) }
}
