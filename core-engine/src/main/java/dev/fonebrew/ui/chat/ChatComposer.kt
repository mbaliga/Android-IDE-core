package dev.fonebrew.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleComposer
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.asystemofcells.hyle.theme.LocalHyleRoles
import dev.fonebrew.domain.council.SeveralModels
import dev.fonebrew.domain.image.PictureMakers
import dev.fonebrew.ui.ChatUiState
import dev.fonebrew.ui.GenPhase
import dev.fonebrew.ui.Object3dGenScope

/** The empty composer's words. Pure: what it says must always match what a send would do. */
fun composerPlaceholder(state: ChatUiState): String = when {
    state.imageMode -> "Describe an image"
    state.object3dMode -> "Describe a 3D object"
    state.sendWaitsForModel -> "Write now, send later"
    !state.engineAvailable -> "This model can't run yet"
    state.genPhase != GenPhase.IDLE -> "Type your next message"
    else -> "Message"
}

/** True when the send button would do something with [text] right now. */
fun canSend(state: ChatUiState, text: String): Boolean =
    text.isNotBlank() && state.genPhase == GenPhase.IDLE &&
        (state.imageMode || state.object3dMode || (state.engineAvailable && !state.sendWaitsForModel))

/** Whether the next message leaves this phone: what makes an image or an object isn't the model that answers. */
fun nextIsCloud(state: ChatUiState): Boolean = when {
    state.imageMode -> state.pictureMaker?.cloud == true
    state.object3dMode -> state.object3dScope == Object3dGenScope.CLOUD
    state.councilEnabled -> state.cloudVoices.isNotEmpty()
    else -> state.activeIsCloud
}

/** Who in the cloud a written answer would come from: the chat's model, or those among the several who answer. */
fun cloudAnswerers(state: ChatUiState): List<String> = when {
    state.councilEnabled -> state.cloudVoices.map { it.name }
    state.activeIsCloud -> listOf(modelName(state.activeModelLabel))
    else -> emptyList()
}

/** True when the button at the end starts a spoken conversation: one model, ready, nothing typed. */
fun offersTalk(state: ChatUiState, text: String): Boolean =
    text.isBlank() && state.genPhase == GenPhase.IDLE && !state.imageMode && !state.object3dMode && !state.councilEnabled &&
        state.engineAvailable && !state.sendWaitsForModel

/**
 * One capsule for everything a turn needs. The field never locks: you can write the next message
 * while a reply is still arriving, or your first one while a model downloads.
 */
@Composable
fun ChatComposer(
    state: ChatUiState,
    text: String,
    onText: (String) -> Unit,
    dictation: DictationControl,
    onAdd: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    /** Opens voice mode; it takes the send button's place while there is nothing to send. */
    onTalk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val busy = state.genPhase != GenPhase.IDLE
    val generationMode = state.imageMode || state.object3dMode
    val c = LocalHyleColors.current
    HyleComposer(
        value = text,
        onValueChange = onText,
        placeholder = when {
            dictation.listening && dictation.heard.isNotBlank() -> dictation.heard
            dictation.listening -> "Listening"
            else -> noStopReason(state) ?: composerPlaceholder(state)
        },
        modifier = modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        leading = { HyleGlyphButton(HyleGlyph.ADD, "Add to this message", onAdd, enabled = !busy) },
        trailing = {
            if (dictation.available && !busy) {
                HyleGlyphButton(
                    if (dictation.listening) HyleGlyph.STOP else HyleGlyph.MIC,
                    if (dictation.listening) "Stop listening" else "Dictate",
                    dictation::toggle,
                    fill = if (dictation.listening) c.inset else null,
                )
            }
            if (busy) {
                // An image or 3D render has no stopping point, so the button says so by being off.
                HyleGlyphButton(HyleGlyph.STOP, "Stop", onStop, enabled = !generationMode, fill = c.textHigh, tint = c.ink)
            } else if (offersTalk(state, text) && !dictation.listening) {
                HyleGlyphButton(HyleGlyph.TALK, "Talk with it", onTalk, fill = c.inset)
            } else {
                val ready = canSend(state, text)
                HyleGlyphButton(
                    HyleGlyph.SEND,
                    if (generationMode) "Generate" else "Send",
                    onSend,
                    enabled = ready,
                    fill = if (ready) c.violet else c.inset,
                    tint = if (ready) c.onViolet else c.textMid,
                )
            }
        },
    )
}

/** While something runs that can't be stopped halfway: why the stop button is off. Null otherwise. Pure. */
fun noStopReason(state: ChatUiState): String? = when {
    state.genPhase == GenPhase.IDLE -> null
    state.imageMode -> "An image can't be stopped halfway"
    state.object3dMode -> "A 3D object can't be stopped halfway"
    else -> null
}

/** What the next message will do differently, one quiet line each, with the way out beside it. */
@Composable
fun ComposerModes(state: ChatUiState, onLeaveMode: () -> Unit, onChooseMaker: () -> Unit, onChooseVoices: () -> Unit, onWebSearchOff: () -> Unit) {
    val still = state.genPhase == GenPhase.IDLE
    if (state.imageMode) {
        ModeLine(
            HyleGlyph.IMAGE, PictureMakers.before(state.pictureMaker), onLeaveMode.takeIf { still }, cloud = state.pictureMaker?.cloud == true,
            change = ("Change" to onChooseMaker).takeIf { still },
        )
    }
    if (state.object3dMode) {
        val cloud = state.object3dScope == Object3dGenScope.CLOUD
        ModeLine(HyleGlyph.SOLID, if (cloud) "This makes a 3D object with ${state.object3dMaker ?: "a service"}, in the cloud" else "This makes a 3D object on this phone", onLeaveMode.takeIf { still }, cloud)
    }
    // Several voices don't search, and neither does whoever makes a picture or an object.
    if (state.webSearchOn && state.activeSupportsSearch && !state.councilEnabled && !state.imageMode && !state.object3dMode) ModeLine(HyleGlyph.GLOBE, "Replies here can search the web", onWebSearchOff, cloud = true)
    if (state.councilEnabled) {
        ModeLine(
            HyleGlyph.CELL, SeveralModels.before(state.modelDiversity, state.cloudVoices.map { it.name }), null, cloud = state.cloudVoices.isNotEmpty(),
            change = ("Change" to onChooseVoices).takeIf { still },
        )
    }
}

@Composable
private fun ModeLine(glyph: HyleGlyph, text: String, onClose: (() -> Unit)?, cloud: Boolean = false, change: Pair<String, () -> Unit>? = null) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HyleGlyphIcon(glyph, if (cloud) LocalHyleRoles.current.cloudText else c.textMid, size = 18.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textMid, modifier = Modifier.weight(1f))
        if (change != null) HylePill(change.first, change.second, tone = HylePillTone.TEXT)
        if (onClose != null) HyleGlyphButton(HyleGlyph.CLOSE, "Turn off: $text", onClose, size = 40.dp, glyphSize = 16.dp, tint = c.textMid)
    }
}

/** A problem that stands between you and the next reply, with the one thing that fixes it. */
@Composable
fun ComposerNotice(text: String, action: String?, onAction: () -> Unit) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.weight(1f).padding(vertical = 4.dp))
        if (action != null) HylePill(action, onAction, tone = HylePillTone.TEXT)
    }
}
