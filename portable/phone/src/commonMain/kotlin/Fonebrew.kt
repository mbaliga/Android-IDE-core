// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import android.content.Context
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.GenerationStatus
import dev.fonebrew.data.notice.WorkNotice
import dev.fonebrew.data.notice.WorkNotices
import dev.fonebrew.di.AppContainer
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.phone.Phone
import dev.fonebrew.ui.ChatViewModel
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * The whole app behind the iPhone's screens. One of these lives as long as the app does; each room asks it for
 * the part it shows. Everything here is called from, and answers on, the main thread.
 *
 * [files] is kept, [cache] may be cleared by iOS, [assets] is the folder of lists and templates inside the app.
 */
class Fonebrew(files: String, cache: String, assets: String, val version: String) {
    internal val context = Context(File(files), File(cache), File(assets), "com.asoc.fonebrew", version)
    internal val app = FonebrewApp(context)
    internal val container: AppContainer = app.container
    private val said = MutableStateFlow(Said(null, 0))

    /** One line for the bottom of whatever is on screen, such as why something didn't work. */
    class Said(val line: String?, val turn: Int)

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> say(e.message ?: "That didn't work.") })
    val notice: Feed<Said> = Feed(scope, said)
    internal fun say(line: String) { said.value = Said(line, said.value.turn + 1) }
    fun heardNotice() { said.value = Said(null, said.value.turn + 1) }

    internal val chatModel: ChatViewModel = ChatViewModel.Factory.make(app) as ChatViewModel

    val chat = ChatRoom(this)
    val chats = ChatsRoom(this)
    val tree = TreeRoom(this)
    val models = ModelsRoom(this)
    val settings = SettingsRoom(this)
    val loops = LoopsRoom(this)
    val documents = DocumentsRoom(this)
    val todo = TodoRoom(this)
    val develop = DevelopRoom(this)
    val runs = RunsRoom(this)
    val search = SearchRoom(this)
    val incognito = IncognitoRoom(this)
    val voices = VoicesRoom(this)
    fun talk(ears: VoiceEars, mouth: VoiceMouth): TalkRoom = TalkRoom(this, ears, mouth)
    fun dictation(ears: VoiceEars): Dictation = Dictation(ears)

    /** The parts that work while no screen asks for them. Called once, after the first screen is up. */
    fun start() {
        container.startOrganiser()
        search.start()
        container.gitCopiesByItself.schedule()
        container.loopsByThemselves.resume()
        go { while (true) { look(); delay(60_000) } }
    }

    /** Does what is due: a copy to Git, a loop with a time. iOS wakes the app for this now and then; [done] says it may sleep again. */
    fun lookIn(done: () -> Unit) { go { try { look() } finally { done() } } }
    private suspend fun look() {
        container.loopsByThemselves.look()
        container.gitCopiesByItself.save()
    }

    /** Hears of what finishes or waits for an answer. The screens' side decides whether anybody is looking. [tell] gets a title, a line, and what a locked phone may show. */
    fun hearOfWork(tell: (title: String, line: String, quiet: String) -> Unit) {
        fun say(n: WorkNotice) { if (container.sessionStore.finishedNotices.value) tell(n.title, n.text, n.quiet) }
        go {
            var before = container.backgroundJobs.jobs.value
            container.backgroundJobs.jobs.collect { now ->
                WorkNotices.ended(before, now).forEach { say(WorkNotices.of(it, container.agentReview.pending.value?.changeCount)) }
                WorkNotices.asking(before, now).forEach { say(WorkNotices.question(it)) }
                before = now
            }
        }
        go {
            var before = container.generationStatus.state.value.phase
            container.generationStatus.state.collect { now ->
                if (before == GenerationStatus.Phase.GENERATING && now.phase == GenerationStatus.Phase.IDLE) say(WorkNotices.ANSWER)
                before = now.phase
            }
        }
        go {
            var before = container.gitCopiesByItself.kept.value.failure
            container.gitCopiesByItself.kept.collect { now -> WorkNotices.copyFailed(before, now.failure)?.let(::say); before = now.failure }
        }
    }

    /** Runs [body] where a mistake becomes a line on screen and never ends the app. */
    internal fun go(body: suspend CoroutineScope.() -> Unit) = scope.launch(block = body)

    internal fun money(minor: Long): String = LocaleFormat.currencyMinor(minor, container.pricingStore.currencyCode.value, Locale.getDefault())

    companion object {
        /** For tests and for the pictures of the app: a model that repeats what it is told. Set before the app is made. */
        fun withStandInModel(on: Boolean) { Phone.standInModel = on }
    }
}
