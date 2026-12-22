package dev.fonebrew.ui.loops

import androidx.compose.runtime.Composable
import com.asystemofcells.hyle.cells.HyleGlyph
import dev.fonebrew.domain.loop.LoopTemplateInfo
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetRow

/**
 * "Templates" (LoopRoom toolbar): browses [LoopTemplateCatalog]'s bundled loop **packages**
 * (asoc-reachability audit item 5, 2026-09-15) — [dev.fonebrew.data.LoopTemplateAssets] had a
 * loader with no caller anywhere in the app; this is that caller. Picking one does NOT install
 * it directly: [onPick] hands the choice back to [LoopRoom], which reads the asset bytes and
 * opens them through the SAME `ImportLoopPackageDialog` (decode+scan, then the full
 * authority-review screen) a user-picked `.floop.json` file gets — a bundled template is not a
 * trust shortcut around that review.
 */
@Composable
fun LoopTemplatesDialog(
    templates: List<LoopTemplateInfo>,
    onDismiss: () -> Unit,
    onPick: (LoopTemplateInfo) -> Unit,
) {
    ChatSheet(onDismiss) {
        templates.forEach { t -> SheetRow(t.displayName, HyleGlyph.LOOP, t.description, onClick = { onPick(t) }) }
    }
}
