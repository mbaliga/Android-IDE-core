// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.project

import dev.fonebrew.domain.agent.AgentRunLog
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.CallStatus
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.agent.SessionOutcome
import dev.fonebrew.domain.agent.StepCall
import dev.fonebrew.domain.agent.StopReason
import dev.fonebrew.domain.agent.TurnUsage
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What the agent was asked to suggest, and what it suggested, kept on disk until the person has dealt with
 * it. [from] is where its files were read: a project on this phone, or a Git host.
 */
data class Suggestion(
    val from: String?,
    val objective: String,
    val modelId: String,
    val onDevice: Boolean,
    /** Null while the run is going, so one found on disk like that was cut off. */
    val made: Made? = null,
) {
    data class Made(val changes: ChangeSet, val filesRead: List<String>, val words: String, val log: AgentRunLog?, val recordId: String?, val at: Long)
}

class SuggestionFile(private val file: File) {
    @Synchronized
    fun write(s: Suggestion) {
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".new")
        temp.writeText(encode(s))
        if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
    }

    /** Null when there is none, or when it can't be read. */
    @Synchronized
    fun read(): Suggestion? = runCatching { decode(file.readText()) }.getOrNull()

    @Synchronized
    fun clear() { file.delete() }

    companion object {
        fun encode(s: Suggestion): String = JSONObject()
            .put("from", s.from).put("objective", s.objective).put("model", s.modelId).put("onDevice", s.onDevice)
            .also { o ->
                s.made?.let { m ->
                    o.put(
                        "made",
                        JSONObject().put("files", JSONArray(m.changes.changes.map { JSONObject().put("path", it.path).put("was", it.oldText).put("now", it.newText) }))
                            .put("read", JSONArray(m.filesRead)).put("words", m.words).put("record", m.recordId).put("at", m.at).put("log", m.log?.let(::encode)),
                    )
                }
            }
            .toString()

        fun decode(json: String): Suggestion {
            val o = JSONObject(json)
            return Suggestion(
                o.text("from"), o.getString("objective"), o.getString("model"), o.getBoolean("onDevice"),
                o.optJSONObject("made")?.let { m ->
                    val changes = ChangeSet(m.getJSONArray("files").objects().map { FileChange(it.getString("path"), it.getString("was"), it.getString("now")) })
                    Suggestion.Made(
                        changes, m.getJSONArray("read").strings(), m.getString("words"),
                        // The steps are only there to look at: the changes are worth having without them.
                        m.optJSONObject("log")?.let { l -> runCatching { decodeLog(l, changes) }.getOrNull() },
                        m.text("record"), m.getLong("at"),
                    )
                },
            )
        }

        private fun encode(l: AgentRunLog): JSONObject = with(l.outcome) {
            JSONObject().put("engine", l.engine.name).put("cloud", l.engine.cloud).put("objective", l.objective).put("notes", JSONArray(l.seedNotes))
                .put("stop", stop.name).put("detail", stopDetail).put("summary", summary).put("read", JSONArray(filesRead))
                .put("steps", JSONArray(steps.map { s ->
                    JSONObject().put("number", s.number).put("note", s.note).put("usage", s.usage?.let(::encode))
                        .put("calls", JSONArray(s.calls.map { JSONObject().put("tool", it.tool).put("args", it.argsSummary).put("status", it.status.name).put("summary", it.summary) }))
                }))
        }

        private fun encode(u: TurnUsage) = JSONObject().put("in", u.inputTokens).put("out", u.outputTokens).put("guess", u.estimated).put("cost", u.costMinor)

        private fun decodeLog(o: JSONObject, changes: ChangeSet): AgentRunLog {
            val steps = o.getJSONArray("steps").objects().map { s ->
                AgentStep(
                    s.getInt("number"),
                    s.getJSONArray("calls").objects().map { StepCall(it.getString("tool"), it.getString("args"), CallStatus.valueOf(it.getString("status")), it.getString("summary")) },
                    s.optJSONObject("usage")?.let { TurnUsage(it.getLong("in"), it.getLong("out"), it.getBoolean("guess"), if (it.has("cost") && !it.isNull("cost")) it.getLong("cost") else null) },
                    s.text("note"),
                )
            }
            return AgentRunLog(
                EngineBadge(o.getString("engine"), o.getBoolean("cloud")), o.getString("objective"), o.getJSONArray("notes").strings(),
                SessionOutcome(
                    StopReason.valueOf(o.getString("stop")), o.getString("detail"), steps, changes, o.text("summary"), o.getJSONArray("read").strings(),
                    steps.fold(RunTotals()) { t, s -> t.plus(s.usage) },
                ),
            )
        }

        private fun JSONObject.text(name: String): String? = if (has(name) && !isNull(name)) getString(name) else null
        private fun JSONArray.strings(): List<String> = (0 until length()).map(::getString)
        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)
    }
}
