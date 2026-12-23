// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.fonebrew.iphone

import kotlinx.cinterop.*
import platform.AVFAudio.*
import platform.Foundation.*
import platform.Speech.*
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private fun main(f: () -> Unit) = dispatch_async(dispatch_get_main_queue(), f)
private fun open(forTalk: Boolean) {
    val s = AVAudioSession.sharedInstance()
    if (forTalk) s.setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionModeDefault, AVAudioSessionCategoryOptionDefaultToSpeaker or AVAudioSessionCategoryOptionAllowBluetooth, null)
    else s.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeSpokenAudio, AVAudioSessionCategoryOptionDuckOthers, null)
    s.setActive(true, null)
}

/** iOS's recogniser, told to work on this device or not at all. It stops by itself after a pause. */
class PhoneEars : VoiceEars {
    private var engine: AVAudioEngine? = null; private var task: SFSpeechRecognitionTask? = null; private var ask: SFSpeechAudioBufferRecognitionRequest? = null
    private var turn = 0; private var quiet: NSTimer? = null

    override fun listen(to: Hearing) {
        stop(); val mine = turn
        SFSpeechRecognizer.requestAuthorization { yes ->
            AVAudioSession.sharedInstance().requestRecordPermission { mic ->
                main {
                    if (mine != turn) return@main
                    if (yes != SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized || !mic) to.failed("microphone") else begin(to, mine)
                }
            }
        }
    }
    private fun begin(to: Hearing, mine: Int) {
        val ears = SFSpeechRecognizer(locale = NSLocale.currentLocale)
        if (!ears.supportsOnDeviceRecognition) return to.failed(if (ears.isAvailable()) "language" else "ears")
        val r = SFSpeechAudioBufferRecognitionRequest().apply { requiresOnDeviceRecognition = true; shouldReportPartialResults = true; addsPunctuation = true }
        open(forTalk = true)
        val e = AVAudioEngine(); val input = e.inputNode; val form = input.outputFormatForBus(0u)
        if (form.sampleRate <= 0.0 || form.channelCount == 0u) return to.failed("microphone")
        input.installTapOnBus(0u, 1024u, form) { buffer, _ -> buffer?.let(r::appendAudioPCMBuffer) }
        e.prepare()
        if (!e.startAndReturnError(null)) { input.removeTapOnBus(0u); return to.failed("microphone") }
        engine = e; ask = r; var heard = ""
        fun over(f: () -> Unit) { if (mine == turn) { stop(); f() } }
        fun wait(s: Double) { quiet?.invalidate(); quiet = NSTimer.scheduledTimerWithTimeInterval(s, false) { over { to.finished(heard) } } }
        wait(7.0)
        task = ears.recognitionTaskWithRequest(r) { result, error ->
            val text = result?.bestTranscription?.formattedString; val final = result?.isFinal() == true
            main {
                if (mine != turn) return@main
                if (text != null && text != heard) { heard = text; to.partly(text); wait(1.4) }
                if (final) over { to.finished(heard) } else if (error != null) over { if (heard.isNotBlank()) to.finished(heard) else to.failed("hearing") }
            }
        }
    }
    override fun stop() {
        turn++; quiet?.invalidate(); quiet = null
        engine?.let { it.inputNode.removeTapOnBus(0u); it.stop() }; engine = null
        ask?.endAudio(); ask = null; task?.cancel(); task = null
    }
}

/** iOS's own voice, on this device. */
class PhoneMouth : VoiceMouth {
    private class Line(val words: AVSpeechUtterance, val started: () -> Unit, val ended: () -> Unit)
    private val lines = ArrayList<Line>(); private val voice = AVSpeechSynthesizer()
    private val hears = object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didStartSpeechUtterance: AVSpeechUtterance) = main { lines.firstOrNull { it.words == didStartSpeechUtterance }?.started?.invoke() }
        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) = main { lines.firstOrNull { it.words == didFinishSpeechUtterance }?.let { lines.remove(it); it.ended() } }
    }
    init { voice.delegate = hears }
    override fun say(sentence: String, started: () -> Unit, ended: () -> Unit) {
        if (lines.isEmpty()) open(forTalk = AVAudioSession.sharedInstance().category == AVAudioSessionCategoryPlayAndRecord)
        val u = AVSpeechUtterance(string = sentence).apply { prefersAssistiveTechnologySettings = true }
        lines += Line(u, started, ended); voice.speakUtterance(u)
    }
    override fun hush() { lines.clear(); voice.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate) }

    /** Reads a whole answer aloud. [ended] is called when it is over, and not after [hush]. */
    fun read(text: String, ended: () -> Unit) { hush(); open(forTalk = false); say(text, {}, { AVAudioSession.sharedInstance().setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null); ended() }) }
}
