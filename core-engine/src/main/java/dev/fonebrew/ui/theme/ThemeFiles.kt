// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.theme

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.asystemofcells.hyle.theme.LocalHyleRoles
import com.asystemofcells.hyle.theme.Violet
import com.asystemofcells.hyle.theme.parseHexColor
import dev.fonebrew.data.InstalledThemes
import dev.fonebrew.data.SessionStore
import dev.fonebrew.domain.extension.ThemeColors
import dev.fonebrew.domain.extension.ThemeFile
import dev.fonebrew.domain.extension.ThemePack
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.rooms.SettingsLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Puts a theme on. Everything it sets can be set back by hand in the same place. */
internal fun SessionStore.use(pack: ThemePack) {
    val a = pack.toApply()
    setThemeMode(a.mode)
    setAccentColor(a.accent)
    setTextureIntensity(a.texture)
    setGradientColor(a.gradient)
    setThemeColors(a.colors)
}

/** Themes as files: add one, look at it first, remove it, or save the look that is on now. */
@Composable
internal fun ThemeFiles(session: SessionStore, installed: InstalledThemes, added: List<ThemePack>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf<ThemeFile.Outcome?>(null) }
    var open by remember { mutableStateOf<ThemePack?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var said by remember { mutableStateOf<String?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            looking = withContext(Dispatchers.IO) {
                runCatching {
                    // One byte past the limit is enough to know, however long the file is.
                    context.contentResolver.openInputStream(uri)!!.use { from ->
                        val most = ByteArray(ThemeFile.MOST_BYTES + 1)
                        var n = 0
                        while (n < most.size) { val r = from.read(most, n, most.size - n); if (r < 0) break; n += r }
                        ThemeFile.open(most.copyOf(n))
                    }
                }.getOrElse { ThemeFile.Outcome.Refused(listOf("The file couldn't be opened.")) }
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) scope.launch {
            val text = ThemeFile.write(
                name, "", session.themeMode.value, session.accentColor.value, session.textureIntensity.value, session.gradientColor.value, ThemeColors.decode(session.themeColors.value),
            )
            said = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) } }.fold(
                    { (ThemeFile.open(text.toByteArray()) as? ThemeFile.Outcome.Refused)?.let { "Saved. It can't be added again as it is. ${it.reasons.first()}" } ?: "Saved." }, { "It wasn't saved." },
                )
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        for (t in added) SettingsLink(t.manifest.name, { open = t }, "Added by you, made by ${t.manifest.author}")
        SettingsLink("Add a theme from a file", { said = null; pick.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
        SettingsLink("Save this look as a file", { said = null; naming = true }, said)
    }

    looking?.let { o -> ThemeLookSheet(o, added, { good ->
        runCatching { installed.add(good) }.onSuccess { session.use(good.pack) }.onFailure { said = if (dev.fonebrew.domain.net.Trouble.isFull(it)) "The theme wasn't added. This phone is full." else "The theme wasn't added. Try again." }
        looking = null
    }) { looking = null } }

    open?.let { t ->
        ChatSheet({ open = null }) {
            Page {
                Title(t.manifest.name)
                ThemePreview(t)
                About(t)
                HylePill("Use it", { session.use(t); open = null }, height = 56.dp, modifier = Modifier.fillMaxWidth())
                HylePill("Remove it", { installed.remove(t.manifest.id); open = null }, tone = HylePillTone.TEXT)
            }
        }
    }

    if (naming) ChatSheet({ naming = false }) {
        Page {
            Title("Save this look")
            HyleField(name, { name = it.take(60) }, label = "What to call it", modifier = Modifier.fillMaxWidth())
            HylePill("Choose where", { naming = false; save.launch(ThemeFile.slug(name) + ThemeFile.SUFFIX) }, enabled = name.isNotBlank(), height = 56.dp, modifier = Modifier.fillMaxWidth())
            HylePill("Take me back", { naming = false }, tone = HylePillTone.TEXT)
        }
    }
}

/** What a chosen file holds, before anything changes: the look itself, or why it can't be used. */
@Composable
internal fun ThemeLookSheet(found: ThemeFile.Outcome, added: List<ThemePack>, onAdd: (ThemeFile.Outcome.Good) -> Unit, onDismiss: () -> Unit) = ChatSheet(onDismiss) {
    val c = LocalHyleColors.current
    Page {
        when (found) {
            is ThemeFile.Outcome.Refused -> {
                Title("This theme can't be added")
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    found.reasons.take(6).forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = c.textHigh) }
                    if (found.reasons.size > 6) Text("And ${found.reasons.size - 6} more like these.", style = MaterialTheme.typography.bodyMedium, color = c.textMid)
                }
                HylePill("Close", onDismiss, secondary = true)
            }
            is ThemeFile.Outcome.Good -> {
                val m = found.pack.manifest
                Title(m.name)
                ThemePreview(found.pack)
                About(found.pack)
                added.firstOrNull { it.manifest.id == m.id }?.let {
                    Text("It takes the place of ${it.manifest.name} ${it.manifest.version}.", style = MaterialTheme.typography.bodyMedium, color = c.textHigh)
                }
                HylePill("Add it and use it", { onAdd(found) }, height = 56.dp, modifier = Modifier.fillMaxWidth())
                HylePill("Take me back", onDismiss, tone = HylePillTone.TEXT)
            }
        }
    }
}

@Composable
private fun Page(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp), content = content,
)

@Composable
private fun Title(text: String) = Text(
    text, style = MaterialTheme.typography.headlineSmall, color = LocalHyleColors.current.textHigh, textAlign = TextAlign.Center,
    modifier = Modifier.semantics { heading() },
)

@Composable
private fun About(t: ThemePack) {
    val m = t.manifest
    val licence = if (m.license == "NOASSERTION") "" else ", ${m.license}"
    Text(
        listOf(m.description, "Made by ${m.author}, version ${m.version}$licence. It changes colors and texture, and nothing else.").filter { it.isNotBlank() }.joinToString("\n"),
        style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textMid, textAlign = TextAlign.Center,
    )
}

/** A small piece of a chat drawn with the theme itself, inside the look that is on now. */
@Composable
internal fun ThemePreview(t: ThemePack) {
    val accent = parseHexColor(t.accent) ?: Violet
    ThemeValues(ThemeMode.valueOf(t.mode), accent, t.colors) {
        val c = LocalHyleColors.current
        val roles = LocalHyleRoles.current
        val second = t.gradient?.let(::parseHexColor)
        val ground = if (second == null) Brush.linearGradient(listOf(c.ink, c.ink)) else Brush.linearGradient(listOf(lerp(c.ink, accent, 0.16f), lerp(c.ink, second, 0.16f)))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(ground).hyleTexture(t.texture, c.raised).border(1.dp, c.outline, RoundedCornerShape(24.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "What is a watershed?", style = MaterialTheme.typography.bodyLarge, color = c.textHigh,
                modifier = Modifier.align(Alignment.End).background(c.inset, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            )
            Text("The land whose rain all ends up in the same river.", style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModelMark(cloud = false)
                Text("On this phone", style = MaterialTheme.typography.bodySmall, color = roles.nativeText)
                ModelMark(cloud = true, modifier = Modifier.padding(start = 12.dp))
                Text("In the cloud", style = MaterialTheme.typography.bodySmall, color = roles.cloudText)
            }
            Text("Quiet words look like this.", style = MaterialTheme.typography.bodySmall, color = c.textMid)
            HylePill("A button", {}, height = 44.dp)
        }
    }
}
