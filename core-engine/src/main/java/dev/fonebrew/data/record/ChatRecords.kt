package dev.fonebrew.data.record

import dev.fonebrew.data.LedgerStore
import dev.fonebrew.data.MessageTreeRepository
import dev.fonebrew.data.ReceiptStore
import dev.fonebrew.data.ThreadMarkerStore
import dev.fonebrew.domain.contracts.EnvelopeCodec
import dev.fonebrew.domain.curation.CompactionReceiptCodec
import dev.fonebrew.domain.record.ChatFromRun
import dev.fonebrew.domain.record.ChatRunRecord
import dev.fonebrew.domain.record.ModelIdentity
import dev.fonebrew.domain.record.RunKind
import dev.fonebrew.domain.record.RunStart
import dev.fonebrew.domain.record.Words
import dev.fonebrew.domain.thread.ThreadMarkerKind
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.UUID

/** Between chats and runs, both ways: a chat written down as a run, and a run carried on as a chat. */
class ChatRecords(
    private val tree: MessageTreeRepository,
    private val ledger: LedgerStore,
    private val receipts: ReceiptStore,
    private val markers: ThreadMarkerStore,
    private val runs: RunRecords,
    private val identify: (modelId: String?) -> ModelIdentity,
    private val currency: () -> String?,
    private val appVersion: String?,
) {
    /** Writes down the chat that starts at [rootId], along its newest branch. The id of the run it became. */
    suspend fun write(rootId: String, title: String): String? {
        val t = tree.tree()
        val path = t.pathToRoot(t.descendToLeaf(rootId) ?: return null)
        val onPath = path.map { it.id }.toSet()
        val tidied = markers.forRoot(rootId)
            .filter { it.kind == ThreadMarkerKind.COMPACTION_RUN && it.anchorMsgId in onPath }.sortedBy { it.at }
            .mapNotNull { m ->
                val id = m.payloadJson?.let { runCatching { JSONObject(it).optString("receiptObjectId") }.getOrNull() }.orEmpty()
                val row = receipts.forObjectId(id).first().lastOrNull() ?: return@mapNotNull null
                runCatching { ChatRunRecord.Tidied(m.anchorMsgId!!, EnvelopeCodec.decode(row.second, CompactionReceiptCodec::decodeReceipt).payload) }.getOrNull()
            }
        val spent = ledger.entries().first().filter { it.nodeId in onPath }.associateBy { it.nodeId }
        val record = runs.begin(
            RunStart(
                id = UUID.randomUUID().toString(), kind = if (path.any { "agent" in it.metadata }) RunKind.COUNCIL else RunKind.CHAT, title = "Chat",
                objective = Words.of(title), app = "Fonebrew", appVersion = appVersion, startedAt = path.firstOrNull()?.createdAt ?: System.currentTimeMillis(),
            ),
        )
        ChatRunRecord.events(path, spent, tidied, identify, currency()).forEach(record::record)
        runs.settle()
        return record.id
    }

    /** Makes a chat of a run, and gives back where it starts. Null when the run holds no words to go on from. */
    suspend fun carryOn(runId: String): String? {
        val nodes = ChatFromRun.messages(runs.open(runId) ?: return null, System.currentTimeMillis()) { UUID.randomUUID().toString() }
        if (nodes.isEmpty()) return null
        tree.insertAll(nodes)
        return nodes.first().id
    }
}
