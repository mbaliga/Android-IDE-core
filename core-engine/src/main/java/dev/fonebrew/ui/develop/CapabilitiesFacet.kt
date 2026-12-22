package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.layout.Capabilities
import dev.fonebrew.domain.layout.CapabilityRow
import dev.fonebrew.domain.layout.Evidence

/** Settings, About: what this build can do and what it can't, where it runs, and how far it was checked. Plain text on purpose. */
@Composable
fun CapabilitiesFacet() {
    val (missing, here) = Capabilities.rows(dev.fonebrew.flavor.InvocationFeatures.USB_FLASH_AVAILABLE).partition { it.evidence == Evidence.NOT_HERE }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Tests run on a computer, not on a phone.", style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid)
        here.forEach { Capability(it) }
        Text(
            Evidence.NOT_HERE.label, style = MaterialTheme.typography.titleSmall, color = LocalHyleColors.current.textHigh,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
        )
        missing.forEach { Capability(it) }
    }
}

@Composable
private fun Capability(row: CapabilityRow) {
    val c = LocalHyleColors.current
    Column {
        Text(row.name, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
        Text(row.note, style = MaterialTheme.typography.bodySmall, color = c.textMid)
        if (row.where != null) Text("${row.where}. ${row.evidence.label}.", style = MaterialTheme.typography.bodySmall, color = c.textMid)
    }
}
