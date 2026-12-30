package dev.fonebrew.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.cells.HyleFocusLens
import com.asystemofcells.hyle.cells.HyleLensActions
import com.asystemofcells.hyle.cells.HyleLensHeading
import com.asystemofcells.hyle.cells.HylePillTone
import dev.fonebrew.domain.report.AnswerReport
import dev.fonebrew.flavor.InvocationFeatures

/**
 * The way to report something a model made, for anywhere outside a chat, where the same words sit under
 * a long press. Shows nothing in a build that doesn't offer reports, or while [made] has no words yet.
 */
@Composable
fun ReportAnswer(made: () -> AnswerReport.Made, modifier: Modifier = Modifier) {
    if (!InvocationFeatures.FLAG_OUTPUT_ENABLED) return
    var open by remember { mutableStateOf<AnswerReport.Made?>(null) }
    HylePill("Report this answer", { open = made() }, modifier, tone = HylePillTone.TEXT)
    open?.let { FlagOutputDialog(it.words, it.model) { open = null } }
}

/**
 * In-app flagging of a generated output (Play's GenAI policy asks for a way to
 * report offensive AI content without leaving the app). Honouring binding rule 1
 * — no telemetry, no phoning home — the app transmits nothing itself: the dialog
 * prepares a report the *user* sends, via email when a reporting address is
 * configured, else the share sheet.
 */
@Composable
fun FlagOutputDialog(
    content: String,
    modelId: String?,
    onDismiss: () -> Unit,
) {
    val categories = listOf(
        "Harmful or dangerous",
        "Sexual content",
        "Hate or harassment",
        "Deceptive or misleading",
        "Other",
    )
    var selected by remember { mutableStateOf(categories.first()) }
    val context = LocalContext.current

    HyleFocusLens(visible = true, onDismiss = onDismiss) {
        HyleLensHeading(
            "Report this answer",
            "This gets a report ready with the answer in it. You read it and send it yourself. Fonebrew sends nothing.",
        )
        Column {
            run {
                // Single-choice list. Hyle has no radio cell yet, so selection is carried
                // by HyleCard's own selected state rather than a borrowed Material control.
                for (c in categories) {
                    HylePanel(
                        modifier = Modifier.padding(top = 4.dp),
                        onClick = { selected = c },
                        selected = selected == c,
                    ) {
                        Text(c, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        HyleLensActions {
            HylePill(
                text = "Cancel",
                secondary = true,
                onClick = onDismiss,
            )
            Spacer(Modifier.width(8.dp))
            HylePill(
                text = "Get it ready",
                onClick = {
                    val body = AnswerReport.body(selected, modelId, content)
                    val email = InvocationFeatures.FLAG_REPORT_EMAIL
                    val intent = if (email.isNotBlank()) {
                        Intent(Intent.ACTION_SENDTO).apply {
                            data = Uri.parse("mailto:$email")
                            putExtra(Intent.EXTRA_SUBJECT, "Fonebrew output report: $selected")
                            putExtra(Intent.EXTRA_TEXT, body)
                        }
                    } else {
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Fonebrew output report: $selected")
                            putExtra(Intent.EXTRA_TEXT, body)
                        }
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(intent, "Send report"))
                    }
                    onDismiss()
                },
            )
        }
    }
}
