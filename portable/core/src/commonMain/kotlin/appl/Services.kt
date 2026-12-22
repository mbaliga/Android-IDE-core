// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.service

import android.content.Context
import android.net.Uri
import dev.fonebrew.phone.Phone
import java.io.File

object GenerationService {
    fun start(c: Context, what: String = "chat") = Phone.awake.hold(true, what)
    fun stop(c: Context, what: String = "chat") = Phone.awake.hold(false, what)
}
object DownloadService {
    fun start(c: Context) = Phone.awake.hold(true, "downloads")
    fun stop(c: Context) = Phone.awake.hold(false, "downloads")
}
class SpeechInFile(c: Context) {
    fun whyNot(): String? = Phone.ears.let { if (it == null) "This phone can't write out speech from a file." else it.whyNot() }
    suspend fun words(u: Uri): String? = Phone.ears?.words(File(u.path!!))
}
