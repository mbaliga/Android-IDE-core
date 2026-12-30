// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.components

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.theme.LocalHyleColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A picture that was made in a chat, sharp at the size it is shown, with the ways to keep it elsewhere. */
@Composable
internal fun MadePicture(path: String) {
    val file = remember(path) { File(path) }
    val seen by produceState<Result<ImageBitmap>?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, size)
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = MadeFiles.sample(size.outWidth, size.outHeight) })!!.asImageBitmap()
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val picture = seen
        when {
            picture == null -> Text("Opening it", style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid)
            picture.isFailure -> Text("The picture isn't on this phone any more.", style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textMid)
            else -> Image(
                picture.getOrThrow(), contentDescription = "The picture that was made", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(0.8f).heightIn(max = 320.dp).clip(RoundedCornerShape(12.dp)),
            )
        }
        if (picture?.isSuccess == true) KeepOrShare(file)
    }
}

/** Ways out of the app for a file it made: the phone's gallery for a picture or a video, a file of the person's choice for the rest. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeepOrShare(file: File) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val type = MadeFiles.type(file.name)
    var said by remember(file) { mutableStateOf<String?>(null) }
    val asFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { to ->
        if (to != null) scope.launch {
            said = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(to)!!.use { out -> file.inputStream().use { it.copyTo(out) } } }.fold({ "Saved." }, { "It wasn't saved. Is there room there?" })
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (type.startsWith("image/") || type.startsWith("video/")) HylePill("Save to gallery", { scope.launch { said = toGallery(context, file, type) } }, secondary = true)
        else HylePill("Save as a file", { asFile.launch("Fonebrew ${file.nameWithoutExtension.take(8)}.${file.extension}") }, secondary = true)
        HylePill("Share", { if (!share(context, file, type)) said = "It couldn't be shared." }, secondary = true)
    }
    said?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid) }
}

internal object MadeFiles {
    fun type(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"
        "mp4" -> "video/mp4"
        "glb" -> "model/gltf-binary"; "gltf" -> "model/gltf+json"; "obj" -> "model/obj"; "stl" -> "model/stl"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }

    /** By how much a picture is made smaller while it is read: never below what a phone's screen shows. */
    fun sample(width: Int, height: Int): Int {
        var by = 1
        while (maxOf(width, height) / (by * 2) >= SHARP) by *= 2
        return by
    }
    private const val SHARP = 1_080
}

/** Copies it where the phone keeps pictures or videos. Needs no permission: the app only adds its own file. */
private suspend fun toGallery(context: Context, file: File, type: String): String = withContext(Dispatchers.IO) {
    val into = context.contentResolver
    val video = type.startsWith("video/")
    val row = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "Fonebrew ${file.nameWithoutExtension.take(8)}.${file.extension}")
        put(MediaStore.MediaColumns.MIME_TYPE, type)
        put(MediaStore.MediaColumns.RELATIVE_PATH, (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/Fonebrew")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val at = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val uri = runCatching { into.insert(at, row) }.getOrNull() ?: return@withContext "The gallery didn't take it."
    try {
        into.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        into.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        if (video) "Saved in Movies, Fonebrew." else "Saved in Pictures, Fonebrew."
    } catch (e: Exception) {
        runCatching { into.delete(uri, null, null) }
        "It wasn't saved. Is there room on the phone?"
    }
}

private fun share(context: Context, file: File, type: String): Boolean = runCatching {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, null))
}.isSuccess
