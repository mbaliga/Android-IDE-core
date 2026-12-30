package dev.fonebrew.domain.builds

import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

data class CiRunRecord(
    val hostId: String,
    val repository: String,
    val requestId: String,
    val targetId: String,
    val handleId: String,
    val reconnectToken: String,
    val workflowId: Long,
    val ref: String,
    val sourceSha: String,
    val dispatchHeadSha: String,
    val actorId: Long,
    val nonce: String,
    val queuedAt: Instant,
    val dispatchedAt: Instant,
    val grantId: String,
    val runId: Long? = null,
    val cancelAccepted: Boolean = false,
    /** Set for a workflow that takes no inputs of ours: its run can't carry our mark, so it is the first one newer than this. */
    val after: Long? = null,
) {
    fun matches(run: WorkflowRun): Boolean =
        run.id > 0 && (runId == null || run.id == runId) &&
            run.workflowId == workflowId && run.repo.equals(repository, ignoreCase = true) &&
            run.actorId == actorId && run.event == "workflow_dispatch" && run.attempt == 1 &&
            run.headBranch == ref && run.headSha.equals(dispatchHeadSha, ignoreCase = true) &&
            (if (after == null) run.workflowName == "Fonebrew $nonce $sourceSha" else run.id > after)
}

interface CiRunJournal {
    fun find(token: String): CiRunRecord?
    fun save(record: CiRunRecord)

    /** Every saved run, newest dispatch first. Default empty so a minimal journal need not implement it. */
    fun records(): List<CiRunRecord> = emptyList()
}

class MemoryCiRunJournal : CiRunJournal {
    private val records = ConcurrentHashMap<String, CiRunRecord>()

    override fun find(token: String): CiRunRecord? = records[token]

    override fun save(record: CiRunRecord) {
        records[record.reconnectToken] = record
    }

    override fun records(): List<CiRunRecord> = records.values.sortedByDescending { it.dispatchedAt }
}

/** Journal for app-private storage. Authentication stays in the host credential store. */
class FileCiRunJournal(private val directory: File) : CiRunJournal {
    override fun find(token: String): CiRunRecord? {
        if (!TOKEN.matches(token)) return null
        val path = File(directory, "$token.json")
        if (!path.isFile || path.length() !in 1..MAX_BYTES) return null
        return runCatching {
            val json = JSONObject(path.readText())
            require(json.getInt("version") == 1)
            CiRunRecord(
                hostId = json.getString("hostId"), repository = json.getString("repository"),
                requestId = json.getString("requestId"), targetId = json.getString("targetId"),
                handleId = json.getString("handleId"), reconnectToken = token,
                workflowId = json.getLong("workflowId"), ref = json.getString("ref"),
                sourceSha = json.getString("sourceSha"), dispatchHeadSha = json.getString("dispatchHeadSha"),
                actorId = json.getLong("actorId"), nonce = json.getString("nonce"),
                queuedAt = Instant.parse(json.getString("queuedAt")),
                dispatchedAt = Instant.parse(json.getString("dispatchedAt")), grantId = json.getString("grantId"),
                runId = json.optLong("runId").takeIf { it > 0 }, cancelAccepted = json.optBoolean("cancelAccepted"),
                after = if (json.has("after")) json.getLong("after") else null,
            )
        }.getOrNull()
    }

    override fun records(): List<CiRunRecord> =
        (directory.listFiles { f -> f.isFile && f.name.endsWith(".json") }.orEmpty())
            .mapNotNull { find(it.name.removeSuffix(".json")) }
            .sortedByDescending { it.dispatchedAt }

    override fun save(record: CiRunRecord) {
        require(TOKEN.matches(record.reconnectToken))
        val content = JSONObject().apply {
            put("version", 1)
            put("hostId", record.hostId)
            put("repository", record.repository)
            put("requestId", record.requestId)
            put("targetId", record.targetId)
            put("handleId", record.handleId)
            put("workflowId", record.workflowId)
            put("ref", record.ref)
            put("sourceSha", record.sourceSha)
            put("dispatchHeadSha", record.dispatchHeadSha)
            put("actorId", record.actorId)
            put("nonce", record.nonce)
            put("queuedAt", record.queuedAt.toString())
            put("dispatchedAt", record.dispatchedAt.toString())
            put("grantId", record.grantId)
            put("runId", record.runId)
            put("cancelAccepted", record.cancelAccepted)
            record.after?.let { put("after", it) }
        }.toString().encodeToByteArray()
        require(content.size <= MAX_BYTES)
        directory.mkdirs()
        val temp = Files.createTempFile(directory.toPath(), "pending-", ".tmp").toFile()
        try {
            temp.outputStream().use {
                it.write(content)
                it.fd.sync()
            }
            Files.move(temp.toPath(), File(directory, "${record.reconnectToken}.json").toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private companion object {
        const val MAX_BYTES = 16_384L
        val TOKEN = Regex("ci_[a-f0-9]{32}")
    }
}
