// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.project

import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.project.ProjectGit
import dev.fonebrew.domain.runtime.recipes.FixtureSource
import dev.fonebrew.domain.runtime.recipes.Recipe
import dev.fonebrew.domain.runtime.recipes.RecipeProjects
import dev.fonebrew.domain.workspace.files.Trash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Makes the example project of [recipe], with one commit in a name that is nobody's. Like any new project it is put
 * together where [ProjectRegistry.makingOf] says and gets its place on the list once all of it is there, so one that
 * goes wrong leaves nothing behind.
 */
suspend fun makeExample(registry: ProjectRegistry, git: ProjectGit, recipe: Recipe, from: FixtureSource): ProjectRecord {
    val rec = registry.reserve("${recipe.id}-example", null)
    val dir = registry.makingOf(rec)
    try {
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            RecipeProjects.materialize(PrivateProjectWorkspace(rec.id, dir), recipe, from)
        }
        git.initWithCommit(dir.absolutePath, "Example project: ${recipe.title}", Identity("Fonebrew example", "example@fonebrew.invalid"))
        registry.finish(rec)
        return rec
    } catch (e: Throwable) {
        withContext(NonCancellable + Dispatchers.IO) { Trash.gone(dir) }
        throw e
    }
}
