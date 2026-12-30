package dev.fonebrew.data.project

import dev.fonebrew.domain.project.RunChanges
import dev.fonebrew.domain.project.WorkOrders
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The agent's last run on a project, kept on disk from its first moment until the person has put it away.
 * It holds what is needed to look at the changes, put them back, or go on, after the app was closed.
 */
data class LastRun(
    val projectId: String,
    val objective: String,
    val modelId: String,
    val onDevice: Boolean,
    val orders: WorkOrders,
    val maxSteps: Int,
    val maxSpendMinor: Long?,
    val askJudge: Boolean,
    val branch: String?,
    val changes: RunChanges,
    /** Null while the run is going, so one found on disk like that was cut off. */
    val ended: Ended? = null,
    /** The branch the run's own one was made from. */
    val home: String? = null,
) {
    data class Ended(val words: String, val stop: String?, val summary: String?, val recordId: String?)
}

class LastRunFile(private val file: File) {
    @Synchronized
    fun write(r: LastRun) {
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".new")
        temp.writeText(encode(r))
        if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
    }

    /** Null when there is none, or when it can't be read. */
    @Synchronized
    fun read(saved: (RunChanges) -> Unit = {}): LastRun? = runCatching { decode(file.readText(), saved) }.getOrNull()

    @Synchronized
    fun clear() { file.delete() }

    companion object {
        fun encode(r: LastRun): String = JSONObject()
            .put("project", r.projectId).put("objective", r.objective).put("model", r.modelId).put("onDevice", r.onDevice)
            .put("orders", with(r.orders) {
                JSONObject().put("edits", editsAllowed).put("test", testCommand).put("target", testTarget).put("tests", testsAllowed).put("commits", commitsAllowed).put("wait", waitSeconds)
            })
            .put("steps", r.maxSteps).put("spend", r.maxSpendMinor).put("judge", r.askJudge).put("branch", r.branch).put("home", r.home)
            .put("files", JSONArray().also { a ->
                r.changes.asFound.forEach { (p, was) -> a.put(JSONObject().put("path", p).put("was", was).put("now", r.changes.now[p])) }
            })
            .put("uncommitted", JSONArray(r.changes.uncommitted.toList())).put("commits", JSONArray(r.changes.commits)).put("passed", r.changes.lastTestPassed)
            .put("pulled", r.changes.pulled).put("unseen", JSONArray(r.changes.unseen.toList()))
            .also { o -> r.ended?.let { e -> o.put("ended", JSONObject().put("words", e.words).put("stop", e.stop).put("summary", e.summary).put("record", e.recordId)) } }
            .toString()

        fun decode(json: String, saved: (RunChanges) -> Unit = {}): LastRun {
            val o = JSONObject(json)
            val files = o.getJSONArray("files").let { a -> (0 until a.length()).map(a::getJSONObject) }
            val w = o.getJSONObject("orders")
            return LastRun(
                o.getString("project"), o.getString("objective"), o.getString("model"), o.getBoolean("onDevice"),
                WorkOrders(w.getBoolean("edits"), w.text("test"), w.getString("target"), w.getBoolean("tests"), w.getBoolean("commits"), w.getInt("wait")),
                o.getInt("steps"), if (o.has("spend") && !o.isNull("spend")) o.getLong("spend") else null, o.getBoolean("judge"), o.text("branch"),
                RunChanges(
                    files.associate { it.getString("path") to it.text("was") }, files.associate { it.getString("path") to it.text("now") },
                    o.getJSONArray("uncommitted").strings(), o.getJSONArray("commits").strings(),
                    if (o.has("passed") && !o.isNull("passed")) o.getBoolean("passed") else null, o.optJSONArray("unseen")?.strings().orEmpty(), o.optBoolean("pulled"), saved,
                ),
                o.optJSONObject("ended")?.let { LastRun.Ended(it.getString("words"), it.text("stop"), it.text("summary"), it.text("record")) },
                o.text("home"),
            )
        }

        private fun JSONObject.text(name: String): String? = if (has(name) && !isNull(name)) getString(name) else null
        private fun JSONArray.strings(): List<String> = (0 until length()).map(::getString)
    }
}
