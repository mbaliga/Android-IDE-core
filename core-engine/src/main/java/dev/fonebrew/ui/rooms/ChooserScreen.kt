// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.rooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.component.HyleOnOffToggle
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.Chooser
import dev.fonebrew.domain.choose.Seat
import dev.fonebrew.ui.theme.ModelMark

/** Who may be chosen, what each is for, and whether the cloud is asked about first. */
@Composable
fun ChooserScreen(onClose: () -> Unit) {
    val chooser = (LocalContext.current.applicationContext as FonebrewApp).container.chooser
    val choices by chooser.choices.collectAsState()
    val everyone = remember(choices) { chooser.everyone() }
    val who = remember(choices) { chooser.whoChooses()?.displayName }
    ChooserPage(choices, everyone, who, onClose, chooser::setOn, chooser::setAskFirst, chooser::let, chooser::describe)
}

/** The page itself, over whatever it is given, so it can be drawn where there is no model to run. */
@Composable
internal fun ChooserPage(
    choices: Chooser.Choices, everyone: List<Seat>, who: String?, onClose: () -> Unit,
    onOn: (Boolean) -> Unit, onAskFirst: (Boolean) -> Unit, onLet: (Seat, Boolean) -> Unit, onDescribe: (Seat, String) -> Unit,
) {
    fun takesPart(s: Seat) = choices.lets(s)
    OverRoomPage("Let this phone choose", onClose) {
        SettingsSection(
            "Choosing",
            info = "A model on this phone reads each message and picks who answers, going by what you write about each model below. The answer says who was picked and why. " +
                "It stays on this phone when it isn't sure, and a message that looks like it holds a key or a password always does. The agent asks before a model in the cloud reads a file like that. " +
                "Pick \"Let this phone choose\" as a chat's model to use it. Steps of a loop that name no model use it too, and the agent can.",
        ) {
            SettingsSwitch("Let this phone choose", choices.on, onOn)
            when {
                who == null -> SettingsNote("This needs a model on this phone to do the choosing. Download one first.")
                choices.on -> SettingsNote(
                    "$who does the choosing now." + if (everyone.count(::takesPart) < 2) " Let at least two models take part." else "",
                )
            }
        }
        if (choices.on && who != null) {
            SettingsSection("On this phone") { everyone.filter { !it.cloud }.forEach { SeatRow(it, takesPart(it), { on -> onLet(it, on) }) { w -> onDescribe(it, w) } } }
            val cloud = everyone.filter { it.cloud }
            if (cloud.isNotEmpty()) SettingsSection("In the cloud", info = "None takes part until you turn it on. When one is picked, what it has to answer leaves this phone, marked as always.") {
                SettingsSwitch(
                    "Ask me before one is used", choices.askFirst, onAskFirst,
                    info = "In a chat, in a loop you start and in the agent's work on a project, Fonebrew stops and asks when a cloud model was picked. You can keep it on this phone instead. " +
                        "A loop that runs by itself has nobody to ask, so it only uses a cloud model that you chose for a step yourself.",
                )
                cloud.forEach { SeatRow(it, takesPart(it), { on -> onLet(it, on) }) { w -> onDescribe(it, w) } }
            }
        }
    }
}

@Composable
private fun SeatRow(seat: Seat, takesPart: Boolean, onTakePart: (Boolean) -> Unit, onDescribe: (String) -> Unit) {
    val c = LocalHyleColors.current
    var words by rememberSaveable(seat.modelId) { mutableStateOf(seat.goodAt) }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ModelMark(cloud = seat.cloud, size = 11.dp)
            Text(seat.name, style = MaterialTheme.typography.bodyLarge, color = c.textHigh, modifier = Modifier.weight(1f))
            HyleOnOffToggle(takesPart, onTakePart, description = "Let ${seat.name} take part")
        }
        if (takesPart) HyleField(words, { words = it.replace('\n', ' '); onDescribe(words) }, label = "What it's for", modifier = Modifier.fillMaxWidth(), singleLine = false)
    }
}
