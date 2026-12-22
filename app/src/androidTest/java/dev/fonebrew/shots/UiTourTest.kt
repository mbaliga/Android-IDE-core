package dev.fonebrew.shots

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.asystemofcells.interactionmode.InteractionMode
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.docs.SamplePdf
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocPlace
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.docs.DocumentLoopPlanner
import dev.fonebrew.domain.docs.ProposedLoop
import dev.fonebrew.domain.ledger.InteractionModel
import dev.fonebrew.domain.ledger.LedgerEntry
import dev.fonebrew.domain.ledger.Provenance
import dev.fonebrew.domain.ledger.Status
import dev.fonebrew.domain.ledger.Tier
import dev.fonebrew.domain.voice.VoicePhase
import dev.fonebrew.ui.MainActivity
import dev.fonebrew.voicepreview.showVoicePreview
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Photographs the real rendered app, room by room, so a UI change can be reviewed without a phone.
 * It is a camera, not a verdict: a stop that cannot be reached is logged and skipped, and the test
 * fails only when fewer than [MIN_SHOTS] pictures were taken. The files land in [DIR] on the
 * emulator; .github/workflows/emulator-smoke.yml copies them to the `ui-shots` branch.
 */
@RunWith(AndroidJUnit4::class)
class UiTourTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private var taken = 0

    private val container
        get() = (ApplicationProvider.getApplicationContext<Context>() as FonebrewApp).container

    @After
    fun close() {
        scenario?.close()
    }

    private fun shell(cmd: String) {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
    }

    private fun shot(name: String) {
        runCatching { compose.waitForIdle() }
        Thread.sleep(1_400) // a slow emulator can still be showing the screen before
        shell("screencap -p $DIR/$name.png")
        taken++
    }

    private fun stop(name: String, go: () -> Unit) {
        runCatching { go(); shot(name) }
            .onFailure { android.util.Log.w("UiTour", "stop '$name' skipped: ${it.message?.take(300)}") }
    }

    private fun byLabel(label: String): SemanticsNodeInteraction {
        val m = (hasContentDescription(label) or hasText(label)) and hasClickAction()
        compose.waitUntil(8_000) { compose.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
        return compose.onAllNodes(m).onLast()
    }

    private fun tap(label: String) {
        val node = byLabel(label)
        // A page stays where it was scrolled to, and a tap on something out of sight lands nowhere.
        runCatching { node.performScrollTo() }
        node.performClick()
        runCatching { compose.waitForIdle() }
    }

    private fun back() {
        shell("input keyevent 4")
        // Under test the screen only redraws when asked to settle. Without this a second back
        // reaches the page the first one has already closed, and is lost.
        runCatching { compose.waitForIdle() }
        Thread.sleep(500)
    }

    /** Rooms are reached the way anyone reaches them by tap: the map, then the room's name. */
    private fun room(name: String) {
        tap("Open the map")
        tap(name)
    }

    @Test
    fun tour() {
        shell("mkdir -p $DIR")
        shell("settings put global hide_error_dialogs 1")
        shell("am force-stop com.google.android.apps.nexuslauncher")
        container.interactionMode.setMode(InteractionMode.ASOC)
        container.sessionStore.setSpatialMapSeen(true)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        Thread.sleep(4_000)
        if (!container.sessionStore.onboardingDone.value) {
            stop("00-welcome-1") {}
            stop("00-welcome-2") { tap("Next") }
            stop("00-welcome-3") { tap("Not now") }
            stop("01-chat-new") { tap("Start chatting") }
        } else {
            stop("01-chat-new") {}
        }
        stop("01-chat-model") { tap("No model yet") }
        back()
        stop("01-chat-add") { tap("Add to this message") }
        back()
        stop("01-map") { tap("Open the map") }
        back()

        seedChats()
        stop("02-chat-reply") { room("Chats"); tap("Plan a weekend in Hampi") }
        seedDocument()
        stop("02-chat-document") { room("Chats"); tap("How often is a scaffold inspected?") }
        stop("02-chat-document-places") { tap("Read page 2 of Site safety plan") }
        back()
        stop("02-chat-documents") { tap("Add to this message"); tap("A document") }
        back()
        stop("02-chat-who") { tap("This conversation"); tap("Who answers") }
        stop("02-chat-voice") { tap("Skeptic") }
        back()
        back()
        stop("02-chats") { room("Chats") }
        stop("02-chats-projects") { tap("Projects") }
        back()

        stop("02-search") {
            room("Chats"); tap("Search everything")
            // Search takes the typing by itself; the chat behind it has a box too.
            val box = hasSetTextAction() and isFocused()
            compose.waitUntil(8_000) { compose.onAllNodes(box).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(box).performTextInput("which day is quieter")
        }
        // Its own way back: the key would put the keyboard away first.
        runCatching { tap("Back") }
        back()

        stop("03-settings") { room("Settings") }
        stop("03-settings-copies") { byLabel("Every week").performScrollTo() }
        stop("03-settings-cloud") { tap("Models"); tap("Cloud, your key") }
        stop("03-settings-cloud-key") { tap("Groq") }
        runCatching { tap("On this phone") }
        for (t in listOf("Models", "Dev", "About")) stop("03-settings-${t.lowercase()}") { tap(t) }
        stop("03-settings-model-list") { tap("Models"); byLabel("Get the newest").performScrollTo() }
        stop("03-settings-me") { tap("General"); tap("Me · Myself · I") }
        back()
        // The page stays where it was scrolled to, so the choice at its top may be out of sight.
        stop("03-settings-free") { tap("Models"); byLabel("Cloud, your key").performScrollTo(); tap("Cloud, your key"); tap("Free tiers") }
        back()
        back()
        stop("04-todo") { room("To-do") }
        back()
        stop("05-develop") { room("Develop") }
        for (t in listOf("Agent", "Terminal", "Hardware", "Audit")) stop("05-develop-${t.lowercase()}") { tap(t) }
        back()
        stop("06-tree") { room("Tree") }
        for (t in listOf("Family", "Commits", "Builds")) stop("06-tree-${t.lowercase()}") { tap(t) }
        back()
        stop("07-loops") { room("Loops") }
        stop("07-loops-from-document") { tap("Weekly scaffold check"); tap("Steps") }
        back()
        stop("07-loops-new") { tap("New loop") }
        stop("07-loops-document") { tap("From a document") }
        stop("07-loops-document-chosen") { tap("Site safety plan") }
        back()
        stop("07-loops-steps") {
            runCatching { tap("New loop") }.onFailure { room("Loops"); tap("New loop") }
            tap("Draw it yourself"); tap("Steps")
        }
        stop("07-loops-map") { tap("Map") }
        back()
        back()
        container.interactionMode.setMode(InteractionMode.REGULAR)
        stop("08-regular-chat") {}
        // An emulator has no speech recognizer, so the conversation itself is drawn with made-up words.
        for ((name, phase, words) in listOf(
            Triple("09-voice-listening", VoicePhase.LISTENING, "Run the tests again, and if they pass, write the commit message"),
            Triple("09-voice-speaking", VoicePhase.SPEAKING, "All forty two passed, so I wrote the message."),
        )) stop(name) {
            scenario?.onActivity { showVoicePreview(it, phase, words) }
        }
        assertTrue("only $taken screenshots taken", taken >= MIN_SHOTS)
    }

    /** Two real chats on the real tree, so the rooms are photographed with something in them. */
    private fun seedChats() = kotlinx.coroutines.runBlocking {
        val now = System.currentTimeMillis()
        suspend fun add(id: String, parent: String?, role: Role, text: String, ago: Long) = container.repository.insert(
            MessageNode(id = id, parentId = parent, role = role, content = text, createdAt = now - ago, modelId = if (role == Role.ASSISTANT) "local:qwen3-4b" else null),
        )
        if (container.repository.tree().allNodes().any { it.id == "tour-1" }) return@runBlocking
        add("tour-1", null, Role.USER, "Plan a weekend in Hampi", 5_400_000)
        add("tour-2", "tour-1", Role.ASSISTANT, "Two days is enough for the main ruins.\n\n**Saturday:** Virupaksha temple at sunrise, then the bazaar.\n\n**Sunday:** Vittala temple early, before the heat.", 5_300_000)
        add("tour-3", "tour-2", Role.USER, "Which day is quieter?", 5_200_000)
        add("tour-4", "tour-3", Role.ASSISTANT, "Sunday morning, if you're at Vittala by seven.", 5_100_000)
        add("tour-5", null, Role.USER, "Turn these notes into a checklist", 90_000_000)
        add("tour-6", "tour-5", Role.ASSISTANT, "- Book the hall\n- Confirm the caterer\n- Print the badges", 89_000_000)
        suspend fun used(node: String, model: String, provenance: Provenance, tokensIn: Long, tokensOut: Long, cost: Long) = container.ledgerStore.append(
            LedgerEntry(
                now, null, "tour-1", node, model, if (provenance == Provenance.LOCAL) "on-device" else "groq", provenance, InteractionModel.SINGLE, null,
                tokensIn, tokensOut, cost, 900, if (provenance == Provenance.LOCAL) Tier.ON_DEVICE else Tier.CLOUD, Status.COMPLETE, estimated = true,
            ),
        )
        used("tour-2", "local:Qwen3 4B", Provenance.LOCAL, 18_400, 6_200, 0)
        used("tour-4", "cloud:Llama 3.3 70B", Provenance.CLOUD, 2_900, 1_100, 1)
        container.sessionStore.setConversationProject("tour-5", "Launch day")
        container.sessionStore.toggleBookmark("tour-1")
    }

    /** A PDF, a chat that answers from it, and a loop made from it. */
    private fun seedDocument() = kotlinx.coroutines.runBlocking {
        val now = System.currentTimeMillis()
        val added = container.documentStore.add(SamplePdf.bytes().inputStream(), "Site safety plan.pdf") as? AddResult.Added ?: return@runBlocking
        val doc = added.record
        val document = container.documentStore.search(doc.id)?.document ?: return@runBlocking
        if (container.repository.tree().allNodes().none { it.id == "tour-doc-1" }) {
            container.repository.insert(
                MessageNode(
                    id = "tour-doc-1", parentId = null, role = Role.USER, content = "How often is a scaffold inspected?", createdAt = now - 600_000,
                    metadata = mapOf(DocMetadata.DOCS_KEY to DocMetadata.encodeRefs(listOf(DocRef(doc.id, doc.title)))),
                ),
            )
            container.repository.insert(
                MessageNode(
                    id = "tour-doc-2", parentId = "tour-doc-1", role = Role.ASSISTANT, modelId = "local:qwen3-4b", createdAt = now - 590_000,
                    content = "Every seven days, by a competent person, and again after high wind (Page 2). Each scaffold carries a dated tag.",
                    metadata = mapOf(DocMetadata.PLACES_KEY to DocMetadata.encodePlaces(listOf(DocPlace(doc.id, doc.title, 1, "Page 2")))),
                ),
            )
        }
        val proposed = ProposedLoop(
            "Weekly scaffold check", "A dated list of every scaffold and whether it passed.",
            listOf(
                ProposedLoop.Step("List scaffolds", "List every scaffold on site with its tag.", listOf(1)),
                ProposedLoop.Step("Inspect", "Go through the seven day checks for each one.", listOf(1, 2)),
                ProposedLoop.Step("Write the log", "Write the entry the site lead signs on Friday.", listOf(3)),
            ),
            "Every scaffold has a result and a date.",
        )
        container.loopStore.save(DocumentLoopPlanner.build(proposed, doc.id, document, "tour-loop", "Qwen3 4B", "2026-12-22", now))
    }

    private companion object {
        const val DIR = "/sdcard/Pictures/fonebrew-shots"
        const val MIN_SHOTS = 40
    }
}
