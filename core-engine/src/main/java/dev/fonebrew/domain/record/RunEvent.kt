package dev.fonebrew.domain.record

import java.security.MessageDigest

/** What kind of work a record is of. */
enum class RunKind(val wire: String, val label: String) {
    AGENT("agent", "Agent"),
    LOOP("loop", "Loop"),
    CHAT("chat", "Chat"),
    COUNCIL("council", "Council"),
}

/** Where a model answered: on the device that ran the work (this phone, for Fonebrew), or somewhere else. */
enum class Place(val wire: String) { DEVICE("device"), CLOUD("cloud"), UNKNOWN("unknown") }

/** Where a token count comes from. Never a guess dressed up as a measurement. */
enum class TokenSource(val wire: String) {
    /** The provider said so. */
    REPORTED("reported"),
    /** Counted with the tokenizer of the model that ran. */
    COUNTED("counted"),
    /** An approximation: another tokenizer, or a rule of thumb. */
    ESTIMATED("estimated"),
    UNKNOWN("unknown"),
}

/** Where a cost comes from. */
enum class CostSource(val wire: String) {
    /** Ran on the phone, so nobody charged anything for it. */
    ON_DEVICE("on_device"),
    /** Tokens times the person's own price list. Not an invoice. */
    PRICE_LIST("price_list"),
    REPORTED("reported"),
    UNKNOWN("unknown"),
}

/** [minor] is in the smallest unit of [currency] (cents, paise); null when unknown. */
data class Cost(val source: CostSource, val minor: Long? = null, val currency: String? = null) {
    companion object {
        val FREE = Cost(CostSource.ON_DEVICE, 0)
        val UNKNOWN = Cost(CostSource.UNKNOWN)
    }
}

/** What became of something that could have gone to the model. */
enum class Fate(val wire: String) {
    INCLUDED("included"), SHORTENED("shortened"), SUMMARISED("summarised"), LEFT_OUT("left_out"),
}

enum class ApprovalDecision(val wire: String) {
    ALLOWED_ONCE("allowed_once"), ALLOWED_FOR_RUN("allowed_for_run"), REFUSED("refused"),
}

enum class ToolStatus(val wire: String) { OK("ok"), ERROR("error"), REFUSED("refused"), UNKNOWN("unknown") }

/** [PROPOSED] changes were never written: they wait for a person. */
enum class FileAct(val wire: String) {
    READ("read"), PROPOSED("proposed"), CREATED("created"), MODIFIED("modified"), DELETED("deleted"),
}

enum class CheckResult(val wire: String) { OK("ok"), WARNING("warning"), STOPPED("stopped"), NOT_RUN("not_run") }

/**
 * Anything someone wrote, a model produced or a file held. The size and the hash always go in a record;
 * the text itself is what a person can leave out when they share it.
 */
data class Words(val text: String?, val bytes: Long, val sha256: String, val cut: Boolean = false) {
    companion object {
        /** Longer text is kept up to here; its size and hash are still of the whole. */
        const val MAX_CHARS = 64 * 1024

        fun of(text: String, max: Int = MAX_CHARS): Words {
            val whole = text.toByteArray(Charsets.UTF_8)
            // Never through the middle of a surrogate pair.
            val end = if (text.length > max && Character.isHighSurrogate(text[max - 1])) max - 1 else max
            return Words(if (text.length > max) text.take(end) else text, whole.size.toLong(), Sha.hex(whole), text.length > max)
        }
    }
}

object Sha {
    fun hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    fun hex(text: String): String = hex(text.toByteArray(Charsets.UTF_8))
}

/** One thing that happened in a run. [at] null means now. */
sealed interface RunEvent {
    val at: Long?

    companion object {
        /** The name a message goes by when the person at the keyboard wrote it. */
        const val FROM_PERSON = "from the person"
        /** The role of another model that one asked for help. Its words were never said to the person. */
        const val HELPER = "A helper"
    }

