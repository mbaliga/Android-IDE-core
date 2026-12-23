// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import dev.fonebrew.domain.extension.ThemeFile
import dev.fonebrew.domain.extension.ThemePack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * The themes the person added, one file each, kept as they came. Every file goes through [ThemeFile]
 * again each time it is read, so one that got here another way is held to the same rules.
 */
class InstalledThemes(private val dir: File) {
    private val _themes = MutableStateFlow(read())
    val themes: StateFlow<List<ThemePack>> = _themes.asStateFlow()

    /** Adds [good], in place of an earlier one with the same id. */
    fun add(good: ThemeFile.Outcome.Good) {
        dir.mkdirs()
        val part = File(dir, "adding.part")
        part.writeText(good.text)
        val to = file(good.pack.manifest.id)
        if (!part.renameTo(to)) { to.delete(); check(part.renameTo(to)) { "The theme couldn't be saved." } }
        _themes.value = read()
    }

    fun remove(id: String) {
        file(id).delete()
        _themes.value = read()
    }

    fun refresh() { _themes.value = read() }

    /** An id has only small letters, digits, dots and hyphens, so it is safe as a name. */
    private fun file(id: String) = File(dir, id + ThemeFile.SUFFIX)

    private fun read(): List<ThemePack> = dir.listFiles { f -> f.isFile && f.name.endsWith(ThemeFile.SUFFIX) && f.length() <= ThemeFile.MOST_BYTES }.orEmpty()
        .mapNotNull { f -> (runCatching { ThemeFile.open(f.readBytes()) }.getOrNull() as? ThemeFile.Outcome.Good)?.pack?.takeIf { it.manifest.id + ThemeFile.SUFFIX == f.name } }
        .sortedBy { it.manifest.name.lowercase() }
}
