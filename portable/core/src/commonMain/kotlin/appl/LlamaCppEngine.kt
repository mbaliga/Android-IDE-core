// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.inference

import dev.fonebrew.domain.GeneratedToken
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.phone.LlamaPort
import dev.fonebrew.phone.LlamaSettings
import dev.fonebrew.phone.Phone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Nothing about the phone's processor rules llama.cpp out on iOS. */
sealed interface CpuSupport { val blockReason: String? get() = null; data object Fine : CpuSupport }
object CpuFeatureCheck { fun ofThisDevice(): CpuSupport = CpuSupport.Fine }

/** The app's llama.cpp engine over [LlamaPort]; the rules on one model at a time are [LoadedModelSlot]'s, as on Android. */
class LlamaCppEngine : InferenceEngine {
    private val port: LlamaPort = Phone.llama ?: throw IllegalStateException("llama.cpp isn't in this build")
    private val slot = LoadedModelSlot(object : ModelNative {
        override fun load(modelPath: String, contextSize: Int): Long = port.load(modelPath, contextSize)
        override fun free(handle: Long) = port.free(handle)
        override fun requestStop(handle: Long) = port.stop(handle)
        override fun countTokens(handle: Long, utf8: ByteArray): Int = port.count(handle, utf8.decodeToString())
    })
    override val tokenizerId: String get() = slot.path?.let { "llama.cpp:" + it.substringAfterLast('/') } ?: "llama.cpp:unloaded"
    override val supportsLogprobs: Boolean = true
    override val supportsSamplingParams: Boolean = true
    override val isLoaded: Boolean get() = slot.isLoaded
    override suspend fun loadModel(modelPath: String, contextSize: Int) = withContext(Dispatchers.IO) { slot.load(modelPath, contextSize) }
    override suspend fun unload() = withContext(Dispatchers.IO) { slot.unload() }
    override suspend fun countTokens(text: String): Int = withContext(Dispatchers.Default) { slot.countTokens(text.encodeToByteArray()) }

    override fun generate(messages: List<MessageNode>, params: SamplingParams, sessionLoadPath: String?, sessionSavePath: String?): Flow<GeneratedToken> = callbackFlow {
        slot.withHandle { handle ->
            val work = launch(Dispatchers.IO + NonCancellable) {
                try {
                    val wrong = port.generate(
                        handle, messages.map { it.role.wire }, messages.map { it.content },
                        LlamaSettings(params.temperature, params.topP, params.topK, params.minP, params.repeatPenalty, params.maxTokens, sessionLoadPath, sessionSavePath, params.grammar),
                    ) { text, logprob, entropy -> trySend(GeneratedToken(text, logprob.takeUnless { it.isNaN() }, entropy.takeUnless { it.isNaN() })) }
                    close(wrong?.let { IllegalStateException(it) })
                } catch (e: Throwable) { close(e) }
            }
            try { awaitClose { port.stop(handle) } } finally { withContext(NonCancellable) { work.join() } }
        }
    }
}
