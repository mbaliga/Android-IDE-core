// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.video

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Base64

/**
 * A company that makes videos through a public API with the person's own key. Each is a watched object:
 * picked for one video at a time, never a default. Addresses, fields and prices were read from each
 * one's own documentation on 22 Dec 2026 (docs/design/reach-completion.md names the pages).
 */
enum class VideoProviderKind(
    val label: String,
    val baseUrl: String,
    /** The model name goes in the request; the person sees [label]. */
    val model: String,
    val seconds: List<Int>,
    /** Lengths it can make when it starts from a picture. */
    val secondsFromPicture: List<Int>,
    val maxPrompt: Int,
    val keyPage: String,
) {
    RUNWAY("Runway", "https://api.dev.runwayml.com", "gen4.5", listOf(4, 6, 8, 10), listOf(4, 6, 8, 10), 1_000, "dev.runwayml.com"),
    LUMA("Luma", "https://agents.lumalabs.ai", "ray-3.2", listOf(5, 10), listOf(5), 6_000, "lumalabs.ai/api"),
    GOOGLE("Google", "https://generativelanguage.googleapis.com", "gemini-omni-1.2-flash", listOf(4, 6, 8, 10), listOf(4, 6, 8, 10), 4_000, "aistudio.google.com"),
    ;

    fun lengths(fromPicture: Boolean) = if (fromPicture) secondsFromPicture else seconds
}

/** One video as asked for. */
class VideoAsk(val prompt: String, val seconds: Int, val tall: Boolean = false, val picture: Picture? = null) {
    class Picture(val mime: String, val bytes: ByteArray)

    /** Why [kind] can't make this one, or null. Said before anything is sent. */
    fun problem(kind: VideoProviderKind): String? = when {
        prompt.isBlank() -> "Say what should happen in the video."
        prompt.length > kind.maxPrompt -> "${kind.label} takes at most ${kind.maxPrompt} characters. This has ${prompt.length}."
        seconds !in kind.lengths(picture != null) -> "${kind.label} can't make $seconds seconds" + (if (picture != null) " from a picture." else ".")
        else -> null
    }
}

/** What the provider's own price page says one video costs, on the day it was read. */
object VideoPrice {
    const val READ_ON = "22 Dec 2026"

    fun of(kind: VideoProviderKind, seconds: Int): String = when (kind) {
        VideoProviderKind.RUNWAY -> dollars(12 * seconds)
        // Listed at 720p for the shape and lengths offered here.
        VideoProviderKind.GOOGLE -> dollars(7 * seconds)
        // Luma sells credits and doesn't publish what one costs.
        VideoProviderKind.LUMA -> if (seconds > 5) "300 Luma credits" else "100 Luma credits"
    }

    private fun dollars(cents: Int) = "about $" + "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
}

/** A request as plain data. Its string form never shows a header, because one holds the key. */
class VideoHttp(val method: String, val url: String, val headers: Map<String, String>, val body: String?) {
    override fun toString() = "VideoHttp($method $url)"
}

/** Where things stand at the provider. */
sealed interface VideoStep {
    /** It is being made. Ask again with [remoteId]. [progress] is 0 to 1 when the provider says. */
    data class Waiting(val remoteId: String, val progress: Float? = null) : VideoStep
    data class Ready(val file: VideoFile) : VideoStep
    data class Failed(val reason: String) : VideoStep
}

sealed interface VideoFile {
    /** [withKey]: only for the provider's own address, never for a file server it points to. */
    data class At(val url: String, val withKey: Boolean) : VideoFile
    class Here(val bytes: ByteArray) : VideoFile
}

/**
 * The three providers' requests and answers. Pure: no network, no Android. The key is passed in and
 * only ever put in a header.
 */
object VideoApi {

