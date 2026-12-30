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
import dev.fonebrew.ui.develop.AskSheet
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

    Text("Two versions to join", style = MaterialTheme.typography.titleSmall)
    Hint(
        if (!op.ready) "This was cut off while it was writing. All you can do is go back to how it was."
        else (if (unresolved == 1) "1 file still needs" else "$unresolved files still need") + " a decision. Nothing is committed until you finish.",
    )
    Spacer(Modifier.height(6.dp))

    snapshot?.files?.forEach { f ->
        HylePanel(Modifier.fillMaxWidth()) {
            Text("${f.file.path}, ${f.file.resolution.label}", style = MaterialTheme.typography.labelMedium)
            if (f.file.resolution == FileResolution.RESOLVED) return@HylePanel
            when (f.file.code) {
                "UD" -> Hint("You changed this file, and theirs deletes it.")
                "DU" -> Hint("You deleted this file, and theirs changes it.")
                "AA" -> Hint("Both of you added a file with this name.")
            }
            // Settled by hand, in the terminal for one. The two buttons for all of it would write over that.
            val byHand = f.file.resolution == FileResolution.READY && f.regions.isEmpty()
            if (byHand) Hint("Nothing in this file clashes any more. All mine and All theirs put one side back over what is in it now.")
            if (!f.file.textual && f.file.code !in setOf("UD", "DU")) Hint("This isn't text, so it is one or the other as a whole.")
            val chosen = remember(f.file.path, f.regions.size) { mutableStateMapOf<Int, ResolveChoice>() }
            f.regions.forEach { r ->
                Spacer(Modifier.height(6.dp))
                Text("Place ${r.index + 1}", style = MaterialTheme.typography.labelSmall)
                Hint("Mine:")
                Text(shown(r.oursText), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                Hint("Theirs:")
                Text(shown(r.theirsText), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                r.baseText?.let { b ->
                    Hint("Before either:")
                    Text(shown(b), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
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
                    WireButton("Use these", enabled = busy == null && chosen.size == f.regions.size, onClick = { c.resolveRegions(f.file.path, chosen.toMap()) })
                }
                if (byHand) WireButton("Use it as it is", enabled = busy == null, onClick = { c.keepAsItIs(f.file.path) })
                WireButton(if (f.file.code == "DU") "Delete it" else if (f.file.code == "UD") "Keep mine" else "All mine", enabled = busy == null, onClick = { c.resolveFile(f.file.path, ResolveChoice.OURS) })
                WireButton(if (f.file.code == "UD") "Delete it" else if (f.file.code == "DU") "Take theirs" else "All theirs", enabled = busy == null, onClick = { c.resolveFile(f.file.path, ResolveChoice.THEIRS) })
            }
            if (f.file.textual && f.regions.isNotEmpty() && chosen.size < f.regions.size) Hint("${chosen.size} of ${f.regions.size} places chosen.")
        }
        Spacer(Modifier.height(8.dp))
    }

    HyleField(message, { message = it }, label = "Commit message", singleLine = false, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HylePill("Finish and commit", enabled = busy == null && op.ready && unresolved == 0, onClick = { c.continueMerge(message.ifBlank { null }) })
        HylePill("Go back to before", secondary = true, enabled = busy == null, onClick = { confirmAbort = true })
    }
    if (unresolved > 0 && op.ready) Hint("You can finish once every file is settled.")
    if (confirmAbort) AskSheet(
        "Go back to before you joined them?", "Your files become what they were. If you changed any since, it stops and says which.",
        "Go back", { c.abortMerge(false); confirmAbort = false }, { confirmAbort = false },
        other = "Go back and drop what I changed since" to { c.abortMerge(true); confirmAbort = false },
    )
}

/** One side of a place, cut where it gets long, and it says so. */
private fun shown(text: String): String = when {
    text.isEmpty() -> "(nothing)"
    text.length <= SHOWN -> text
    else -> text.take(SHOWN) + "\n(${text.length - SHOWN} more characters)"
}
private const val SHOWN = 4_000
