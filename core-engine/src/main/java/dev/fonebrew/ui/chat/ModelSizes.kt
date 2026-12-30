package dev.fonebrew.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.asystemofcells.hyle.theme.onColorFor
import dev.fonebrew.data.DownloadCenter
import dev.fonebrew.domain.catalog.CatalogModel
import dev.fonebrew.domain.catalog.ModelSize
import dev.fonebrew.domain.catalog.SizedModel
import dev.fonebrew.domain.device.DeviceSpec
import dev.fonebrew.domain.device.FitVerdict
import dev.fonebrew.domain.device.ModelFit
import dev.fonebrew.ui.theme.Radium

private fun gb(bytes: Long): String = "%.1f GB".format(bytes / 1_000_000_000.0)

/** The one line under the model's name: what it costs in space, and whether this phone can run it. */
fun sizeFacts(choice: SizedModel, device: DeviceSpec): String {
    val size = gb(choice.model.sizeBytes)
    return when (choice.fit) {
        FitVerdict.FITS -> "$size to download. Fits this phone."
        FitVerdict.TIGHT -> "$size to download. A tight fit, so replies may be slow."
        FitVerdict.WONT_FIT -> "$size to download. It needs about ${gb(ModelFit.estimateRequired(choice.model.sizeBytes))} of memory, " +
            "and this phone has ${gb(device.totalRamBytes)} in all."
    }
}

/** Why some sizes are grey, or null when none is. */
fun tooBig(choices: List<SizedModel>): String? {
    val grey = choices.filterNot { it.downloadable }.map { it.size.label }
    if (grey.isEmpty()) return null
    val names = if (grey.size == 1) grey[0] else grey.dropLast(1).joinToString(", ") + " and " + grey.last()
    return "$names ${if (grey.size == 1) "needs" else "need"} more memory than this phone can give."
}

/**
 * The shortcut to a real model, right where the conversation starts: four sizes as four cells, each
 * bigger than the last, one named model behind each, and one button. The download runs on while you
 * type or leave, and the chat takes the model up by itself when it lands.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelSizes(
    choices: List<SizedModel>,
    preselected: SizedModel?,
    device: DeviceSpec,
    downloads: Map<String, DownloadCenter.State>,
    onDownload: (CatalogModel) -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    onUseKey: () -> Unit,
    /** Where a model file of one's own is added. */
    onAddFile: () -> Unit = onUseKey,
    /** A cloud model there is a key for already, by name. */
    cloud: String? = null,
    onUseCloud: () -> Unit = {},
    modifier: Modifier = Modifier,
    title: String = "Pick a size to start",
) {
    val c = LocalHyleColors.current
    var picked by rememberSaveable { mutableStateOf(preselected?.size) }
    // A download in flight is the choice, wherever it was started from.
    val live = choices.firstOrNull { downloads.containsKey(it.model.id) }
    val choice = live ?: choices.firstOrNull { it.size == picked } ?: choices.firstOrNull()
    val state = choice?.let { downloads[it.model.id] }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Text(
            when {
                state != null && state.running -> "Getting your model"
                preselected == null -> "This phone is short of memory"
                else -> title
            },
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Medium,
            color = c.textHigh,
            modifier = Modifier.semantics { heading() },
        )
        if (choice == null || preselected == null) {
            Text(
                "None of the listed models fits its ${gb(device.totalRamBytes)}. You can add a smaller model file, or use a cloud model with your own key.",
                style = MaterialTheme.typography.bodyMedium, color = c.textMid,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (cloud != null) HylePill("Use $cloud, in the cloud", onUseCloud, height = 52.dp) else HylePill("Use my own key", onUseKey, height = 52.dp)
                HylePill("Add a model file", onAddFile, tone = HylePillTone.TEXT, height = 52.dp)
            }
            return@Column
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SizeCells(choices, choice.size, locked = state != null) { picked = it }
            if (state == null) tooBig(choices)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMid) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(choice.model.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, color = c.textHigh)
            if (state == null) {
                Text(sizeFacts(choice, device), style = MaterialTheme.typography.bodyMedium, color = c.textMid)
            }
        }
        if (state == null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HylePill("Download", { onDownload(choice.model) }, enabled = choice.downloadable, accent = Radium, height = 52.dp)
                if (cloud != null) HylePill("Use $cloud, in the cloud", onUseCloud, secondary = true, height = 52.dp)
                else HylePill("Use my own key", onUseKey, tone = HylePillTone.TEXT, height = 52.dp)
            }
        } else {
            DownloadProgress(choice.model, state, onPause, onResume, onCancel)
        }
    }
}

private val CELL_DP = mapOf(ModelSize.S to 56, ModelSize.M to 76, ModelSize.L to 92, ModelSize.XL to 104)
private val CELL_SHAPE = mapOf(
    ModelSize.S to RoundedCornerShape(46, 54, 48, 52),
    ModelSize.M to RoundedCornerShape(52, 48, 54, 46),
    ModelSize.L to RoundedCornerShape(47, 53, 46, 54),
    ModelSize.XL to RoundedCornerShape(53, 47, 52, 48),
)

@Composable
private fun SizeCells(choices: List<SizedModel>, selected: ModelSize, locked: Boolean, onPick: (ModelSize) -> Unit) {
    val c = LocalHyleColors.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wanted = choices.sumOf { CELL_DP.getValue(it.size) } + 6 * (choices.size - 1)
        val k = (maxWidth.value / wanted).coerceAtMost(1f)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (choices.size == 4) Arrangement.SpaceBetween else Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            choices.forEach { choice ->
                val on = choice.size == selected
                val ground = if (on) Radium else c.inset
                val ink = when {
                    on -> onColorFor(Radium)
                    choice.downloadable && !locked -> c.textHigh
                    else -> c.textDisabled
                }
                Box(
                    Modifier.size((CELL_DP.getValue(choice.size) * k).dp)
                        .clip(CELL_SHAPE.getValue(choice.size))
                        .background(ground)
                        .clickable(enabled = !locked, role = Role.RadioButton) { onPick(choice.size) }
                        .semantics {
                            this.selected = on
                            contentDescription = "${choice.size.spoken}, ${choice.model.name}, ${gb(choice.model.sizeBytes)}" +
                                if (choice.downloadable) "" else ", too big for this phone"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        choice.size.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        color = ink,
                    )
                }
            }
        }
    }
}

/** One download, said in words and drawn once: used by the new chat and the model sheet. */
@Composable
fun DownloadProgress(
    model: CatalogModel,
    state: DownloadCenter.State,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalHyleColors.current
    val total = state.progress.totalBytes.takeIf { it > 0 } ?: model.sizeBytes
    val fraction = (state.progress.downloadedBytes.toFloat() / total).coerceIn(0f, 1f)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = Radium,
            trackColor = c.inset,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text(
            when {
                state.failed -> "The download stopped: ${state.progress.error.orEmpty().trimEnd('.')}." + if (state.progress.downloadedBytes > 0) " What arrived is kept." else ""
                state.paused -> "Paused at ${gb(state.progress.downloadedBytes)} of ${gb(total)}"
                else -> "${gb(state.progress.downloadedBytes)} of ${gb(total)}. You can leave this screen."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.failed) c.textHigh else c.textMid,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.running) {
                HylePill("Pause", { onPause(model.id) }, secondary = true)
            } else {
                HylePill(if (state.failed) "Try again" else "Resume", { onResume(model.id) }, accent = Radium)
            }
            HylePill("Cancel", { onCancel(model.id) }, tone = HylePillTone.TEXT)
        }
    }
}
