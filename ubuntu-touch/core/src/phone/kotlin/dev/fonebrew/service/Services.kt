// SPDX-License-Identifier: GPL-3.0-or-later
// Android holds an app awake with services. Here the same calls only count who is at work: the window reads
// it and keeps the screen on, because Ubuntu Touch pauses an app whose screen goes off.
package dev.fonebrew.service

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object AtWork {
    private val _who = MutableStateFlow<Set<String>>(emptySet())
    val who: StateFlow<Set<String>> = _who.asStateFlow()
    internal fun start(name: String) = _who.update { it + name }
    internal fun stop(name: String) = _who.update { it - name }
}

class GenerationService {
    companion object {
        fun start(context: Context, who: String = "chat") = AtWork.start(who)
        fun stop(context: Context, who: String = "chat") = AtWork.stop(who)
    }
}

class DownloadService {
    companion object {
        fun start(context: Context) = AtWork.start("download")
        fun stop(context: Context) = AtWork.stop("download")
    }
}

class LoopJobService

class QuietJobService { companion object { const val GIT = 4108; const val TIDY = 4109 } }

/** Nothing here writes out what is said in a file yet. */
class SpeechInFile(private val context: Context) {
    fun whyNot(): String? = "What is said in it can't be written out on Ubuntu Touch yet."
    suspend fun words(uri: Uri): String? = null
}