    fun create(kind: VideoProviderKind, key: String, ask: VideoAsk, base: String = kind.baseUrl): VideoHttp {
        ask.problem(kind)?.let { throw IllegalArgumentException(it) }
        val prompt = ask.prompt.trim()
        val b64 = ask.picture?.let { Base64.getEncoder().encodeToString(it.bytes) }
        return when (kind) {
            VideoProviderKind.RUNWAY -> {
                val body = JSONObject().put("model", kind.model).put("promptText", prompt)
                    .put("ratio", if (ask.tall) "720:1280" else "1280:720").put("duration", ask.seconds)
                if (b64 != null) body.put("promptImage", "data:${ask.picture.mime};base64,$b64")
                post(kind, key, "$base/v1/" + if (b64 != null) "image_to_video" else "text_to_video", body)
            }
            VideoProviderKind.LUMA -> {
                val video = JSONObject().put("resolution", "720p").put("duration", "${ask.seconds}s")
                if (b64 != null) video.put("start_frame", JSONObject().put("data", b64).put("media_type", ask.picture.mime))
                post(
                    kind, key, "$base/v1/generations",
                    JSONObject().put("model", kind.model).put("type", "video").put("prompt", prompt)
                        .put("aspect_ratio", if (ask.tall) "9:16" else "16:9").put("video", video),
                )
            }
            VideoProviderKind.GOOGLE -> {
                val input: Any = if (b64 == null) prompt else JSONArray()
                    .put(JSONObject().put("type", "image").put("data", b64).put("mime_type", ask.picture.mime))
                    .put(JSONObject().put("type", "text").put("text", prompt))
                post(
                    kind, key, "$base/v1beta/interactions",
                    JSONObject().put("model", kind.model).put("input", input).put(
                        "response_format",
                        JSONObject().put("type", "video").put("delivery", "uri").put("duration", "${ask.seconds}s")
                            .put("aspect_ratio", if (ask.tall) "9:16" else "16:9").put("resolution", "720p"),
                    ),
                )
            }
        }
    }

    fun check(kind: VideoProviderKind, key: String, remoteId: String, base: String = kind.baseUrl): VideoHttp {
        require(ID.matches(remoteId)) { "${kind.label} gave an id that can't be used." }
        return VideoHttp(
            "GET",
            when (kind) {
                VideoProviderKind.RUNWAY -> "$base/v1/tasks/$remoteId"
                VideoProviderKind.LUMA -> "$base/v1/generations/$remoteId"
                VideoProviderKind.GOOGLE -> "$base/v1beta/files/$remoteId"
            },
            headers(kind, key), null,
        )
    }

    /** Asks the provider to stop, where it documents a way to. */
    fun stop(kind: VideoProviderKind, key: String, remoteId: String, base: String = kind.baseUrl): VideoHttp? =
        if (kind == VideoProviderKind.RUNWAY && ID.matches(remoteId)) VideoHttp("DELETE", "$base/v1/tasks/$remoteId", headers(kind, key), null) else null

    /** Reads either answer: the one to [create] and the ones to [check]. */
    fun read(kind: VideoProviderKind, body: String, remoteId: String? = null, base: String = kind.baseUrl): VideoStep {
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return VideoStep.Failed("${kind.label} gave an answer that can't be read.")
        return when (kind) {
            VideoProviderKind.RUNWAY -> when (o.text("status")) {
                "SUCCEEDED" -> o.optJSONArray("output")?.optString(0).orEmpty().asFile(kind)
                "FAILED" -> VideoStep.Failed(o.text("failure") ?: "Runway couldn't make it.")
                "CANCELLED" -> VideoStep.Failed("It was stopped at Runway.")
                else -> waiting(kind, o.text("id") ?: remoteId, if (o.has("progress")) o.optDouble("progress").toFloat() else null)
            }
            VideoProviderKind.LUMA -> when (o.text("state")) {
                "completed" -> {
                    val out = o.optJSONArray("output")
                    val url = (0 until (out?.length() ?: 0)).mapNotNull { out!!.optJSONObject(it) }.firstOrNull { it.optString("type") == "video" }?.optString("url")
                    url.orEmpty().asFile(kind)
                }
                "failed" -> VideoStep.Failed(
                    if (o.text("failure_code") == "content_moderated") "Luma won't make this one. Try saying it another way."
                    else o.text("failure_reason") ?: "Luma couldn't make it.",
                )
                else -> waiting(kind, o.text("id") ?: remoteId, null)
            }
            VideoProviderKind.GOOGLE -> google(o, remoteId, base)
        }
    }

    private fun google(o: JSONObject, remoteId: String?, base: String): VideoStep {
        val kind = VideoProviderKind.GOOGLE
        if (remoteId != null) return when (o.text("state")) {
            "ACTIVE" -> VideoStep.Ready(VideoFile.At("$base/v1beta/files/$remoteId:download?alt=media", withKey = true))
            "FAILED" -> VideoStep.Failed(o.optJSONObject("error")?.text("message") ?: "Google couldn't make it.")
            else -> VideoStep.Waiting(remoteId)
        }
        val steps = o.optJSONArray("steps")
        var said: String? = null
        for (i in 0 until (steps?.length() ?: 0)) {
            val s = steps!!.optJSONObject(i)?.takeIf { it.optString("type") == "model_output" } ?: continue
            val content = s.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val c = content.optJSONObject(j) ?: continue
                if (c.optString("type") == "text") said = c.text("text")
                if (c.optString("type") != "video") continue
                c.text("data")?.let { d -> runCatching { Base64.getDecoder().decode(d) }.getOrNull()?.let { return VideoStep.Ready(VideoFile.Here(it)) } }
                val id = c.text("uri")?.substringAfter("/files/", "")?.substringBefore(':')?.substringBefore('?')
                return waiting(kind, id, null)
            }
        }
        // It answered with words instead: usually why it won't.
        return VideoStep.Failed(said?.take(300) ?: "Google gave no video back.")
    }

    /** A failed request in the provider's own words where it gives any. Never holds the key. */
    fun refusal(kind: VideoProviderKind, code: Int, body: String): String {
        val o = runCatching { JSONObject(body) }.getOrNull()
        val said = o?.let { it.text("detail") ?: it.optJSONObject("error")?.text("message") ?: it.text("error") ?: it.text("message") }?.take(200)
        return when (code) {
            401, 403 -> "${kind.label} didn't accept your key." + (said?.let { " It said: $it" } ?: "")
            402 -> "Your ${kind.label} account has no credit left."
            429 -> "${kind.label} says that is too many at once. Try again in a little while."
            in 500..599 -> "${kind.label} has a problem of its own right now. Try again later."
            else -> "${kind.label} didn't take it." + (said?.let { " It said: $it" } ?: " ($code)")
        }
    }

    fun headers(kind: VideoProviderKind, key: String): Map<String, String> = when (kind) {
        VideoProviderKind.RUNWAY -> mapOf("Authorization" to "Bearer $key", "X-Runway-Version" to "2024-11-06", "Accept" to "application/json")
        VideoProviderKind.LUMA -> mapOf("Authorization" to "Bearer $key", "Accept" to "application/json")
        VideoProviderKind.GOOGLE -> mapOf("x-goog-api-key" to key, "Accept" to "application/json")
    }

    private fun post(kind: VideoProviderKind, key: String, url: String, body: JSONObject) =
        VideoHttp("POST", url, headers(kind, key) + ("Content-Type" to "application/json"), body.toString())

    private fun waiting(kind: VideoProviderKind, id: String?, progress: Float?): VideoStep =
        if (id == null || !ID.matches(id)) VideoStep.Failed("${kind.label} didn't say which video it is making.") else VideoStep.Waiting(id, progress?.takeIf { it in 0f..1f })

    private fun String.asFile(kind: VideoProviderKind): VideoStep =
        fileProblem(this)?.let { VideoStep.Failed("${kind.label} gave no file that can be fetched safely. $it") } ?: VideoStep.Ready(VideoFile.At(this, withKey = false))

    /**
     * Why a finished file's address won't be fetched, or null. Providers hand out files from storage
     * hosts of their own choosing, so the host isn't a fixed list; it has to be a public https address,
     * the key is never sent to it, and what comes back has to be a video ([looksLikeVideo]).
     */
    fun fileProblem(url: String): String? {
        val u = runCatching { URI(url) }.getOrNull() ?: return "The address isn't one."
        val host = u.host?.lowercase() ?: return "The address names no server."
        return when {
            !u.scheme.equals("https", ignoreCase = true) -> "The address isn't encrypted."
            u.rawUserInfo != null -> "The address holds a sign-in."
            host == "localhost" || host.endsWith(".local") || host.endsWith(".internal") || '.' !in host -> "The address is on a private network."
            host.startsWith("[") || host.all { it.isDigit() || it == '.' } -> "The address is a bare number."
            else -> null
        }
    }

    /** MP4 and its kin say `ftyp` at byte 4; WebM starts with EBML's four bytes. */
    fun looksLikeVideo(head: ByteArray): Boolean =
        (head.size >= 12 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp") ||
            (head.size >= 4 && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte())

    private fun JSONObject.text(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }

    private val ID = Regex("[A-Za-z0-9_-]{1,128}")
}
