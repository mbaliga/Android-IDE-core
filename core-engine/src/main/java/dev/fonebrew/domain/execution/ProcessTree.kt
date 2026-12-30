// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.execution

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A command and everything it started, found in `/proc`. Ending a shell alone leaves what it started running.
 * [mark] stands in the environment the command was given, and so in that of all it starts: it still finds
 * what has lost its parent on the way.
 */
class ProcessTree(private val root: Int?, private val shell: String, private val mark: String? = null, private val proc: File = File("/proc")) {
    /** Everything seen so far, by number, with when it began: a number is given out again after a while. */
    private val seen = HashMap<Int, String>()
    init { root?.let { r -> stat(r)?.let { seen[r] = it[BEGAN] } } }

    // "12 (a name) S 7 ...": the name can hold anything, a closing bracket too.
    private fun stat(p: Int): List<String>? = runCatching { File(proc, "$p/stat").readText().substringAfterLast(')').trim().split(' ') }.getOrNull()?.takeIf { it.size > BEGAN }

    /** What of it is running now. One that has ended and only waits to be cleared away is not. */
    fun running(): List<Int> {
        val all = HashMap<Int, List<String>>()
        proc.list().orEmpty().mapNotNull { it.toIntOrNull() }.forEach { p -> stat(p)?.let { all[p] = it } }
        val ours = all.keys.filterTo(ArrayList()) { all.getValue(it)[BEGAN] == seen[it] || marked(it) }
        var i = 0
        while (i < ours.size) { val p = ours[i++].toString(); all.forEach { (child, s) -> if (s[PARENT] == p && child !in ours) ours += child } }
        ours.forEach { seen[it] = all.getValue(it)[BEGAN] }
        // The oldest first: a shell that hears of it before its child has no time to print what became of that one.
        return ours.filter { all.getValue(it)[STATE] !in ENDED }.sortedWith(compareBy({ all.getValue(it)[BEGAN].toLongOrNull() }, { it }))
    }

    private fun marked(p: Int) = mark != null && runCatching { File(proc, "$p/environ").readText().split('\u0000').any { it == mark } }.getOrDefault(false)

    /**
     * Ends all of it and says whether none is left. When none of it could ever be seen, that isn't known, so it says no.
     * With [gently] each is asked to end first, and has until [patience] ms are over or [gently] says no. One that
     * starts others while it is ended is met again.
     */
    fun end(patience: Long = 2_000, gently: () -> Boolean = { false }): Boolean {
        var until = System.nanoTime() + patience * 1_000_000
        val asked = HashSet<Int>()
        while (gently() && System.nanoTime() < until) {
            val left = running().ifEmpty { return seen.isNotEmpty() }
            left.filter(asked::add).takeIf { it.isNotEmpty() }?.let { signal("TERM", it) }
            Thread.sleep(50)
        }
        until = System.nanoTime() + patience * 1_000_000
        while (System.nanoTime() < until) {
            signal("KILL", running().ifEmpty { return seen.isNotEmpty() })
            Thread.sleep(20)
        }
        return running().isEmpty() && seen.isNotEmpty()
    }

    private fun signal(name: String, to: List<Int>) {
        runCatching { ProcessBuilder(shell, "-c", "kill -$name ${to.joinToString(" ")}").redirectErrorStream(true).start().waitFor(2, TimeUnit.SECONDS) }
    }

    private companion object {
        /** Where these stand in `/proc/12/stat`, counted from after the name. */
        const val STATE = 0; const val PARENT = 1; const val BEGAN = 19
        val ENDED = setOf("Z", "X")
    }
}
