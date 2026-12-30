// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.execution

import dev.fonebrew.domain.execution.AwayRun
import dev.fonebrew.domain.execution.AwayRuns
import dev.fonebrew.domain.runtime.termux.WorkspaceMirror
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One small file per run in [dir]. One that can't be read is as good as gone: its files stay in Termux for a day. */
class FileAwayRuns(private val dir: File) : AwayRuns {
    private fun file(handleId: String): File {
        require(Regex("[A-Za-z0-9_-]{1,80}").matches(handleId)) { "bad handle id" }
        return File(dir, "$handleId.json")
    }

    @Synchronized override fun put(run: AwayRun) {
        dir.mkdirs()
        val m = run.mirrored
        val files = JSONObject().also { o -> m.files.forEach { (path, r) -> o.put(path, JSONArray().put(r.sha256).put(r.size).put(if (r.executable) 1 else 0)) } }
        val o = JSONObject().put("v", 1).put("handle", run.handleId).put("token", run.token).put("project", run.projectId).put("command", run.command).put("startedAt", run.startedAtMs)
            .put("run", m.runId).put("dir", m.scratchDir).put("bytes", m.totalBytes).put("brought", JSONArray(m.brought.toList())).put("files", files)
        val f = file(run.handleId); val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    @Synchronized override fun remove(handleId: String) { runCatching { file(handleId).delete() } }

    @Synchronized override fun all(): List<AwayRun> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f -> runCatching { read(JSONObject(f.readText())) }.getOrNull() }

    private fun read(o: JSONObject): AwayRun? {
        if (o.optInt("v") != 1) return null
        val files = o.getJSONObject("files"); val brought = o.getJSONArray("brought")
        return AwayRun(
            o.getString("handle"), o.getString("token"), o.getString("project"), o.getString("command"), o.getLong("startedAt"),
            WorkspaceMirror.Mirrored(
                o.getString("run"), o.getString("dir"),
                files.keys().asSequence().associateWith { p -> files.getJSONArray(p).let { WorkspaceMirror.FileRecord(it.getString(0), it.getLong(1), it.getInt(2) == 1) } },
                emptyList(), o.getLong("bytes"), (0 until brought.length()).mapTo(HashSet()) { brought.getString(it) },
            ),
        )
    }
}
