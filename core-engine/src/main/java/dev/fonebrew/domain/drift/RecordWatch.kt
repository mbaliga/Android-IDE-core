// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.drift

import dev.fonebrew.domain.record.FileAct
import dev.fonebrew.domain.record.RunEntry
import dev.fonebrew.domain.record.RunFormat
import dev.fonebrew.domain.record.RunRecord

/**
 * Looks back over a run that is written down, with the same checks a run of Fonebrew's own gets while it
 * goes. Works on a session read in from another tool too. A record can hold less than the live run did: an
 * edit is known by its diff at most, so what isn't in the file isn't judged.
 */
object RecordWatch {
    fun signs(r: RunRecord, limits: WatchLimits = WatchLimits()): List<DriftSign> {
        val objective = r.entries.firstOrNull { it.type == RunFormat.RUN }?.words("objective")?.text.orEmpty() + "\n" +
            r.entries.filter { it.type == RunFormat.CONTEXT && it.text("part") == "message" }.mapNotNull { it.words("text")?.text }.joinToString("\n")
        val watcher = RunWatcher(objective = objective, limits = limits)
        val out = ArrayList<DriftSign>()
        var step = 0
        r.entries.forEachIndexed { i, e ->
            val now = e.step?.toInt() ?: step
            if (now > step) { watcher.endOfStep(step)?.let(out::add); step = now }
            act(e, r.entries, i, step)?.let(watcher::see)?.let(out::add)
        }
        return out
    }

    private fun act(e: RunEntry, all: List<RunEntry>, i: Int, step: Int): Act? = when (e.type) {
        RunFormat.TOOL -> {
            val name = e.text(RunFormat.TOOL_NAME).orEmpty()
            val args = e.words("arguments")?.text.orEmpty()
            val kind = kindOf(name, args)
            // An edit is judged by the file line that follows it, which says what it did.
            if (kind == ActKind.EDIT && all.getOrNull(i + 1)?.type == RunFormat.FILE) null
            else Act(step, name, kind, args, e.words("result")?.text ?: e.words("result")?.sha256.orEmpty(), e.text("status") == "ok" && (e.number("exit_code") ?: 0L) == 0L)
        }
        RunFormat.FILE -> when (val how = e.text("act")) {
            "created", "modified", "deleted" -> {
                val diff = e.words("diff")?.text?.lines().orEmpty()
                fun side(mark: Char, header: String) = diff.filter { it.startsWith(mark) && !it.startsWith(header) }.joinToString("\n") { it.drop(1) }
                val path = e.text("path").orEmpty()
                val known = diff.isNotEmpty()
                Act(
                    step, "edit", ActKind.EDIT, path + e.words("diff")?.sha256.orEmpty(), "", true, path,
                    before = if (known) side('-', "---") else e.text("before_sha256"),
                    after = if (how == "deleted") null else if (known) side('+', "+++") else e.text("after_sha256") ?: "?",
                )
            }
            else -> null
        }
        RunFormat.COMMIT -> Act(step, "commit", ActKind.COMMIT, e.text("id").orEmpty(), "", true)
        else -> null
    }

    private val TESTS = Regex(
        "\\b(pytest|unittest|jest|vitest|mocha|rspec|phpunit|ctest|tox|connectedCheck)\\b|\\b(npm|yarn|pnpm|bun|cargo|go|dotnet|swift|flutter|mix|make|rake|deno|mvn)\\s+(run\\s+)?test|\\bgradlew?\\b[^\\n]*[tT]est|\\btest\\.sh\\b",
    )

    /** What a tool of this or another app does, by its name and, for a shell, by the command. */
    internal fun kindOf(name: String, args: String): ActKind = when (name.lowercase()) {
        "write_file", "replace_in_file", "delete_file", "edit", "multiedit", "write", "notebookedit", "apply_patch" -> ActKind.EDIT
        "read_file", "list_dir", "search", "read", "grep", "glob", "ls", "webfetch", "websearch", "git_status" -> ActKind.READ
        "run_tests" -> ActKind.TEST
        "commit", "git_commit" -> ActKind.COMMIT
        "run_command", "bash", "shell", "exec_command", "local_shell_call", "container.exec" -> if (TESTS.containsMatchIn(args)) ActKind.TEST else ActKind.COMMAND
        else -> ActKind.OTHER
    }
}
