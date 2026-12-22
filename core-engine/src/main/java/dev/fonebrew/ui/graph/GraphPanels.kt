// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleChoicePill
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.thread.GraphWords
import dev.fonebrew.domain.thread.ThreadGraphEdge
import dev.fonebrew.domain.thread.ThreadGraphExplainPath
import dev.fonebrew.domain.thread.ThreadGraphNode
import dev.fonebrew.domain.thread.ThreadNodeKind
import dev.fonebrew.ui.ChatViewModel
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import kotlin.math.roundToInt

/** What can sit under the map, one at a time. */
internal enum class GraphPanel(val label: String) {
    COUNTS("In numbers"),
    LINK("Link two"),
    SHAPE("In words"),
}

@Composable
internal fun GraphPills(panel: GraphPanel?, onPanel: (GraphPanel) -> Unit, onLargeView: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GraphPanel.entries.forEach { HyleChoicePill(selected = panel == it, onClick = { onPanel(it) }, label = it.label) }
        if (onLargeView != null) HyleChoicePill(selected = false, onClick = onLargeView, label = "Large view")
    }
}

@Composable
private fun PanelFrame(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
    content = content,
)

@Composable
private fun Line(text: String) = Text(
    text, style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textHigh, modifier = Modifier.padding(vertical = 4.dp),
)

@Composable
internal fun CountsPanel(numbers: List<String>) = PanelFrame {
    SettingsSection("In numbers", info = "Counts only. A choice counts as kept when you went on with it, and as undone when you went back on it.") {
        if (numbers.isEmpty()) SettingsNote("Nothing to count yet.") else numbers.forEach { Line(it) }
    }
}

/** How two things on the map hang together: tap one, then the other, and read the way between them. */
@Composable
internal fun LinkPanel(
    from: String?,
    to: String?,
    result: ThreadGraphExplainPath.ExplainPathResult?,
    nameOf: (String) -> String,
    onReset: () -> Unit,
) = PanelFrame {
    SettingsSection(
        "Link two",
        info = "Shows the shortest way from one to the other, a link at a time. Links kept as they happened come first. One worked out afterwards is only used when there is no other, and says so.",
        trailing = { if (from != null) HylePill("Start again", onReset, tone = HylePillTone.TEXT) },
    ) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            when {
                from == null -> SettingsNote("Tap one thing on the map, then another.")
                to == null || result == null -> SettingsNote("From ${nameOf(from)}. Now tap another.")
                result.found -> result.extractedPath.orEmpty().forEach { Step(it, nameOf) }
                else -> {
                    Line("Nothing was kept that links these two.")
                    result.inferredAlternative?.let { steps ->
                        SettingsNote("Worked out from the shape of the chat:")
                        steps.forEach { Step(it, nameOf) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(edge: ThreadGraphEdge, nameOf: (String) -> String) = Line(GraphWords.link(edge.kind, nameOf(edge.from), nameOf(edge.to)) + ".")

/** The shape of the chats in words, worked out only while this is open and only when it is on in Settings. */
@Composable
internal fun ShapePanel(viewModel: ChatViewModel) {
    val on by viewModel.observerEnabled.collectAsState()
    var remarks by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(on) { remarks = if (on) runCatching { viewModel.observerRemarks() }.getOrDefault(emptyList()) else null }
    PanelFrame {
        SettingsSection("In words", info = "Describes the shape of your chats by counting, on this phone. It interprets nothing.") {
            val lines = remarks
            when {
                !on -> SettingsNote("This is off. Turn on \u201CDescribe the shape of my chats\u201D in Settings.")
                lines == null -> SettingsNote("Counting\u2026")
                lines.isEmpty() -> SettingsNote("Nothing to say yet.")
                else -> lines.forEach { Line(it) }
            }
        }
    }
}

/** One thing on the map: what it is, what it says, and the way to it. */
@Composable
internal fun NodeSheet(node: ThreadGraphNode, said: String?, onOpen: (() -> Unit)?, onDismiss: () -> Unit) = ChatSheet(onDismiss) {
    SheetBody(GraphWords.kind(node.kind)) {
        GraphWords.says(node, said)?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh, maxLines = 8) }
        SettingsNote(GraphWords.time(node.at))
        node.outcome?.let { SettingsNote(GraphWords.outcome(it)) }
        node.confidence?.let { SettingsNote("The model was ${(it * 100).roundToInt()}% sure of its words") }
        node.sha?.let { SettingsNote(listOfNotNull(it.take(12), node.repoRef).joinToString("  \u00B7  ")) }
        if (onOpen != null) HylePill("Open in chat", onOpen, modifier = Modifier.padding(top = 12.dp))
    }
}

/** One link on the map. The line's dashes say the same thing, so nothing rests on how it is drawn. */
@Composable
internal fun LinkSheet(edge: ThreadGraphEdge, nameOf: (String) -> String, onDismiss: () -> Unit) = ChatSheet(onDismiss) {
    SheetBody(GraphWords.linkKind(edge.kind)) {
        Text(
            GraphWords.link(edge.kind, nameOf(edge.from), nameOf(edge.to)) + ".",
            style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh,
        )
        SettingsNote(GraphWords.known(edge.derivation))
    }
}

@Composable
private fun SheetBody(title: String, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    Text(
        title, style = MaterialTheme.typography.titleLarge, color = LocalHyleColors.current.textHigh,
        modifier = Modifier.padding(bottom = 8.dp).semantics { heading() },
    )
    content()
}

/** Shape and name together, for the kinds that are on the map now. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Legend(kinds: List<ThreadNodeKind>, modifier: Modifier = Modifier) {
    val colors = LocalHyleColors.current
    FlowRow(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        kinds.forEach { kind ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Canvas(Modifier.size(12.dp)) { glyphFor(kind, colors)(this) }
                Text(GraphWords.kind(kind), style = MaterialTheme.typography.labelMedium, color = colors.textMid)
            }
        }
    }
}
