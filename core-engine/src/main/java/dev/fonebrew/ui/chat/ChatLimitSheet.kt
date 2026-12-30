package dev.fonebrew.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.component.HyleOnOffToggle
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.cost.ChatLimit
import dev.fonebrew.domain.cost.MoneyText
import dev.fonebrew.ui.ChatViewModel

/**
 * The most this chat may take from the cloud. Reached from the chat's menu, and by itself when a
 * question would go past it: then it asks first which way to go on. [here] is a model on this phone
 * that could carry on, [unpriced] the active model when nobody has said what it costs.
 */
@Composable
fun ChatLimitSheet(
    spend: ChatViewModel.ChatSpend,
    notice: String?,
    reached: Boolean,
    currency: String,
    unpriced: String?,
    here: String?,
    onHere: () -> Unit,
    onSave: (ChatLimit, everyChat: Boolean) -> Unit,
    onDismiss: () -> Unit,
) = ChatSheet(onDismiss) {
    val c = LocalHyleColors.current
    var money by rememberSaveable { mutableStateOf(MoneyText.of(spend.limit?.costMinor, currency)) }
    var tokens by rememberSaveable { mutableStateOf(spend.limit?.tokens?.toString().orEmpty()) }
    var every by rememberSaveable { mutableStateOf(false) }
    var raising by rememberSaveable { mutableStateOf(!reached) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            notice ?: "The most this chat may take from the cloud", style = MaterialTheme.typography.titleLarge, color = c.textHigh,
            textAlign = if (raising) TextAlign.Start else TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        if (!raising) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (here != null) HylePill("Carry on with $here, on this phone", onHere)
            HylePill("Raise the limit", { raising = true }, secondary = here != null)
            HylePill("Take me back", onDismiss, tone = HylePillTone.TEXT)
        } else {
            HyleField(
                money, { money = it }, label = "Money ($currency)", singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), error = MoneyText.problem(money, currency),
            )
            if (unpriced != null) Text(
                "$unpriced has no price yet, so money can't be counted for it. A token limit works without one.",
                style = MaterialTheme.typography.bodySmall, color = c.textMid,
            )
            HyleField(
                tokens, { t -> tokens = t.filter { it.isDigit() }.take(12) }, label = "Cloud tokens", singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Text("Leave one empty for no limit of that kind. Models on this phone never count. Images, videos and 3D objects from the cloud can't be counted, but none is asked for once the limit is reached.", style = MaterialTheme.typography.bodySmall, color = c.textMid)
            if (spend.rootId != null) SheetToggle("Start every new chat with this", every) { every = it }
            HylePill(
                "Save", { onSave(ChatLimit(MoneyText.toMinor(money, currency), tokens.toLongOrNull()?.takeIf { it > 0 }), every) },
                enabled = money.isBlank() || MoneyText.toMinor(money, currency) != null,
            )
        }
    }
}

@Composable
private fun SheetToggle(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh, modifier = Modifier.weight(1f))
        HyleOnOffToggle(on, onChange, description = text)
    }
}
