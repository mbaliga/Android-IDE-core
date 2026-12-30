// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.video

import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.ui.components.KeepOrShare
import dev.fonebrew.domain.video.VideoJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A video's place in the chat: what is happening while it is made, the video once it is here, and what
 * can be done about it when it isn't. The message itself never changes; this only shows what there is.
 */
@Composable
fun VideoTurnCard(job: VideoJob?, file: File?, onStop: () -> Unit, onLookAgain: () -> Unit) {
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            file != null -> Player(file)
            job == null -> Text("This video isn't on this phone.", style = MaterialTheme.typography.bodyLarge, color = c.textMid)
            job.open -> {
                Text(job.words(), style = MaterialTheme.typography.bodyLarge)
                val at = job.progress
                if (at != null && at > 0f) LinearProgressIndicator({ at.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = c.textHigh, trackColor = c.hairline)
                else LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.textHigh, trackColor = c.hairline)
                HylePill("Stop", onStop, tone = HylePillTone.TEXT)
            }
            else -> {
                Text(job.words(), style = MaterialTheme.typography.bodyLarge)
                if (job.remoteId != null) HylePill("Look again", onLookAgain, secondary = true, glyph = HyleGlyph.RETRY)
            }
        }
    }
}

@Composable
private fun Player(file: File) {
    val context = LocalContext.current
    val c = LocalHyleColors.current
    var playing by remember(file) { mutableStateOf(false) }
    var said by remember(file) { mutableStateOf<String?>(null) }
    val first by produceState<android.graphics.Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            val r = android.media.MediaMetadataRetriever()
            try { r.setDataSource(file.path); r.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 960, 960) }
            catch (e: RuntimeException) { null } finally { runCatching { r.release() } }
        }
    }
    val shape = first?.let { it.width.toFloat() / it.height } ?: (16f / 9f)
    Box(
        // A tall video would otherwise push the rest of the chat off the screen.
        Modifier.heightIn(max = 420.dp).aspectRatio(shape, matchHeightConstraintsFirst = shape < 1f).clip(RoundedCornerShape(20.dp)).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (playing) {
            AndroidView(
                { ctx ->
                    VideoView(ctx).apply {
                        setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                        setOnErrorListener { _, _, _ -> said = "This phone can't play it. You can still save or share it."; playing = false; true }
                        setOnCompletionListener { playing = false }
                        setVideoPath(file.path)
                        start()
                    }
                },
                onRelease = { it.stopPlayback() },
            )
        } else {
            first?.let { androidx.compose.foundation.Image(it.asImageBitmap(), contentDescription = "The video's first picture", modifier = Modifier.matchParentSize()) }
            HylePill("Play", { said = null; playing = true }, glyph = HyleGlyph.PLAY)
        }
    }
    KeepOrShare(file)
    said?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMid) }
}
