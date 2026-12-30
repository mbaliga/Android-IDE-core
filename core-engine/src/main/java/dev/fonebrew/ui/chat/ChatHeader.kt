package dev.fonebrew.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.council.SeveralModels
import dev.fonebrew.ui.ChatUiState
import dev.fonebrew.ui.rooms.MapButton
import dev.fonebrew.ui.theme.ModelMark

/** What the header says about the model that will answer. Pure, so the wording is testable. */
data class ModelLine(val text: String, val cloud: Boolean?)

fun modelLine(state: ChatUiState): ModelLine {
    // Several answer, so the chat's own model says nothing about where the message goes.
    if (state.councilEnabled && (state.cloudVoices.isNotEmpty() || !state.offersModel)) {
        return ModelLine(SeveralModels.header(state.modelDiversity, state.cloudVoices.map { it.name }), state.cloudVoices.isNotEmpty())
    }
    if (state.noModelActive || (state.standInActive && !state.standInChosen)) return ModelLine("No model yet", null)
    if (state.standInActive) return ModelLine("Test replies, no model", null)
    if (state.onFree) return ModelLine(state.free?.use?.let { "${it.name}, in the cloud, free" } ?: "No free allowance left", state.free?.use?.let { true })
    // Neither here nor in the cloud until it has chosen, so no mark claims either.
    if (state.choosing) return ModelLine("This phone chooses the model", null)
    val cloud = state.models.firstOrNull { it.id == state.activeModelId }?.watched == true
    return ModelLine("${modelName(state.activeModelLabel)}, ${if (cloud) "in the cloud" else "on this phone"}", cloud)
}

/** The registry's cloud entries carry a typed cloud sign; the mark beside the name says it now. */
fun modelName(label: String): String = label.removePrefix("☁").trim()

/**
 * Chat's top row: you, the conversation and the model answering it (each a tap target of its own),
 * the conversation's menu once there is a conversation, and the map.
 */
@Composable
fun ChatHeader(
    title: String,
    line: ModelLine,
    status: String?,
    showMenu: Boolean,
    onMe: () -> Unit,
    onModel: () -> Unit,
    onMenu: () -> Unit,
) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(24.dp))
                .clickable(role = Role.Button, onClick = onMe)
                .semantics { contentDescription = "Me, Myself, I" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(38.dp).background(c.inset, RoundedCornerShape(46, 54, 48, 52)),
                contentAlignment = Alignment.Center,
            ) { Text("Me", style = MaterialTheme.typography.labelMedium, color = c.textHigh) }
        }
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = c.textHigh,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                Modifier.clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClickLabel = "Change the model", onClick = onModel)
                    .heightIn(min = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                line.cloud?.let { ModelMark(cloud = it) }
                Text(
                    line.text + status?.let { ", $it" }.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMid,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                HyleGlyphIcon(HyleGlyph.DOWN, c.textMid, size = 16.dp)
            }
        }
        if (showMenu) HyleGlyphButton(HyleGlyph.MORE, "This conversation", onMenu)
        MapButton()
    }
}
