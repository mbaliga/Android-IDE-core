// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.choosepreview

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import dev.fonebrew.data.Chooser
import dev.fonebrew.domain.choose.Seat
import dev.fonebrew.ui.CloudSuggestion
import dev.fonebrew.ui.chat.CloudSuggestionSheet
import dev.fonebrew.ui.rooms.ChooserPage
import dev.fonebrew.ui.theme.FonebrewTheme
import com.asystemofcells.hyle.theme.LocalHyleColors

private val seats = listOf(
    Seat("a", "Qwen2.5 3B", false, "Short questions, small talk, quick rewording"),
    Seat("b", "Qwen2.5 Coder 7B", false, "Writing and fixing code"),
    Seat("c", "Llama 3.3 70B", true, "Hard questions, long reasoning, big pieces of code"),
)

/** The choosing page with made-up models, for the picture tour: an emulator can run none of its own. */
fun showChooserPreview(activity: Activity) = (activity as ComponentActivity).setContent {
    FonebrewTheme {
        // In the app the room around the page keeps it clear of the clock.
        Box(Modifier.background(LocalHyleColors.current.ink).systemBarsPadding()) { ChooserPage(Chooser.Choices(on = true, cloudIn = setOf("c")), seats, "Qwen2.5 3B", {}, {}, {}, { _, _ -> }, { _, _ -> }) }
    }
}

fun showCloudSuggestionPreview(activity: Activity) = (activity as ComponentActivity).setContent {
    FonebrewTheme {
        CloudSuggestionSheet(
            CloudSuggestion("Llama 3.3 70B", "Qwen2.5 3B on this phone chose Llama 3.3 70B, 81% sure. Yours for hard questions.", "Qwen2.5 3B", {}, {}, null), {}, {}, {},
        )
    }
}
