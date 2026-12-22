package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fonebrew.domain.layout.Capabilities

/** Develop → Status: what works, where it runs, how far it was checked. Plain text on purpose. */
@Composable
fun CapabilitiesFacet() {
    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("What this build can do")
        Text("Nothing below has been checked on a phone by the owner yet; \"Automated tests\" means a computer without a phone.")
        Capabilities.ALL.forEach { row ->
            Column {
                Text(row.name)
                Text("  Runs: ${row.where.label}")
                Text("  Checked: ${row.evidence.label}")
                Text("  ${row.note}")
            }
        }
    }
}
