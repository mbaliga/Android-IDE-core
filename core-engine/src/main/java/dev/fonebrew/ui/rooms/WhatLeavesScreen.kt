package dev.fonebrew.ui.rooms

import android.net.TrafficStats
import android.os.Process
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.privacy.NetworkUse
import dev.fonebrew.domain.privacy.NetworkUses
import dev.fonebrew.domain.privacy.Reach
import dev.fonebrew.flavor.GeminiNano
import dev.fonebrew.flavor.WatchLink
import kotlinx.coroutines.delay

/**
 * Every reason Fonebrew uses the network, in plain words, above Android's own count of what it has sent.
 * The count is the phone's, not the app's, so it can disagree with the list. That is the point of it.
 */
@Composable
fun WhatLeavesScreen(onClose: () -> Unit) {
    val c = LocalHyleColors.current
    val context = LocalContext.current
    val uses = remember { NetworkUses.inThisBuild(watch = WatchLink.IN_THIS_BUILD, geminiNano = GeminiNano.IN_THIS_BUILD) }
    var sent by remember { mutableStateOf(sentAndReceived()) }
    LaunchedEffect(Unit) { while (true) { delay(2_000); sent = sentAndReceived() } }

    OverRoomPage("What leaves this phone", onClose) {
        Text(NetworkUses.PROMISE, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
        sent?.let { (out, back) ->
            SettingsSection("Android's own count", info = "Android counts what every app sends. This is its number for Fonebrew since the phone last started, model downloads included.") {
                Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                    Count("Sent", Formatter.formatShortFileSize(context, out))
                    Count("Received", Formatter.formatShortFileSize(context, back))
                }
            }
        }
        for (reach in Reach.entries) {
            val here = uses.filter { it.reach == reach }
            if (here.isNotEmpty()) SettingsSection(reach.heading) { here.forEach { UseRow(it) } }
        }
        if (!WatchLink.IN_THIS_BUILD) {
            SettingsNote("This build has no Google library. Gemini Nano and the watch app need one, so neither is here.", Modifier.padding(top = 16.dp))
        }
    }
}

@Composable
private fun Count(label: String, amount: String) {
    val c = LocalHyleColors.current
    Column {
        Text(amount, style = MaterialTheme.typography.headlineSmall, color = c.textHigh)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = c.textMid)
    }
}

/** The name of it; a tap says when it happens, to whom, and what goes. */
@Composable
private fun UseRow(use: NetworkUse) {
    val c = LocalHyleColors.current
    var open by rememberSaveable(use.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }
            .semantics { stateDescription = if (open) "Open" else "Closed" },
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(use.title, style = MaterialTheme.typography.bodyLarge, color = c.textHigh, modifier = Modifier.weight(1f))
            HyleGlyphIcon(if (open) HyleGlyph.UP else HyleGlyph.DOWN, c.textMid, size = 18.dp)
        }
        if (open) Column(Modifier.padding(end = 32.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Said("When", use.starts)
            Said("To", use.to)
            Said("What", use.carries)
        }
    }
}

@Composable
private fun Said(label: String, text: String) {
    val c = LocalHyleColors.current
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.textMid)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textHigh)
    }
}

/** Null where Android won't say. */
private fun sentAndReceived(): Pair<Long, Long>? {
    val out = TrafficStats.getUidTxBytes(Process.myUid())
    val back = TrafficStats.getUidRxBytes(Process.myUid())
    return if (out < 0 || back < 0) null else out to back
}
