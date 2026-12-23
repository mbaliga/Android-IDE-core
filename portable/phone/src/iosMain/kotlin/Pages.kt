// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.fonebrew.iphone

import dev.fonebrew.domain.docs.PdfPages
import dev.fonebrew.domain.docs.PicturePages
import dev.fonebrew.domain.docs.UnreadableDocument
import dev.fonebrew.domain.video.VideoFrames
import dev.fonebrew.phone.FileEars
import dev.fonebrew.phone.VideoPort
import dev.fonebrew.phone.VideoSeen
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.AVFoundation.*
import platform.CoreGraphics.*
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.kCMTimeZero
import platform.CoreMedia.CMTimeCompare
import platform.Foundation.*
import platform.PDFKit.PDFDocument
import platform.PDFKit.kPDFDisplayBoxCropBox
import platform.Speech.*
import platform.UIKit.*
import platform.Vision.*
import platform.posix.memcpy

internal fun NSData.taken(): ByteArray { val n = length.toInt(); val out = ByteArray(n); if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }; return out }
internal fun ByteArray.ns(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }

/** A picture no larger than [edge] on its long side, the right way up, as a JPEG. Where it was taken isn't carried over. */
internal fun shrink(bytes: ByteArray, edge: Int): ByteArray? {
    val picture = UIImage.imageWithData(bytes.ns()) ?: return null
    return jpeg(picture, edge)
}
private fun jpeg(picture: UIImage, edge: Int): ByteArray? {
    val (w, h) = picture.size.useContents { width * picture.scale to height * picture.scale }
    if (w < 1.0 || h < 1.0) return null
    val by = minOf(1.0, edge / maxOf(w, h)); val nw = maxOf(1.0, w * by); val nh = maxOf(1.0, h * by)
    val how = UIGraphicsImageRendererFormat.defaultFormat().apply { scale = 1.0; opaque = true }
    val small = UIGraphicsImageRenderer(size = CGSizeMake(nw, nh), format = how).imageWithActions { c ->
        UIColor.whiteColor.setFill(); c?.fillRect(CGRectMake(0.0, 0.0, nw, nh)); picture.drawInRect(CGRectMake(0.0, 0.0, nw, nh))
    }
    return UIImageJPEGRepresentation(small, 0.85)?.taken()
}

/** Reads the words in a picture with Vision, on this device. */
private fun wordsIn(picture: CGImageRef): String {
    val ask = VNRecognizeTextRequest(completionHandler = null)
    ask.recognitionLevel = VNRequestTextRecognitionLevelAccurate; ask.usesLanguageCorrection = true; ask.automaticallyDetectsLanguage = true
    if (!VNImageRequestHandler(cGImage = picture, options = emptyMap<Any?, Any>()).performRequests(listOf(ask), null)) return ""
    return ask.results.orEmpty().mapNotNull { ((it as? VNRecognizedTextObservation)?.topCandidates(1u)?.firstOrNull() as? VNRecognizedText)?.string }.joinToString("\n")
}

internal object PhonePhotos : PicturePages {
    override fun read(file: File): String {
        val picture = UIImage.imageWithContentsOfFile(file.path) ?: throw UnreadableDocument("That picture couldn't be opened.")
        // Drawn again so that a picture taken sideways is read the right way up.
        val upright = jpeg(picture, 3200)?.let { UIImage.imageWithData(it.ns()) }?.CGImage ?: throw UnreadableDocument("That picture couldn't be opened.")
        return wordsIn(upright)
    }
}

