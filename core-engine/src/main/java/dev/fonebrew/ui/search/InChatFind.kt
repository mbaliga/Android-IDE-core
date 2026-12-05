package dev.fonebrew.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.component.HyleField
import com.asystemofcells.hyle.component.HyleOptionToggle
import com.asystemofcells.hyle.theme.LocalHyleColors

/**
 * S9's in-chat find bar: sits above the thread (continuity with the app-wide overlay — see
 * [dev.fonebrew.ui.ChatScreen]'s wiring). Row-level highlighting only, not sub-string spans inside
 * the rendered turn — the message body renders through the mikepenz markdown composable
 * ([dev.fonebrew.ui.ChatScreen]'s `Markdown(...)` call, per this repo's Compose↔markdown pin), which
 * owns its own text layout; splicing [InChatFindPresenter.Hit] ranges into markdown-rendered
 * output isn't something that composable exposes a seam for. The current-hit *row* still gets a
 * clear visual marker (the caller passes `highlighted` into the turn it renders) and the ribbon
 * still reports precise "n of m" counts — the presenter computes exact character ranges even
 * though this pass only surfaces them at row granularity.
 */
@Composable
fun InChatFindBar(
    query: String,
    onQueryChange: (String) -> Unit,
    options: InChatFindPresenter.FindOptions,
    onOptionsChange: (InChatFindPresenter.FindOptions) -> Unit,
    statusText: String,
    hasHits: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    /** Reverse continuity (§9): promote what's typed here to the app-wide search overlay. */
    onSearchAllChats: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalHyleColors.current
    Column(modifier.fillMaxWidth().background(c.raised)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            HyleField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = "Find in this chat",
                focusGlow = true,
                modifier = Modifier.weight(1f),
            )
            FindIconButton("‹", "Previous match", enabled = hasHits, onClick = onPrevious)
            FindIconButton("›", "Next match", enabled = hasHits, onClick = onNext)
            FindIconButton("✕", "Close find", enabled = true, onClick = onClose)
        }
        // Options and the count share a second row: three 48dp option toggles do not fit beside
        // the field and the three step buttons at phone width. Each toggle says its state with a
        // tick and a fill AND a word, so the on/off state never rides on hue alone.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            findToggleSpecs(options).forEach { spec ->
                HyleOptionToggle(
                    glyph = spec.glyph,
                    word = spec.word,
                    checked = spec.checked,
                    onCheckedChange = { onOptionsChange(options.withToggled(spec.kind)) },
                    description = spec.description,
                )
            }
            Text(
                statusText,
                style = MaterialTheme.typography.labelSmall,
                color = c.textMid,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 6.dp),
            )
        }
        if (query.isNotBlank()) {
            Text(
                "Search all chats for “$query”",
                style = MaterialTheme.typography.labelSmall,
                color = c.violet,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onSearchAllChats)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun FindIconButton(glyph: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val c = LocalHyleColors.current
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = MaterialTheme.typography.titleMedium, color = if (enabled) c.textHigh else c.textDisabled)
    }
}
