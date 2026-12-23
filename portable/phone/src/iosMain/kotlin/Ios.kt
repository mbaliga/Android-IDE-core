// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.fonebrew.iphone

import dev.fonebrew.phone.Awake
import dev.fonebrew.phone.DeviceFacts
import dev.fonebrew.phone.LlamaPort
import dev.fonebrew.phone.LlamaSettings
import dev.fonebrew.phone.Phone
import dev.fonebrew.phone.Pictures
import dev.fonebrew.phone.SignPort
import kotlinx.cinterop.*
import platform.BackgroundTasks.*
import platform.Foundation.*
import platform.UIKit.*
import platform.UserNotifications.*
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** llama.cpp, as the app's Swift side offers it. Every call but [stop] comes from one background thread at a time. */
interface LlamaHost {
    fun load(path: String, context: Int): Long
    fun free(handle: Long)
    fun stop(handle: Long)
    fun count(handle: Long, text: String): Int
    /** Blocks until the reply is over. Answers what went wrong, or null. */
    fun generate(handle: Long, roles: List<String>, contents: List<String>, ask: LlamaAsk, onPiece: LlamaPieces): String?
}
interface LlamaPieces { fun piece(text: String, logprob: Float, entropy: Float) }
class LlamaAsk internal constructor(val temperature: Float, val topP: Float, val topK: Int, val minP: Float, val repeatPenalty: Float, val maxTokens: Int, val loadPath: String?, val savePath: String?, val grammar: String?)

/** Ed25519 from CryptoKit, which only Swift can call. */
interface SignHost { fun publicKey(seed: NSData): NSData; fun sign(seed: NSData, message: NSData): NSData; fun holds(publicKey: NSData, message: NSData, signature: NSData): Boolean }

/** Hands the shared app this iPhone's own parts. Called once, before [Fonebrew] is made. */
object ThisPhone {
    private const val QUIET = "com.asoc.fonebrew.quiet"
    private const val LOOPS = "com.asoc.fonebrew.loops"
    private val holds = HashMap<String, Int>(); private var task: ULong = UIBackgroundTaskInvalid
    private var app: Fonebrew? = null; private var asked: Long? = null; private val quiet = HashSet<String>()

    fun setUp(llama: LlamaHost?, sign: SignHost?) {
        dev.fonebrew.portable.Here.kind = if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad) "iPad" else "phone"
        Phone.secrets = Keychain()
        Phone.pictures = Pictures { b, edge -> shrink(b, edge) }
        Phone.pdf = PhonePdf; Phone.photo = PhonePhotos; Phone.video = PhoneVideo; Phone.ears = PhoneFileEars
        Phone.device = { DeviceFacts(NSProcessInfo.processInfo.physicalMemory.toLong(), NSProcessInfo.processInfo.physicalMemory.toLong(), "arm64") }
        Phone.awake = Awake { on, what -> onMain { hold(on, what) } }
        Phone.quietWork = { what, on -> onMain { if (on) quiet += what else quiet -= what; askQuiet() } }
        Phone.nextLoop = { at -> onMain { askLoop(at) } }
        sign?.let { s -> Phone.signer = object : SignPort {
            override fun publicKey(seed: ByteArray) = s.publicKey(seed.ns()).taken()
            override fun sign(seed: ByteArray, message: ByteArray) = s.sign(seed.ns(), message.ns()).taken()
            override fun holds(publicKey: ByteArray, message: ByteArray, signature: ByteArray) = s.holds(publicKey.ns(), message.ns(), signature.ns())
        } }
        llama?.let { l -> Phone.llama = object : LlamaPort {
            override fun load(path: String, context: Int) = l.load(path, context)
            override fun free(handle: Long) = l.free(handle)
            override fun stop(handle: Long) = l.stop(handle)
            override fun count(handle: Long, text: String) = l.count(handle, text)
            override fun generate(handle: Long, roles: List<String>, contents: List<String>, settings: LlamaSettings, onPiece: (String, Float, Float) -> Unit) =
                l.generate(handle, roles, contents, LlamaAsk(settings.temperature, settings.topP, settings.topK, settings.minP, settings.repeatPenalty, settings.maxTokens, settings.loadPath, settings.savePath, settings.grammar), object : LlamaPieces { override fun piece(text: String, logprob: Float, entropy: Float) = onPiece(text, logprob, entropy) })
            override fun embed(handle: Long, text: String): FloatArray? = null
        } }
    }

    /** Says that iOS may wake [f] for quiet work, and passes on what finished while nobody looked. Called while the app starts up. */
    fun attach(f: Fonebrew) {
        app = f
        for (id in listOf(QUIET, LOOPS)) BGTaskScheduler.sharedScheduler.registerForTaskWithIdentifier(id, dispatch_get_main_queue()) { t ->
            if (t == null) return@registerForTaskWithIdentifier
            var over = false
            fun end(well: Boolean) { if (!over) { over = true; asked = null; askQuiet(); t.setTaskCompletedWithSuccess(well) } }
            t.expirationHandler = { onMain { end(false) } }
            f.lookIn { end(true) }
        }
        f.hearOfWork { title, line, _ -> if (UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateBackground) tell(title, line) }
    }

    /** Asks once whether Fonebrew may say that something finished. [then] hears yes or no. */
    fun askToTell(then: (Boolean) -> Unit) = UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { ok, _ -> onMain { then(ok) } }

    private fun onMain(f: () -> Unit) = dispatch_async(dispatch_get_main_queue(), f)
    private fun tell(title: String, line: String) {
        val c = UNMutableNotificationContent().apply { setTitle(title); setBody(line) }
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(UNNotificationRequest.requestWithIdentifier(NSUUID().UUIDString, c, null), null)
    }

    /** The screen stays on while a model answers in front of you, and iOS is asked for the few minutes it gives once you leave. */
    private fun hold(on: Boolean, what: String) {
        if (on) holds[what] = 1 else holds.remove(what)
        val ui = UIApplication.sharedApplication
        ui.idleTimerDisabled = holds.keys.any { it != "downloads" }
        if (holds.isNotEmpty() && task == UIBackgroundTaskInvalid) task = ui.beginBackgroundTaskWithName("work") { letGo() } else if (holds.isEmpty()) letGo()
    }
    private fun letGo() { if (task != UIBackgroundTaskInvalid) { UIApplication.sharedApplication.endBackgroundTask(task); task = UIBackgroundTaskInvalid } }

    private fun askQuiet() {
        val s = BGTaskScheduler.sharedScheduler
        if ("git" !in quiet) return s.cancelTaskRequestWithIdentifier(QUIET)
        s.submitTaskRequest(BGProcessingTaskRequest(QUIET).apply { requiresNetworkConnectivity = true; earliestBeginDate = NSDate.dateWithTimeIntervalSinceNow(6.0 * 3600) }, null)
    }
    private fun askLoop(at: Long?) {
        if (at == asked) return
        asked = at; val s = BGTaskScheduler.sharedScheduler
        if (at == null) return s.cancelTaskRequestWithIdentifier(LOOPS)
        s.submitTaskRequest(BGProcessingTaskRequest(LOOPS).apply { requiresExternalPower = false; requiresNetworkConnectivity = false; earliestBeginDate = NSDate.dateWithTimeIntervalSince1970(at / 1000.0) }, null)
    }
}
