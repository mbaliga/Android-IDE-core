// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.gitcore.client.TransferEvent

/** How far a clone, a fetch or a push is, for the line that already says which of them it is: "Pulling: 340 KB received". */
object TransferWords {
    fun of(e: TransferEvent): String = when (e) {
        is TransferEvent.Connecting -> "connecting"
        is TransferEvent.Counting -> "your Git host is getting it ready" + (e.percent?.let { ", $it%" } ?: "")
        is TransferEvent.RemoteMessage -> "your Git host says: ${e.text.trim()}"
        is TransferEvent.Receiving -> "${size(e.bytes)} received"
        is TransferEvent.ResolvingDeltas -> "putting it together"
        TransferEvent.Verifying -> "checking that all of it arrived"
        is TransferEvent.CheckingOut -> if (e.done) "the files are written" else "writing the files"
        is TransferEvent.Packing -> "getting it ready to send"
        is TransferEvent.Sending -> "${size(e.bytes)} sent"
    }

    private fun size(bytes: Long) = if (bytes < 1024 * 1024) "${bytes / 1024} KB" else "${bytes / (1024 * 1024)} MB"
}
