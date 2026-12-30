package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleChoicePill
import com.asystemofcells.hyle.cells.HyleField
import dev.fonebrew.domain.cost.MoneyText
import dev.fonebrew.ui.rooms.SettingsNote

/**
 * The most a run may spend. A cloud run starts only with a limit set, or with "No limit" said in as many
 * words. [priced] false means the app can't tell what the model costs, so a limit would stop the run at once.
 */
@Composable
internal fun SpendLimitField(limitMinor: Long?, noLimit: Boolean, currency: String, priced: Boolean, onChange: (limitMinor: Long?, noLimit: Boolean) -> Unit) {
    var text by rememberSaveable(currency) { mutableStateOf(MoneyText.of(limitMinor, currency)) }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HyleField(
                text, { t -> text = t; onChange(MoneyText.toMinor(t, currency), false) }, label = "Most this run may spend ($currency)",
                modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = !noLimit,
                error = if (noLimit) null else MoneyText.problem(text, currency),
            )
            HyleChoicePill(noLimit, { onChange(if (noLimit) MoneyText.toMinor(text, currency) else null, !noLimit) }, "No limit")
        }
        if (priced && !noLimit && limitMinor != null) SettingsNote("It stops once this is reached. What a step costs is known only when it is done, so the last one can go a little over.")
        if (!priced && !noLimit) SettingsNote("This model has no price yet, so a limit can't be kept. Set one in Settings, Models, or choose No limit.")
    }
}