    /** One answer from a model. */
    data class ModelTurn(
        val step: Int? = null,
        /** The part this answer played: a loop step's name, a council voice. */
        val role: String? = null,
        val model: String? = null,
        /** As OpenTelemetry names providers where it has a name for one; null on the phone. */
        val provider: String? = null,
        val place: Place = Place.UNKNOWN,
        val host: String? = null,
        val inputTokens: Long? = null,
        val outputTokens: Long? = null,
        val cachedInputTokens: Long? = null,
        val tokens: TokenSource = TokenSource.UNKNOWN,
        val cost: Cost = Cost.UNKNOWN,
        val durationMs: Long? = null,
        val output: Words? = null,
        val note: String? = null,
        override val at: Long? = null,
    ) : RunEvent

    /** One piece of what a model was given, or was kept from it. */
    data class ContextPart(
        val step: Int? = null,
        /** instructions, objective, file, document, message, tool_result, summary, history */
        val part: String,
        val name: String? = null,
        val fate: Fate = Fate.INCLUDED,
        val bytesBefore: Long? = null,
        val bytesAfter: Long? = null,
        val tokensBefore: Long? = null,
        val tokensAfter: Long? = null,
        val why: String? = null,
        val text: Words? = null,
        override val at: Long? = null,
    ) : RunEvent

    data class ToolUse(
        val step: Int? = null,
        val name: String,
        val callId: String? = null,
        val effect: String? = null,
        val arguments: Words? = null,
        val status: ToolStatus = ToolStatus.UNKNOWN,
        val result: Words? = null,
        val exitCode: Int? = null,
        val hosts: List<String> = emptyList(),
        val shortened: Boolean = false,
        val durationMs: Long? = null,
        override val at: Long? = null,
    ) : RunEvent

    /** Someone was asked, or had already said, and this is the answer. */
    data class Approval(
        val tool: String,
        val effect: String? = null,
        val argsSummary: String? = null,
        val decision: ApprovalDecision,
        /** person, or the name of the rule that answered for them. */
        val by: String = PERSON,
        val step: Int? = null,
        override val at: Long? = null,
    ) : RunEvent {
        companion object { const val PERSON = "person" }
    }

    data class FileTouch(
        val path: String,
        val act: FileAct,
        val beforeSha256: String? = null,
        val afterSha256: String? = null,
        val diff: Words? = null,
        val step: Int? = null,
        override val at: Long? = null,
    ) : RunEvent

    data class CommitMade(
        val id: String,
        val branch: String? = null,
        val message: Words? = null,
        override val at: Long? = null,
    ) : RunEvent

    /** Something other than the person picked: a branch of a loop, a model for a job. */
    data class Choice(
        val what: String,
        val chosen: String?,
        val by: String,
        val options: List<String> = emptyList(),
        val reason: Words? = null,
        val step: Int? = null,
        override val at: Long? = null,
    ) : RunEvent

    /** A check made on the run itself, such as whether it has strayed from what was asked. */
    data class Check(
        val name: String,
        val result: CheckResult,
        val detail: Words? = null,
        val by: String? = null,
        val step: Int? = null,
        override val at: Long? = null,
    ) : RunEvent

    data class Note(val text: Words, override val at: Long? = null) : RunEvent

    /** How it ended. The totals are added up by whoever writes the record, not by the caller. */
    data class Ended(
        /** finished, stopped, limit, error */
        val reason: String,
        val detail: Words? = null,
        val summary: Words? = null,
        override val at: Long? = null,
    ) : RunEvent
}

/** What a run was when it began. */
data class RunStart(
    val id: String,
    val kind: RunKind,
    val title: String,
    val objective: Words? = null,
    /** The app that did the work, and its version. */
    val app: String,
    val appVersion: String? = null,
    val startedAt: Long,
    val project: String? = null,
    val branch: String? = null,
    val directory: String? = null,
    /** Name to figure, such as max_steps to 12. */
    val limits: Map<String, Long> = emptyMap(),
    /** Set when this was read from another tool's session file. */
    val importedFrom: String? = null,
)

/** Where a run says what it is doing. Never throws: a record that can't be written must not stop the work. */
interface RunRecorder {
    val id: String?
    fun record(event: RunEvent)

    companion object {
        val NONE = object : RunRecorder {
            override val id: String? = null
            override fun record(event: RunEvent) = Unit
        }
    }
}
