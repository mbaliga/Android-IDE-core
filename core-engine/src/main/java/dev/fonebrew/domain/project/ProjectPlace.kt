// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import org.json.JSONObject

/** The four parts of an open project. */
enum class ProjectPart(val label: String) { FILES("Files"), CHANGES("Changes"), BRANCHES("Branches"), AGENT("Agent") }

/** Where someone is among their projects: which one, the part of it, the folder, and the file they have open. */
data class ProjectPlace(
    val projectId: String,
    val part: ProjectPart = ProjectPart.FILES,
    /** "" is the project's own folder. */
    val folder: String = "",
    val file: String? = null,
) {
    /**
     * This place as it can be returned to: a folder that has gone gives way to the nearest one above it that
     * is there, and a file that has gone is let go unless words written in it were kept ([hasDraft]).
     */
    fun stillThere(ws: ProjectWorkspace, hasDraft: (String) -> Boolean): ProjectPlace {
        fun at(path: String) = try { ws.stat(path) } catch (_: WorkspaceException) { null }
        var f = folder
        while (f.isNotEmpty() && at(f)?.isDirectory != true) f = f.substringBeforeLast('/', "")
        return copy(folder = f, file = file?.takeIf { p -> at(p)?.let { !it.isDirectory && !it.isSymlink } ?: hasDraft(p) })
    }

    fun encode(): String = JSONObject().put("project", projectId).put("part", part.name).put("folder", folder).put("file", file ?: "").toString()

    companion object {
        /** Null for anything that isn't a place; a path that points outside a project is never returned to. */
        fun decode(text: String): ProjectPlace? = try {
            val o = JSONObject(text)
            val id = o.getString("project")
            if (id.isBlank()) null else ProjectPlace(
                id, ProjectPart.entries.firstOrNull { it.name == o.optString("part") } ?: ProjectPart.FILES,
                WorkspacePaths.normalize(o.optString("folder")), WorkspacePaths.normalize(o.optString("file")).ifEmpty { null },
            )
        } catch (_: Exception) { null }
    }
}
