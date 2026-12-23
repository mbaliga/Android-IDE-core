// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.sync

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Every message as its own open file in a zip, laid out as in a Git repository. Written a page at a time. */
object TreeZip {
    suspend fun write(pages: NodePages, out: OutputStream, pageSize: Int = TreeSync.PAGE, onProgress: (Int) -> Unit = {}): Int {
        val zip = ZipOutputStream(out)
        zip.putNextEntry(ZipEntry(TreeArchive.MANIFEST_PATH)); zip.write(TreeArchive.manifest().toByteArray()); zip.closeEntry()
        var after: NodePages.Cursor? = null
        var n = 0
        while (true) {
            val page = pages.page(after, pageSize)
            if (page.isEmpty()) break
            for (node in page) {
                val (name, text) = TreeArchive.nodeFile(node)
                zip.putNextEntry(ZipEntry("${TreeArchive.NODES_DIR_PATH}/$name")); zip.write(text.toByteArray()); zip.closeEntry()
            }
            after = page.last().let { NodePages.Cursor(it.createdAt, it.id) }
            n += page.size
            onProgress(n)
        }
        zip.finish()
        return n
    }
}
