package dev.fonebrew.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.asystemofcells.hyle.theme.LocalHyleRoles
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.ledger.LedgerAggregations
import dev.fonebrew.ui.theme.ModelMark
import java.util.Locale

/** A number with its name: the name on the left, the exact figure on the right. */
@Composable
fun FigureRow(name: String, figure: String, cloud: Boolean? = null) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (cloud != null) ModelMark(cloud)
        Text(name, style = MaterialTheme.typography.bodyMedium, color = c.textMid, modifier = Modifier.weight(1f))
        Text(figure, style = MaterialTheme.typography.bodyMedium, color = c.textHigh)
    }
}

/**
 * What went in and out, and what it is estimated to have cost. Costs come from the prices set in
 * Settings, so they are always called an estimate.
 */
@Composable
fun InputOutputCard(totals: LedgerAggregations.Totals, locale: Locale, currencyCode: String, showCost: Boolean = true) {
    Column(Modifier.fillMaxWidth()) {
        FigureRow("Tokens in", LocaleFormat.tokens(totals.inputTokens, locale))
        FigureRow("Tokens out", LocaleFormat.tokens(totals.outputTokens, locale))
        if (showCost) FigureRow("Estimated cost", LocaleFormat.currencyMinor(totals.estCostMinor, currencyCode, locale))
    }
}

/** How much of the work stayed on this phone: the share, a bar of it, and both exact counts. */
@Composable
fun StayedHere(split: LedgerAggregations.ProvenanceSplit, locale: Locale) {
    val c = LocalHyleColors.current
    val roles = LocalHyleRoles.current
    val share = LocaleFormat.percent(split.sovereigntyRatio, locale)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$share stayed on this phone", style = MaterialTheme.typography.headlineSmall, color = c.textHigh)
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(8.dp).clip(CircleShape).background(roles.cloudText)) {
            val here = split.sovereigntyRatio.coerceIn(0.0, 1.0).toFloat()
            if (here > 0f) Box(Modifier.fillMaxWidth(here).height(8.dp).background(roles.nativeText))
        }
        Column {
            FigureRow("On this phone", LocaleFormat.tokens(split.onDeviceTokens, locale) + " tokens", cloud = false)
            FigureRow("In the cloud", LocaleFormat.tokens(split.cloudTokens, locale) + " tokens", cloud = true)
        }
    }
}
