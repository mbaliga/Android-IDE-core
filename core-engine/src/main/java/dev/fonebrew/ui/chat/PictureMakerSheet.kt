// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.chat

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.image.PictureMaker
import dev.fonebrew.ui.theme.ModelMark

/** Who makes the image. This phone first, then the providers the person added, marked and named. */
@Composable
fun PictureMakerSheet(makers: List<PictureMaker>, limited: Boolean, onPick: (PictureMaker) -> Unit, onOpenModels: () -> Unit, onDismiss: () -> Unit) = ChatSheet(onDismiss) {
    SheetTitle("Who makes the image?")
    val (cloud, here) = makers.partition { it.cloud }
    if (makers.isEmpty()) Say("There is nothing here to make one yet. Download an image model to make them on this phone, or add a provider with your own key.")
    if (here.isNotEmpty()) {
        SheetHeading("On this phone. Nothing is sent")
        here.forEach { m -> SheetRow(m.name, lead = { ModelMark(cloud = false, size = 11.dp) }, onClick = { onPick(m) }) }
    }
    if (cloud.isNotEmpty()) {
        SheetHeading("In the cloud. What you write leaves this phone")
        cloud.forEach { m -> SheetRow(m.name, detail = "Gets your words, and may charge you", lead = { ModelMark(cloud = true, size = 11.dp) }, onClick = { onPick(m) }) }
        if (limited) Say("The app isn't told what these images cost, so they don't count towards this chat's limit. Once the limit is reached, none is asked for.")
    }
    if (here.isEmpty()) HylePill("Open Models", onOpenModels, secondary = cloud.isNotEmpty(), modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
}

@Composable
private fun Say(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textMid, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