internal object PhonePdf : PdfPages {
    /** Scanned pages are read by eye, up to this many, since each takes a second or so. */
    private const val SCANNED = 60
    override fun read(file: File): List<String> {
        val doc = PDFDocument(uRL = NSURL.fileURLWithPath(file.path)) ?: throw UnreadableDocument("That PDF couldn't be opened.")
        if (doc.isLocked()) throw UnreadableDocument("That PDF is locked with a password.")
        var looked = 0
        return (0uL until doc.pageCount).map { i ->
            autoreleasepool {
                val page = doc.pageAtIndex(i) ?: return@autoreleasepool ""
                val text = page.string.orEmpty()
                if (text.isNotBlank() || looked >= SCANNED) return@autoreleasepool text
                looked++
                val (w, h) = page.boundsForBox(kPDFDisplayBoxCropBox).useContents { size.width to size.height }
                if (w < 1.0 || h < 1.0) return@autoreleasepool ""
                val by = 2200.0 / maxOf(w, h)
                page.thumbnailOfSize(CGSizeMake(w * by, h * by), kPDFDisplayBoxCropBox).CGImage?.let(::wordsIn).orEmpty()
            }
        }
    }
}

internal object PhoneVideo : VideoPort {
    override suspend fun read(file: File): VideoSeen = withContext(Dispatchers.Default) {
        val film = AVURLAsset(uRL = NSURL.fileURLWithPath(file.path), options = null)
        val seconds = CMTimeGetSeconds(film.duration); val long = if (seconds.isFinite()) (seconds * 1000).toLong() else 0L
        val eye = AVAssetImageGenerator(asset = film).apply { appliesPreferredTrackTransform = true; maximumSize = CGSizeMake(1024.0, 1024.0) }
        val times = ArrayList<Long>(); val pictures = ArrayList<ByteArray>()
        for (at in VideoFrames.times(long)) {
            ensureActive()
            val frame = eye.copyCGImageAtTime(CMTimeMake(at, 1000), null, null) ?: continue
            UIImageJPEGRepresentation(UIImage.imageWithCGImage(frame), 0.85)?.let { pictures += it.taken(); times += at }
            CGImageRelease(frame)
        }
        if (pictures.isEmpty()) throw IOException("This device can't read that video.")
        VideoSeen(pictures, times, long, film.tracksWithMediaType(AVMediaTypeAudio).isNotEmpty())
    }
}

/** Writes out what is said in a file with iOS's recogniser, and only where it can do so on this device. */
internal object PhoneFileEars : FileEars {
    private fun hears() = SFSpeechRecognizer(locale = NSLocale.currentLocale)
    override fun whyNot(): String? { val r = hears(); return when {
        !r.supportsOnDeviceRecognition -> "iOS can't turn speech in your language into text on this device, and Fonebrew won't send the sound anywhere."
        SFSpeechRecognizer.authorizationStatus() == SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusDenied -> "Speech recognition is off for Fonebrew, in iOS Settings."
        else -> null
    } }
    private suspend fun allowed(): Boolean = suspendCancellableCoroutine { c -> SFSpeechRecognizer.requestAuthorization { c.resume(it == SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized) } }
    override suspend fun words(file: File): String? {
        if (whyNot() != null || !allowed()) return null
        val sound = File(NSTemporaryDirectory(), "sound-${NSUUID().UUIDString}.m4a")
        try {
            val out = AVAssetExportSession.exportSessionWithAsset(AVURLAsset(uRL = NSURL.fileURLWithPath(file.path), options = null), AVAssetExportPresetAppleM4A) ?: return null
            out.outputURL = NSURL.fileURLWithPath(sound.path); out.outputFileType = AVFileTypeAppleM4A
            suspendCancellableCoroutine { c -> c.invokeOnCancellation { out.cancelExport() }; out.exportAsynchronouslyWithCompletionHandler { c.resume(Unit) } }
            if (out.status != AVAssetExportSessionStatusCompleted) return null
            val ask = SFSpeechURLRecognitionRequest(uRL = NSURL.fileURLWithPath(sound.path)).apply { requiresOnDeviceRecognition = true; shouldReportPartialResults = false; addsPunctuation = true }
            val ears = hears()
            return suspendCancellableCoroutine { c ->
                var over = false
                val task = ears.recognitionTaskWithRequest(ask) { result, error ->
                    if (!over && (error != null || result?.isFinal() == true)) { over = true; c.resume(result?.bestTranscription?.formattedString) }
                }
                c.invokeOnCancellation { task.cancel() }
            }
        } finally { sound.delete() }
    }
}
