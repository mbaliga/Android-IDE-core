// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.video

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.video.VideoJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
    val scope = rememberCoroutineScope()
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
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HylePill("Save to gallery", { scope.launch { said = toGallery(context, file) } }, secondary = true)
        HylePill("Share", { share(context, file) }, secondary = true)
    }
    said?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMid) }
}

/** Copies it where the phone keeps videos. Needs no permission: the app only adds its own file. */
internal suspend fun toGallery(context: Context, file: File): String = withContext(Dispatchers.IO) {
    val into = context.contentResolver
    val row = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "Fonebrew ${file.nameWithoutExtension.take(8)}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Fonebrew")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val uri = runCatching { into.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), row) }.getOrNull() ?: return@withContext "The gallery didn't take it."
    try {
        into.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        into.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        "Saved in Movies, Fonebrew."
    } catch (e: Exception) {
        runCatching { into.delete(uri, null, null) }
        "It wasn't saved. Is there room on the phone?"
    }
}

private fun share(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, null))
}
