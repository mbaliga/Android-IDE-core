package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.layout.Capabilities

/** Settings, About: what works, where it runs, and how far it was checked. Plain text on purpose. */
@Composable
fun CapabilitiesFacet() {
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            "Automated tests run on a computer, not on a phone.",
            style = MaterialTheme.typography.bodySmall, color = c.textMid,
        )
        Capabilities.ALL.forEach { row ->
            Column {
                Text(row.name, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
                Text("${row.where.label}. ${row.evidence.label}.", style = MaterialTheme.typography.bodySmall, color = c.textMid)
                Text(row.note, style = MaterialTheme.typography.bodySmall, color = c.textMid)
            }
        }
    }
}
