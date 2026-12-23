package dev.fonebrew.ui.develop.project

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.cells.HyleField
import dev.fonebrew.domain.gitcore.merge.FileResolution
import dev.fonebrew.domain.project.ConflictSnapshot
import dev.fonebrew.domain.project.ProjectStatus
import dev.fonebrew.domain.project.ResolveChoice
import dev.fonebrew.ui.develop.Hint
import dev.fonebrew.ui.develop.WireButton

/**
 * An unfinished merge, shown until it is finished or abandoned. The merge state lives in `.git`, so
 * this screen reappears exactly as it was after the app is killed. "Mine" is your branch, "theirs"
 * is what came from the remote; the common ancestor is shown when git recorded one. State is a
 * glyph plus a word, never colour alone.
 */
@Composable
fun ConflictPanel(c: ProjectController, st: ProjectStatus, snapshot: ConflictSnapshot?) {
    val op = st.operation ?: return
    val busy by c.busy.collectAsState()
    var message by remember(op.message) { mutableStateOf(op.message) }
    var confirmAbort by remember { mutableStateOf(false) }
    val unresolved = snapshot?.files?.count { it.file.resolution != FileResolution.RESOLVED } ?: op.unresolved.size

    Text("⚠ ${op.kind.name.lowercase().replaceFirstChar { it.uppercase() }} in progress", style = MaterialTheme.typography.titleSmall)
    Hint(
        if (!op.ready) "This operation was interrupted while it was writing. It can only be aborted."
        else (if (unresolved == 1) "1 file still needs" else "$unresolved files still need") + " a decision. Nothing is committed until you continue.",
    )
    Spacer(Modifier.height(6.dp))

    snapshot?.files?.forEach { f ->
        HylePanel(Modifier.fillMaxWidth()) {
            Text("${f.file.resolution.glyph} ${f.file.path}  (${f.file.code}, ${f.file.resolution.label})", style = MaterialTheme.typography.labelMedium)
            if (f.file.resolution == FileResolution.RESOLVED) return@HylePanel
            val chosen = remember(f.file.path, f.regions.size) { mutableStateMapOf<Int, ResolveChoice>() }
            f.regions.forEach { r ->
                Spacer(Modifier.height(6.dp))
                Text("Region ${r.index + 1}", style = MaterialTheme.typography.labelSmall)
                Hint("Mine:")
                Text(r.oursText.ifEmpty { "(nothing)" }.take(1200), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                Hint("Theirs:")
                Text(r.theirsText.ifEmpty { "(nothing)" }.take(1200), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                r.baseText?.let { b ->
                    Hint("Common ancestor:")
                    Text(b.ifEmpty { "(nothing)" }.take(1200), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ResolveChoice.OURS to "Keep mine", ResolveChoice.THEIRS to "Take theirs", ResolveChoice.BOTH to "Both").forEach { (ch, label) ->
                        WireButton(label, selected = chosen[r.index] == ch, onClick = { chosen[r.index] = ch })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (f.file.textual && f.regions.isNotEmpty()) {
                    WireButton("Apply my choices", enabled = busy == null && chosen.size == f.regions.size, onClick = { c.resolveRegions(f.file.path, chosen.toMap()) })
                }
                WireButton("Whole file: mine", enabled = busy == null, onClick = { c.resolveFile(f.file.path, ResolveChoice.OURS) })
                WireButton("Whole file: theirs", enabled = busy == null, onClick = { c.resolveFile(f.file.path, ResolveChoice.THEIRS) })
            }
            if (f.file.textual && f.regions.isNotEmpty() && chosen.size < f.regions.size) Hint("Choose for every region (${chosen.size}/${f.regions.size}) to apply.")
        }
        Spacer(Modifier.height(8.dp))
    }

    HyleField(message, { message = it }, label = "Merge commit message", singleLine = false, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HylePill("Continue (commit merge)", enabled = busy == null && op.ready && unresolved == 0, onClick = { c.continueMerge(message.ifBlank { null }) })
        HylePill("Abort merge", secondary = true, enabled = busy == null, onClick = { confirmAbort = true })
    }
    if (unresolved > 0 && op.ready) Hint("Continue is available once every file shows ✓ resolved.")
    if (confirmAbort) {
        Spacer(Modifier.height(6.dp))
        Hint("Abort puts your files back exactly as they were before the pull. If you edited files since, abort refuses and tells you which ones.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HylePill("Abort", onClick = { c.abortMerge(false); confirmAbort = false })
            HylePill("Abort and discard my edits since", onClick = { c.abortMerge(true); confirmAbort = false }, secondary = true)
            HylePill("Keep going", onClick = { confirmAbort = false }, secondary = true)
        }
    }
}
