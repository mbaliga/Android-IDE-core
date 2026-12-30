// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.fonebrew.domain.model.OwnModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A file picked with Android's own file picker, on its way to the models. */
object PickedModels {
    /**
     * Looks at [uri] and, when it can be a model and there is room, has [center] copy it in under an id that
     * begins with [prefix]. Returns why not, or null when it is on its way.
     */
    suspend fun bring(context: Context, uri: Uri, prefix: String, center: DownloadCenter, downloader: ModelDownloader, have: List<String>): String? =
        withContext(Dispatchers.IO) {
            val files = context.contentResolver
            var name: String? = null
            var size = -1L
            runCatching {
                files.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        name = c.getString(0)
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
            }
            val kept = OwnModel.fileName(name ?: uri.lastPathSegment)
            OwnModel.split(kept)?.let { return@withContext it }
            val first = runCatching {
                files.openInputStream(uri)?.use { s -> ByteArray(OwnModel.HEADER_BYTES).let { b -> var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r }; b.copyOf(n) } }
            }.getOrNull() ?: return@withContext "That file couldn't be opened. Pick it again, or put it on this phone first."
            OwnModel.header(first)?.let { return@withContext it }
            downloader.noRoom(size)?.let { return@withContext it }
            val fileName = OwnModel.unused(kept, have + center.active.value.values.map { it.request.fileName })
            center.copyIn(prefix + fileName, ModelDownloader.Picked(size) { files.openInputStream(uri) }, fileName, downloader)
            null
        }
}
