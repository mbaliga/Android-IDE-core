@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.fonebrew.ui.rooms

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleChoicePill
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.component.HyleOnOffToggle
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.ui.chat.ChatSheet

/** A page that opens over a room: its name, the way back, and one scrolling column. */
@Composable
internal fun OverRoomPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(LocalHyleColors.current.ink)) {
        // The map leads out of a room; from here the way out is back.
        CompositionLocalProvider(LocalOpenMap provides null) { RoomHeader(title, onBack = onBack) }
        Column(
            Modifier.weight(1f).fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 48.dp),
            content = content,
        )
    }
}

/**
 * The parts every settings page is made of. The page shows the choice itself; what it means sits
 * behind an info mark, so someone who already knows never has to read past it.
 */
@Composable
internal fun SettingsSection(
    title: String,
    info: String? = null,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = LocalHyleColors.current.textHigh,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            trailing()
            if (info != null) InfoMark(title) { open = !open }
        }
        if (info != null && open) InfoText(info)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

/** One on/off choice. The whole row carries the label; [info] explains it on request. */
@Composable
internal fun SettingsSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit, info: String? = null) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh, modifier = Modifier.weight(1f))
            if (info != null) InfoMark(title) { open = !open }
            HyleOnOffToggle(checked = checked, onCheckedChange = onChange, description = title)
        }
        if (info != null && open) InfoText(info)
    }
}

/** One way onward: what it opens, and where it stands now. */
@Composable
internal fun SettingsLink(title: String, onClick: () -> Unit, value: String? = null) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = c.textHigh, modifier = Modifier.weight(1f))
        if (value != null) {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textMid,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
        }
        HyleGlyphIcon(HyleGlyph.FORWARD, c.textMid, size = 18.dp)
    }
}

/** Pick one. [options] pairs the stored value with the words on the pill. */
@Composable
internal fun <T> SettingsChoice(label: String?, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (label != null) Text(label, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh, modifier = Modifier.padding(bottom = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { (value, words) -> HyleChoicePill(value == selected, { onSelect(value) }, words) }
        }
    }
}

/** A quiet line of plain fact under a control. */
@Composable
internal fun SettingsNote(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid, modifier = modifier.padding(vertical = 4.dp))
}

/** Asks before the phone goes online, in the middle of the page and in words, naming who is asked. */
@Composable
internal fun GoOnlineSheet(question: String, source: String, onGo: () -> Unit, onBack: () -> Unit) {
    val c = LocalHyleColors.current
    ChatSheet(onBack) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(question, style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center)
            Text(
                "Fonebrew asks ${source.substringAfter("://").substringBefore('/')} for it, and sends nothing about you.",
                style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center,
            )
            HylePill("Go online", onGo, height = 56.dp)
            HylePill("Take me back", onBack, tone = HylePillTone.TEXT)
        }
    }
}

@Composable
internal fun InfoMark(about: String, onClick: () -> Unit) {
    HyleGlyphButton(HyleGlyph.INFO, "About $about", onClick, tint = LocalHyleColors.current.textMid, glyphSize = 18.dp)
}

@Composable
private fun InfoText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textMid, modifier = Modifier.padding(end = 48.dp, bottom = 12.dp))
}
