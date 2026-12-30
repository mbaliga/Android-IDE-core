package dev.fonebrew.smoke

import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.asystemofcells.interactionmode.InteractionMode
import dev.fonebrew.FonebrewApp
import dev.fonebrew.di.AppContainer
import dev.fonebrew.ui.MainActivity
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Emulator smoke (docs/ci/emulator-smoke.md): proves the app LAUNCHES and RENDERS, which the JVM
 * gate cannot (a launch/render crash passes it - CLAUDE.md "CI caveat"). It does NOT prove
 * on-device behaviour: an x86_64 emulator is not the owner's phone, no native engine runs, and no
 * model is loaded.
 *
 * Hermetic by construction: no network, no model file, no API key. The Echo dev engine (debug
 * builds only) is selected through the same public store setters the UI itself calls - no
 * test-only seam in production code. Nothing here swallows an exception: every wait is a
 * [androidx.compose.ui.test.junit4.ComposeTestRule.waitUntil] that throws on timeout.
 */
@RunWith(AndroidJUnit4::class)
class EmulatorSmokeTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    private val container: AppContainer
        get() = (ApplicationProvider.getApplicationContext<Context>() as FonebrewApp).container

    @After
    fun closeActivity() {
        scenario?.close()
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    /** Past onboarding, Regular shell, Echo as the active model - all via existing public setters. */
    private fun seedRegularWithEcho() {
        container.sessionStore.setOnboardingDone()
        container.interactionMode.setMode(InteractionMode.REGULAR)
        container.sessionStore.setActiveModelId(ECHO_MODEL_ID)
        // A new chat. The tour before these tests can leave one open that answers from a document, and there
        // the stand-in rightly repeats the passages along with the words.
        container.sessionStore.setActiveLeafId(null)
    }

    private fun waitFor(what: String, timeoutMs: Long = LONG_WAIT_MS, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs, condition)
        } catch (t: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("Timed out after ${timeoutMs}ms waiting for: $what", t)
        }
    }

    private fun tab(label: String) = hasContentDescription(label) and hasClickAction()

    private fun isPresent(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    /** The libraries this app can JNI-load; a Fonebrew native lib in /proc/self/maps means one loaded. */
    private fun loadedFonebrewNativeLibs(): List<String> =
        File("/proc/self/maps").readLines()
            .map { it.substringAfterLast(' ') }
            // Reading a picture loads the small text library, and a test before this one may have done that.
            .filter { it.substringAfterLast('/').startsWith("libfonebrew_") && !it.endsWith("/libfonebrew_text.so") }
            .distinct()

    private fun assertNoNativeEngineLoaded(where: String) {
        assertEquals(
            "$where: a native engine library was loaded; JNI loads must stay lazy " +
                "(EngineProvider/SdImageEngine/NativePty) so Echo-only launch needs no .so",
            emptyList<String>(),
            loadedFonebrewNativeLibs(),
        )
    }

    // (a) Cold launch reaches the first screen: not a crash, not the crash-recovery screen.
    @Test
    fun coldLaunchReachesFirstScreen() {
        launch()
        // MainActivity returns early and finishes itself when CrashRecovery has a pending report,
        // so "still RESUMED as MainActivity" means the recovery screen was not taken.
        waitFor("MainActivity RESUMED") { scenario!!.state == androidx.lifecycle.Lifecycle.State.RESUMED }
        scenario!!.onActivity { assertFalse("MainActivity finished itself (crash recovery?)", it.isFinishing) }

        val onboardingFirstPage = hasText("AI that runs on your phone")
        val shellChatTab = tab("Chat")
        // A fresh install lands on onboarding page 1; a previously-seeded process lands on the
        // shell. Either is a legitimate first screen - anything else (blank, recovery) is not.
        waitFor("onboarding page 1 or the Chat tab") { isPresent(onboardingFirstPage) || isPresent(shellChatTab) }
        assertNoNativeEngineLoaded("after cold launch")
    }

    // (b) Echo engine, one message, an assistant turn renders (the markdown path that once
    // crashed on every send). The reply is "echo: <user text>", so the user text carries markup.
    @Test
    fun echoSendRendersAssistantTurn() {
        seedRegularWithEcho()
        launch()
        waitFor("composer") { isPresent(hasSetTextAction()) }

        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput(SEND_TEXT)
        waitFor("Send button") { isPresent(hasContentDescription("Send") and hasClickAction()) }
        compose.onAllNodes(hasContentDescription("Send") and hasClickAction()).onLast().performClick()

        // Only the assistant bubble contains "echo: " - the user bubble holds the raw input.
        waitFor("assistant turn 'echo: smokeping'") { isPresent(hasText("echo: smokeping", substring = true)) }
        assertNoNativeEngineLoaded("after an Echo send")
    }

    // (b2) With nothing typed the button starts a spoken conversation. The screen opens and closes
    // whether or not this Android has a recognizer; where it has none, it says so instead of failing.
    @Test
    fun voiceModeOpensAndCloses() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(target, android.Manifest.permission.RECORD_AUDIO)
        seedRegularWithEcho()
        launch()
        val talk = hasContentDescription("Talk with it") and hasClickAction()
        val end = hasContentDescription("End") and hasClickAction()
        waitFor("Talk button") { isPresent(talk) }
        compose.onAllNodes(talk).onLast().performClick()
        waitFor("voice screen") { isPresent(end) }
        compose.onAllNodes(end).onLast().performClick()
        waitFor("back in the chat") { !isPresent(end) && isPresent(hasSetTextAction()) }
        assertNoNativeEngineLoaded("after voice mode")
    }

    // (b3) A copy of everything goes out to one file, and what was lost since comes back from it.
    @Test
    fun aCopyBringsBackWhatWasDeleted() {
        val file = File.createTempFile("copy", ".zip", ApplicationProvider.getApplicationContext<Context>().cacheDir)
        val copies = container.copyOfEverything
        fun settle(what: String): String {
            val end = System.currentTimeMillis() + LONG_WAIT_MS
            while (copies.busy.value) { assertTrue("$what is still going", System.currentTimeMillis() < end); Thread.sleep(50) }
            return copies.note.value.orEmpty()
        }
        val loop = dev.fonebrew.domain.loop.Loop("smoke-copy", "Copied loop", null, createdAt = 1, updatedAt = 1)
        val root = dev.fonebrew.domain.MessageNode(id = "smoke-copy-root", parentId = null, role = dev.fonebrew.domain.Role.USER, content = "नमस्ते", createdAt = 1)
        kotlinx.coroutines.runBlocking { if (container.repository.node(root.id) == null) container.repository.insert(root) }
        container.loopStore.save(loop)

        copies.save { file.outputStream() }
        settle("Saving").let { assertTrue(it, it.startsWith("Saved your chats") && it.contains("your keys")) }
        container.loopStore.delete(loop.id)
        copies.bringBack { file.inputStream() }
        assertEquals("Brought back 1 loop.", settle("Bringing back"))
        assertEquals(loop, container.loopStore.get(loop.id))
        copies.bringBack { file.inputStream() }
        assertEquals("Everything in that copy is already here.", settle("Bringing back again"))
        copies.bringBack { "not a copy".byteInputStream() }
        assertEquals("That file isn't a Fonebrew copy.", settle("Refusing"))
        container.loopStore.delete(loop.id)
        file.delete()
    }

    // A question asked in search is answered from a document, and the answer leads back to its page.
    // The stand-in model repeats what it was given, which is how this sees that the page reached it.
    @Test
    fun aQuestionIsAnsweredFromADocument() {
        seedRegularWithEcho()
        val added = kotlinx.coroutines.runBlocking {
            container.documentStore.add(dev.fonebrew.docs.SamplePdf.bytes().inputStream(), "Site safety plan.pdf")
        } as dev.fonebrew.data.docs.AddResult.Added
        launch()
        waitFor("Regular shell tab bar") { isPresent(tab("Chats")) }
        compose.onAllNodes(tab("Chats")).onLast().performClick()
        waitFor("search button") { isPresent(tab("Search everything")) }
        compose.onAllNodes(tab("Search everything")).onLast().performClick()
        // Search takes the typing by itself; the chat behind it has a box too.
        val box = hasSetTextAction() and isFocused()
        waitFor("search box, ready to type in") { isPresent(box) }
        compose.onNode(box).performTextInput("How often is a scaffold inspected?")
        val ask = hasText("Answer it from my chats and documents") and hasClickAction()
        waitFor("the offer to answer") { isPresent(ask) }
        compose.onNode(ask).performClick()
        waitFor("the page it was read from") { isPresent(hasText("Document  \u00b7  Page 2", substring = true)) }
        val shots = "/sdcard/Pictures/fonebrew-shots"
        for (cmd in listOf("mkdir -p $shots", "screencap -p $shots/10-search-answer.png")) {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd),
            ).use { it.readBytes() }
        }
        kotlinx.coroutines.runBlocking { container.documentStore.remove(added.record.id) }
    }

    // (c) Every top-level destination of the Regular shell composes once.
    @Test
    fun regularShellDestinationsEachCompose() {
        seedRegularWithEcho()
        launch()
        waitFor("Regular shell tab bar") { isPresent(tab("Settings")) }

        // bottom-tab label -> a marker that exists only inside that destination. The markers are
        // each room's own words (its tabs, or its title), so they are matched by text. The bottom bar, by contrast, exposes
        // its labels as contentDescription, which is how the clicks below find it.
        val destinations = listOf(
            "Chats" to hasText("Starred"),
            "To-do" to hasText("Add a task"),
            "Develop" to hasText("Hardware"),
            "Settings" to hasText("General"),
            "Chat" to hasSetTextAction(),
        )
        for ((label, marker) in destinations) {
            // The bottom bar is the last node with this label (a room's own tab row can reuse it).
            compose.onAllNodesWithContentDescription(label).onLast().performClick()
            waitFor("destination '$label' to compose (marker $marker)") { isPresent(marker) }
        }
    }

    // (d) Develop opens on the Project tab and it renders (clone form + Git access).
    @Test
    fun developProjectTabRenders() {
        seedRegularWithEcho()
        launch()
        waitFor("Regular shell tab bar") { isPresent(tab("Develop")) }
        compose.onAllNodesWithContentDescription("Develop").onLast().performClick()
        waitFor("Project tab content") { isPresent(hasText("Clone a repository")) }
        assertTrue("Git access is reachable", isPresent(hasText("Git access", substring = true)))
        assertNoNativeEngineLoaded("after opening Develop -> Project")
    }

    // (e) The project workspace and the clean-room Git engine run on the Android runtime and its
    // real filesystem (ART + bionic, not the host JVM): init, edit through the workspace, stage,
    // commit, status, branches, and the editor's compare-and-set save. No network, no model.
    @Test
    fun projectWorkspaceAndGitRunOnAndroid() = kotlinx.coroutines.runBlocking<Unit> {
        val reg = container.projectRegistry
        val rec = reg.reserve("smoke", null)
        val dir = reg.directoryOf(rec).also { it.mkdirs() }
        try {
            val fs = dev.fonebrew.domain.gitcore.JvmFileSystem()
            dev.fonebrew.domain.gitcore.Repository.init(fs, dir.absolutePath, initialBranch = "main").close()
            val ws = container.projectWorkspace(rec)
            val who = dev.fonebrew.domain.gitcore.Identity("Smoke", "smoke@example.test")
            assertTrue(ws.write("a.txt", "hello\n".toByteArray()) is dev.fonebrew.domain.project.WsWrite.Saved)

            val git = container.projectGit
            assertEquals(listOf("a.txt"), git.status(dir.absolutePath).files.map { it.path })
            git.stage(dir.absolutePath, listOf("a.txt"))
            val id = git.commit(dir.absolutePath, "first", who)
            assertEquals(40, id.length)
            assertTrue(git.status(dir.absolutePath).isClean)
            assertEquals("main", git.branches(dir.absolutePath).current)

            val doc = (dev.fonebrew.domain.project.DocumentSession.open(ws, "a.txt", container.draftJournal(rec))
                as dev.fonebrew.domain.project.DocumentSession.Companion.Opened.Ok).session
            doc.setText("hello world\n")
            File(dir, "a.txt").writeText("changed elsewhere\n")
            assertTrue(doc.save() is dev.fonebrew.domain.project.SaveOutcome.Conflict)
            assertEquals("changed elsewhere\n", File(dir, "a.txt").readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    private companion object {
        const val ECHO_MODEL_ID = "echo-chatml"
        const val SEND_TEXT = "smokeping **render** check"
        const val LONG_WAIT_MS = 30_000L
    }
}
