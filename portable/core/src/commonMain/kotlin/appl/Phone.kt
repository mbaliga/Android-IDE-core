// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.phone

import dev.fonebrew.domain.docs.DocumentReader
import dev.fonebrew.domain.docs.PdfPages
import dev.fonebrew.domain.docs.PicturePages
import java.io.File

/** What the shared app layer asks of the phone it runs on. iosMain fills these in; tests use plain stand-ins. */
object Phone {
    var secrets: Secrets = InMemorySecrets()
    var pictures: Pictures = Pictures { _, _ -> null }
        set(p) { field = p; android.graphics.Bitmap.shrink = { p.shrink(it, 2048) } }
    var llama: LlamaPort? = null
    var awake: Awake = Awake { _, _ -> }
    var device: () -> DeviceFacts = { DeviceFacts(4_000_000_000, 2_000_000_000, "arm64") }
    var video: VideoPort? = null
    var ears: FileEars? = null
    var signer: SignPort? = null
    /** Asks the phone to look in on "git" or "tidy" work from time to time while the app is closed, or to stop. */
    var quietWork: (what: String, on: Boolean) -> Unit = { _, _ -> }
    /** When the next loop that runs by itself is due, or null. The phone is asked to look in from then on. */
    var nextLoop: (at: Long?) -> Unit = { }
    /** Lists a model that only repeats what it is told, for tests and pictures of the app. Never on in a build people get. */
    var standInModel = false
    var pdf: PdfPages? = null
    var photo: PicturePages? = null
    fun documentReader() = DocumentReader(pdf, photo)
}

class DeviceFacts(val ram: Long, val free: Long, val abi: String)

/** Keys are kept by the phone's own key store. What the app writes down is only the name of the place. */
interface Secrets {
    fun keep(text: String): String
    fun open(name: String): String?
    fun forget(name: String)
    fun names(): List<String>
}
class InMemorySecrets : Secrets {
    private val m = HashMap<String, String>(); private var n = 0
    override fun keep(text: String) = "kept:${n++}".also { m[it] = text }
    override fun open(name: String) = m[name]
    override fun forget(name: String) { m.remove(name) }
    override fun names() = m.keys.toList()
}

/** A picture made no larger than [edge] on its long side, as a JPEG; null when it isn't a picture. */
fun interface Pictures { fun shrink(bytes: ByteArray, edge: Int): ByteArray? }

/** Holds the phone awake, as far as it lets an app, while [what] is going on. */
fun interface Awake { fun hold(on: Boolean, what: String) }

/** llama.cpp. Every call but [stop] and [count] comes from one thread at a time. */
interface LlamaPort {
    fun load(path: String, context: Int): Long
    fun free(handle: Long)
    fun stop(handle: Long)
    fun count(handle: Long, text: String): Int
    /** Blocks until the reply is over. Returns what went wrong, or null. */
    fun generate(handle: Long, roles: List<String>, contents: List<String>, settings: LlamaSettings, onPiece: (String, Float, Float) -> Unit): String?
    fun embed(handle: Long, text: String): FloatArray?
}
class LlamaSettings(val temperature: Float, val topP: Float, val topK: Int, val minP: Float, val repeatPenalty: Float, val maxTokens: Int, val loadPath: String?, val savePath: String?, val grammar: String?)

class VideoSeen(val pictures: List<ByteArray>, val times: List<Long>, val durationMs: Long, val hasSound: Boolean)
interface VideoPort { suspend fun read(file: File): VideoSeen }
interface FileEars { fun whyNot(): String?; suspend fun words(file: File): String? }

/** Ed25519, for signing loops. */
interface SignPort { fun publicKey(seed: ByteArray): ByteArray; fun sign(seed: ByteArray, message: ByteArray): ByteArray; fun holds(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean }
