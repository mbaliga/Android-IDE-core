package dev.fonebrew.data

import dev.fonebrew.domain.net.Trouble

/**
 * Pure decision logic for resuming interrupted downloads from a `.part` file via
 * HTTP Range requests. The IO lives in [ModelDownloader]; keeping the decisions
 * here makes the resume behaviour JVM-testable.
 */
object DownloadResume {
    /** The fingerprint of the whole file, where the host gives one: a SHA-256 in the header Hugging Face sends with a model. */
    fun fingerprint(headers: List<String?>): String? = headers.firstNotNullOfOrNull { h -> h?.removePrefix("W/")?.trim('"')?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } }


    /** What to ask the server for, given how much of the file we already have. */
    data class Plan(
        val rangeHeader: String?,
        /** Sent as If-Range: the rest is wanted only of the very same file, and otherwise the whole new one. */
        val ifRange: String? = null,
        /** What is here came from another address, so it is no beginning of this file. */
        val startOver: Boolean = false,
    ) {
        val resuming: Boolean get() = rangeHeader != null
    }

    fun plan(partBytes: Long, from: Origin? = null, url: String? = null): Plan = when {
        partBytes <= 0 -> Plan(null)
        from != null && url != null && from.url != url -> Plan(null, startOver = true)
        else -> Plan("bytes=$partBytes-", from?.mark)
    }

    /** Where a `.part` came from, kept beside it: its address, and the mark the server gave that version of the file. */
    data class Origin(val url: String, val mark: String?) {
        fun encode(): String = url + "\n" + mark.orEmpty()

        companion object {
            fun decode(kept: String): Origin? = kept.split('\n').takeIf { it.size == 2 && it[0].isNotEmpty() }?.let { Origin(it[0], it[1].ifEmpty { null }) }

            /** The server's own name for this version. A weak one (W/) doesn't promise the same bytes, and the date stands in for it. */
            fun mark(etag: String?, lastModified: String?): String? =
                etag?.trim()?.takeIf { it.startsWith('"') } ?: lastModified?.trim()?.ifEmpty { null }
        }
    }

    /** True when the server went on with a file that isn't the one [from] was the beginning of. Not every server looks at If-Range. */
    fun changed(httpCode: Int, from: Origin?, etag: String?, lastModified: String?): Boolean {
        if (httpCode != 206 && httpCode != 416) return false
        val before = from?.mark ?: return false
        val now = (if (before.startsWith('"')) etag else lastModified)?.trim()?.ifEmpty { null } ?: return false
        return now != before && !now.startsWith("W/")
    }

    /**
     * How to treat the server's answer.
     *
     * @property startAt byte offset to write from: `partBytes` (append) when the
     *   server honoured the range, 0 (truncate, full restart) when it did not.
     * @property alreadyComplete the `.part` already holds the whole file
     *   (416 with a matching total) — finalize without downloading.
     * @property askAgain what came with this answer is not the file: drop the `.part` and ask
     *   once more for the whole of it.
     * @property error a non-resumable failure; the `.part` is kept for a retry.
     */
    data class Outcome(
        val startAt: Long,
        val alreadyComplete: Boolean = false,
        val askAgain: Boolean = false,
        val error: String? = null,
    )

    fun interpret(httpCode: Int, contentRange: String?, partBytes: Long): Outcome = when {
        httpCode == 206 -> {
            val start = parseRangeStart(contentRange)
            if (start != null && start == partBytes) {
                Outcome(startAt = partBytes)
            } else if (start == 0L || partBytes == 0L) {
                Outcome(startAt = 0)
            } else {
                // Another part of the file than was asked for. Written down as the beginning it would be no file at all.
                Outcome(startAt = 0, askAgain = true)
            }
        }
        httpCode == 200 -> Outcome(startAt = 0) // range ignored; full body follows
        httpCode == 416 -> {
            // Requested range not satisfiable: complete if our .part is exactly the
            // advertised total ("bytes */<total>"), otherwise restart clean.
            val total = parseUnsatisfiedTotal(contentRange)
            if (total != null && total == partBytes) {
                Outcome(startAt = partBytes, alreadyComplete = true)
            } else if (partBytes > 0) {
                // The body of a 416 is an error page, never the file.
                Outcome(startAt = 0, askAgain = true)
            } else {
                Outcome(startAt = 0, error = refused(httpCode))
            }
        }
        else -> Outcome(startAt = 0, error = refused(httpCode))
    }

    /** Why what came can't be the file, or null when it can. [total] is below zero when the server didn't say. */
    fun problem(downloaded: Long, total: Long, contentType: String?): String? = when {
        contentType?.substringBefore(';')?.trim()?.lowercase() == "text/html" -> "That address leads to a web page, not to a file. Look for the file's own link."
        downloaded == 0L -> "The file came back empty. Try again later."
        total >= 0 && downloaded != total -> "The download stopped before its end. Try again and it goes on from there."
        else -> null
    }

    private fun refused(code: Int): String = Trouble.answered("That site", code)

    /** "bytes 1234-9999/10000" → 1234 */
    private fun parseRangeStart(contentRange: String?): Long? =
        contentRange
            ?.removePrefix("bytes ")
            ?.substringBefore('-')
            ?.trim()
            ?.toLongOrNull()

    /** Total from the unsatisfied-range form ("bytes" star slash total) → 10000. */
    private fun parseUnsatisfiedTotal(contentRange: String?): Long? =
        contentRange
            ?.removePrefix("bytes ")
            ?.takeIf { it.startsWith("*/") }
            ?.substringAfter('/')
            ?.trim()
            ?.toLongOrNull()
}
