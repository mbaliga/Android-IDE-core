// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.fonebrew.data.DownloadCenter
import dev.fonebrew.domain.net.BigDownload
import dev.fonebrew.ui.develop.AskSheet

/** Asks before a big download on a connection that may charge for it, wherever in the app it was started. */
@Composable
internal fun DownloadAskHost(downloads: DownloadCenter) {
    val ask by downloads.ask.collectAsState()
    ask?.let { a ->
        AskSheet(
            "Download it now?", BigDownload.words(a.request.fileName, a.request.sizeBytes, a.have), "Download now",
            onYes = { downloads.answer(true) }, onBack = { downloads.answer(false) },
        )
    }
}
