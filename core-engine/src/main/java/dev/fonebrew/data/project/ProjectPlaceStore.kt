// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.project

import dev.fonebrew.domain.project.ProjectPlace
import java.io.File

/** Keeps the last [ProjectPlace] in one small file, so it is found again after Android has closed the app. */
class ProjectPlaceStore(private val file: File) {
    fun load(): ProjectPlace? = runCatching { file.readText() }.getOrNull()?.let(ProjectPlace::decode)

    /** Null forgets it. Losing the place is never worth a crash, so a full disk is let pass. */
    fun save(place: ProjectPlace?) {
        if (place == null) { file.delete(); return }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(place.encode())
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
}
