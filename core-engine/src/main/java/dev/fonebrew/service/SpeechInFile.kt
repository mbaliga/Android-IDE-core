// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import dev.fonebrew.domain.video.Pcm16k
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteOrder

/**
 * Writes out what is said in a video with Android's on-device recognizer, the same one voice mode uses.
 * Android 13 and later can hear a file instead of the microphone; before that there is no way to, and
 * [whyNot] says so. Nothing is sent anywhere.
 */
class SpeechInFile(private val context: Context) {

    /** Why the words can't be written out on this phone, or null. */
    fun whyNot(): String? = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> "Writing out what is said needs Android 13."
        !SpeechRecognizer.isOnDeviceRecognitionAvailable(context) -> "This phone has no offline speech recognition, so what is said isn't written out."
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
            "To have what is said written out too, use voice once so Android asks you for the microphone."
        else -> null
    }

    /** The words, or null when there were none or the phone couldn't make them out. */
    suspend fun words(uri: Uri): String? = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || whyNot() != null) null else hear(uri)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun hear(uri: Uri): String? = withTimeoutOrNull(TIME_LIMIT_MS) {
        coroutineScope {
            val (from, to) = ParcelFileDescriptor.createPipe()
            val heard = StringBuilder()
            val done = CompletableDeferred<Unit>()
            val r = withContext(Dispatchers.Main) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also { r ->
                    r.setRecognitionListener(object : RecognitionListener {
                        private fun add(b: Bundle?) {
                            b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { if (heard.isNotEmpty()) heard.append(' '); heard.append(it) }
                        }
                        override fun onSegmentResults(segmentResults: Bundle) = add(segmentResults)
                        override fun onEndOfSegmentedSession() { done.complete(Unit) }
                        override fun onResults(results: Bundle?) { add(results); done.complete(Unit) }
                        override fun onError(error: Int) { done.complete(Unit) }
                        override fun onReadyForSpeech(params: Bundle?) = Unit
                        override fun onBeginningOfSpeech() = Unit
                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() = Unit
                        override fun onPartialResults(partialResults: Bundle?) = Unit
                        override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    })
                    r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, from)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16_000)
                        putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                    })
                }
            }
            val feed = launch(Dispatchers.IO) {
                // The recognizer closing its end early is an ordinary way for this to stop.
                runCatching { ParcelFileDescriptor.AutoCloseOutputStream(to).use { decode(uri, it) { isActive } } }
            }
            try { done.await() } finally {
                feed.cancel()
                runCatching { from.close() }
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { r.destroy() }
            }
            heard.toString().takeIf { it.isNotBlank() }
        }
    }

    /** The first [MOST_MS] of the sound, decoded by the phone into what the recognizer takes. */
    private fun decode(uri: Uri, out: OutputStream, going: () -> Boolean) {
        val x = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            x.setDataSource(context, uri, null)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: return
            x.selectTrack(track)
            val format = x.getTrackFormat(track)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: throw IOException("no sound"))
            codec.configure(format, null, null, 0)
            codec.start()
            var to16k = Pcm16k(format.getInteger(MediaFormat.KEY_CHANNEL_COUNT), format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            val info = MediaCodec.BufferInfo()
            var fed = false
            while (going()) {
                if (!fed) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = x.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0 || x.sampleTime > MOST_MS * 1_000) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true
                        } else { codec.queueInputBuffer(i, 0, n, x.sampleTime, 0); x.advance() }
                    }
                }
                when (val o = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> codec.outputFormat.let { to16k = Pcm16k(it.getInteger(MediaFormat.KEY_CHANNEL_COUNT), it.getInteger(MediaFormat.KEY_SAMPLE_RATE)) }
                    else -> if (o >= 0) {
                        val raw = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                        raw.position(info.offset); raw.limit(info.offset + info.size)
                        val samples = ShortArray(info.size / 2).also { raw.asShortBuffer().get(it) }
                        val ready = to16k.convert(samples)
                        val bytes = ByteArray(ready.size * 2)
                        for (k in ready.indices) { bytes[2 * k] = ready[k].toInt().toByte(); bytes[2 * k + 1] = (ready[k].toInt() shr 8).toByte() }
                        codec.releaseOutputBuffer(o, false)
                        out.write(bytes)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            x.release()
        }
    }

    private companion object {
        const val MOST_MS = 5 * 60_000L
        const val TIME_LIMIT_MS = 4 * 60_000L
    }
}
