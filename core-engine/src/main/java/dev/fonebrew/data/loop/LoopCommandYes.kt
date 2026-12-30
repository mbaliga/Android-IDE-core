// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.loop

import dev.fonebrew.domain.loop.LoopCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The commands a person said yes to, for each loop, until they take it back or delete the loop. It stays on
 * this phone: no copy, file or Git host carries it, so a loop from anywhere else arrives without a yes.
 */
class LoopCommandYes(private val file: File) {
    private val _kept = MutableStateFlow(read())
    val kept: StateFlow<Map<String, List<LoopCommand>>> = _kept.asStateFlow()

    fun of(loopId: String?): List<LoopCommand> = loopId?.let { _kept.value[it] }.orEmpty()

    fun keys(loopId: String?): Set<String> = of(loopId).mapTo(HashSet()) { it.key }

    /** Adds a yes to [commands]. One whose project isn't here can't have been looked at, so it is left out. */
    @Synchronized fun allow(loopId: String, commands: Collection<LoopCommand>) {
        val new = commands.filter { it.projectId != null }
        if (new.all { it in of(loopId) }) return
        write(_kept.value + (loopId to (new + of(loopId)).distinctBy { it.key }.take(MOST)))
    }

    @Synchronized fun takeBack(loopId: String, command: LoopCommand) {
        val left = of(loopId).filterNot { it.key == command.key }
        if (left.size == of(loopId).size) return
        write(if (left.isEmpty()) _kept.value - loopId else _kept.value + (loopId to left))
    }

    /** The loop is gone, or another came in under its name. */
    @Synchronized fun forget(loopId: String) { if (loopId in _kept.value) write(_kept.value - loopId) }

    private fun write(next: Map<String, List<LoopCommand>>) {
        val text = JSONObject().also { o ->
            next.forEach { (id, list) ->
                o.put(id, JSONArray().also { a -> list.forEach { a.put(JSONObject().put("command", it.command).put("place", it.place).put("project", it.projectId).put("name", it.projectName)) } })
            }
        }.toString()
        _kept.value = next
        // With no room to write it down, a yes holds until the app closes, and one that was taken back must not return.
        try {
            file.parentFile?.mkdirs()
            val half = File(file.path + ".new")
            half.writeText(text)
            if (!half.renameTo(file)) { file.writeText(text); half.delete() }
        } catch (_: java.io.IOException) { file.delete() }
    }

    /** What can't be read counts as no yes at all. */
    private fun read(): Map<String, List<LoopCommand>> = runCatching {
        if (!file.isFile) return emptyMap()
        val o = JSONObject(file.readText())
        o.keys().asSequence().associateWith { id ->
            val a = o.getJSONArray(id)
            (0 until a.length()).map { i -> a.getJSONObject(i).let { LoopCommand(it.getString("command"), it.getString("place"), it.getString("project"), it.optString("name")) } }
        }
    }.getOrDefault(emptyMap())

    private companion object { const val MOST = 50 }
}
