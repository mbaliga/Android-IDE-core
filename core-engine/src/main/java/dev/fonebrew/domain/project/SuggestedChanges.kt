// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.diff.ChangeSet

/** What became of the suggested changes somebody said yes to. */
object SuggestedChanges {
    /** The ones that weren't written. They go on waiting, so a file with unsaved words in it costs nobody a suggestion. */
    fun left(approved: ChangeSet, results: List<ProjectEditApplier.Result>): ChangeSet =
        ChangeSet(approved.effective.zip(results).filter { it.second !is ProjectEditApplier.Result.Applied }.map { it.first })

    fun said(results: List<ProjectEditApplier.Result>): List<String> = results.map { r ->
        when (r) {
            is ProjectEditApplier.Result.Applied -> "${r.path} is written"
            is ProjectEditApplier.Result.Stale -> "${r.path} changed since the agent read it, so it was left alone"
            is ProjectEditApplier.Result.Failed -> "${r.path} was not written: ${r.reason}"
        }
    }
}
