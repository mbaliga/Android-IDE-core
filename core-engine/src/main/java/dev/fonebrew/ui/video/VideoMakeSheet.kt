// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.component.HyleOnOffToggle
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.data.video.VideoProviderConfig
import dev.fonebrew.domain.video.VideoAsk
import dev.fonebrew.domain.video.VideoPrice
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.rooms.SettingsChoice
import dev.fonebrew.ui.theme.ModelMark
import java.io.File

/**
 * One short video, asked for on one page: what happens, how long, which shape, who makes it and what
 * that costs. Nothing is sent before the button, and the button carries the price.
 */
@Composable
fun VideoMakeSheet(
    providers: List<VideoProviderConfig>,
    draft: String,
    /** A picture already added to the message, which the video can start from. */
    picture: Pair<String, String>?,
    onMake: (VideoProviderConfig, VideoAsk) -> Unit,
    onAddProvider: () -> Unit,
    onDismiss: () -> Unit,
) = ChatSheet(onDismiss) {
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("Make a video", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, modifier = Modifier.semantics { heading() })
        if (providers.isEmpty()) {
            Text(
                "A model that makes video is too large for a phone, so this needs a provider you choose and your own key with them.",
                style = MaterialTheme.typography.bodyLarge, color = c.textMid,
            )
            HylePill("Add a provider", onAddProvider)
            return@Column
        }
        var prompt by rememberSaveable { mutableStateOf(draft) }
        var who by remember { mutableStateOf(providers.first()) }
        var seconds by rememberSaveable { mutableStateOf(0) }
        var tall by rememberSaveable { mutableStateOf(false) }
        var usePicture by rememberSaveable { mutableStateOf(picture != null) }
        val lengths = who.kind.lengths(picture != null && usePicture)
        val length = seconds.takeIf { it in lengths } ?: lengths.first()

        HyleField(prompt, { prompt = it }, label = "What happens in it", singleLine = false, modifier = Modifier.fillMaxWidth())
        if (picture != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Start from the picture you added", style = MaterialTheme.typography.bodyLarge, color = c.textHigh, modifier = Modifier.weight(1f))
                HyleOnOffToggle(usePicture, { usePicture = it }, description = "Start from the picture you added")
            }
        }
        SettingsChoice("How long", lengths.map { it to "$it seconds" }, length) { seconds = it }
        SettingsChoice("Shape", listOf(false to "Wide", true to "Tall"), tall) { tall = it }
        if (providers.size > 1) SettingsChoice("Who makes it", providers.map { it to it.name }, who) { who = it }

        val problem = VideoAsk(prompt, length, tall).problem(who.kind)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModelMark(cloud = true)
            Text(
                (if (picture != null && usePicture) "Your words and the picture go to ${who.name}." else "Your words go to ${who.name}.") +
                    " Price from their page on ${VideoPrice.READ_ON}; what they charge is what counts.",
                style = MaterialTheme.typography.bodySmall, color = c.textMid,
            )
        }
        if (problem != null && prompt.isNotBlank()) Text(problem, style = MaterialTheme.typography.bodyMedium, color = c.textHigh)
        HylePill(
            "Make it, ${VideoPrice.of(who.kind, length)}",
            {
                val from = if (picture != null && usePicture) runCatching { VideoAsk.Picture(picture.second, File(picture.first).readBytes()) }.getOrNull() else null
                onMake(who, VideoAsk(prompt.trim(), length, tall, from))
            },
            enabled = problem == null, height = 56.dp, modifier = Modifier.fillMaxWidth(),
        )
    }
}
