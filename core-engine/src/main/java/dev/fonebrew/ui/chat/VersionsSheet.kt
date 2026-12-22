package dev.fonebrew.ui.chat

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.text.Thinking
import dev.fonebrew.domain.tree.BranchNote
import dev.fonebrew.domain.tree.SiblingCompares

/**
 * Every version of one turn: when it was written, by what and how long it is, with any two of them side
 * by side underneath. Each can carry a line on what its branch came to. Nothing here ranks them; picking
 * one goes on from the end of its branch and leaves the others where they are.
 */
@Composable
fun VersionsSheet(
    compare: SiblingCompares.Compare,
    nameOf: (String) -> String,
    notes: Map<String, BranchNote>,
    writing: Set<String>,
    onSumUp: (SiblingCompares.Alternative) -> Unit,
    onContinue: (leafId: String) -> Unit,
    onDismiss: () -> Unit,
) = ChatSheet(onDismiss) {
    val c = LocalHyleColors.current
    val all = compare.alternatives
    // The one in use beside the newest other: what someone asking again wants to see first.
    var pair by remember(compare.branchNodeId, all.size) {
        val active = all.indexOfFirst { it.isActive }.coerceAtLeast(0)
        mutableStateOf(listOfNotNull(active, all.indices.lastOrNull { it != active }))
    }
    Text(
        "${all.size} versions", style = MaterialTheme.typography.titleLarge, color = c.textHigh,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
    )
    all.forEachIndexed { i, v ->
        val shown = i in pair
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .clickable(role = Role.Checkbox, onClickLabel = if (shown) "Shown below" else "Show below") { if (!shown) pair = listOf(pair.last(), i) }
                .semantics { selected = shown }.padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "${i + 1}. ${facts(v, nameOf)}", style = MaterialTheme.typography.bodyLarge, color = c.textHigh,
                    fontWeight = if (v.isActive) FontWeight.SemiBold else FontWeight.Normal,
                )
                Text(
                    listOfNotNull("In use".takeIf { v.isActive }, if (v.turnCount > 1) "${v.turnCount - 1} more after it" else null).joinToString(". ").ifEmpty { "Nothing after it" },
                    style = MaterialTheme.typography.bodySmall, color = c.textMid,
                )
                notes[v.childId]?.let { n ->
                    Text(n.text, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.padding(top = 4.dp))
                    Text(
                        (n.by?.let { "Summed up by $it, on this phone" } ?: "How its last answer begins") + if (n.leafId != v.leafId) ". It has gone on since" else "",
                        style = MaterialTheme.typography.bodySmall, color = c.textMid,
                    )
                }
                if (notes[v.childId]?.leafId != v.leafId) HylePill(
                    if (v.childId in writing) "Reading it" else if (v.childId in notes) "Sum it up again" else "What did it come to?",
                    { onSumUp(v) }, Modifier.offset(x = (-16).dp), enabled = v.childId !in writing, tone = HylePillTone.TEXT,
                )
            }
            if (shown) HyleGlyphIcon(HyleGlyph.CHECK, c.textHigh, size = 18.dp)
        }
    }
    if (pair.size == 2) Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        pair.sorted().forEach { i ->
            val v = all[i]
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Version ${i + 1}", style = MaterialTheme.typography.titleSmall, color = c.textHigh, modifier = Modifier.semantics { heading() })
                if (v.isActive) Text("In use", style = MaterialTheme.typography.bodyMedium, color = c.textMid, modifier = Modifier.heightIn(min = 44.dp))
                else HylePill("Go on from this", { onContinue(v.leafId) }, Modifier.offset(x = (-16).dp), tone = HylePillTone.TEXT, height = 44.dp)
                Text(Thinking.answer(v.text).trim().ifEmpty { "No words" }, style = MaterialTheme.typography.bodyMedium, color = c.textHigh)
            }
        }
    }
}

@Composable
private fun facts(v: SiblingCompares.Alternative, nameOf: (String) -> String): String {
    val at = DateUtils.formatDateTime(LocalContext.current, v.writtenAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)
    val who = if (v.fromPerson) "you" else v.modelId?.let(nameOf) ?: "no model"
    return "$at, $who, ${"%,d".format(v.words)} ${if (v.words == 1) "word" else "words"}"
}
