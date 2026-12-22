package dev.fonebrew.smoke

import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.WindowManager
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.asystemofcells.interactionmode.InteractionMode
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.PickUpStore
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** What only Android can show: a chat that leaves nothing behind, and a chat that comes back after Android closed the app. It sits in this package so that it runs after the picture tour, which needs an app nobody has opened yet. */
@RunWith(AndroidJUnit4::class)
class ChatsOnAndroidTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private val app get() = ApplicationProvider.getApplicationContext<Context>() as FonebrewApp
    private val container get() = app.container

    @Before fun ready() {
        container.sessionStore.setOnboardingDone()
        container.interactionMode.setMode(InteractionMode.REGULAR)
        container.sessionStore.setActiveModelId("echo-chatml")
        container.sessionStore.setActiveLeafId(null)
    }

    @After fun close() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { container.incognito.close() }
        scenario?.close()
        container.sessionStore.setActiveLeafId(null)
    }

    private fun shell(cmd: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)).use { String(it.readBytes()) }

    private fun waitFor(what: String, m: SemanticsMatcher) = try {
        compose.waitUntil(30_000) { compose.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
    } catch (t: androidx.compose.ui.test.ComposeTimeoutException) { throw AssertionError("Timed out waiting for: $what", t) }

    private fun tap(label: String) {
        val m = (hasText(label) or hasContentDescription(label)) and hasClickAction()
        waitFor(label, m)
        compose.onAllNodes(m).onLast().performClick()
        compose.waitForIdle()
    }

    private fun picture(name: String) {
        compose.waitForIdle(); Thread.sleep(800)
        shell("mkdir -p /sdcard/Pictures/fonebrew-shots"); shell("screencap -p /sdcard/Pictures/fonebrew-shots/$name.png")
    }

    private fun secure(): Boolean {
        var on = false
        scenario!!.onActivity { on = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
        return on
    }

    private val secret = "marmalade zeppelin"

    @Test fun anIncognitoChatLeavesNothingBehind() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("the chat box", hasSetTextAction())
        val before = runBlocking { container.repository.tree().allNodes().size to container.ledgerStore.entries().first().size }
        scenario!!.onActivity { container.openIncognito() }
        waitFor("the incognito chat", hasText("Incognito"))
        assertTrue("the screen can be captured", secure())

        val box = compose.onAllNodes(hasSetTextAction()).onLast()
        box.performClick()
        box.performTextInput(secret)
        compose.waitForIdle()
        // Android's own account of the box being typed in: the keyboard was asked not to learn.
        val options = Regex("imeOptions=0x([0-9a-fA-F]+)").findAll(shell("dumpsys input_method")).map { it.groupValues[1].toLong(16) }.toList()
        assertTrue("the keyboard was not asked to stop learning: $options", options.any { it and 0x1000000L != 0L })
        tap("Send")
        waitFor("the answer", hasContentDescription("Copy") and hasClickAction())
        scenario!!.onActivity { it.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) } // only so this can be photographed
        picture("46-incognito")

        tap("Close this incognito chat")
        tap("Close it")
        compose.waitUntil(10_000) { container.incognito.state.value == null }
        assertFalse("the rest of the app must be capturable again", secure())
        assertEquals("the tree and the usage record are as they were", before, runBlocking { container.repository.tree().allNodes().size to container.ledgerStore.entries().first().size })
        val found = app.dataDir.walkTopDown().filter { it.isFile && it.length() < 40_000_000 }
            .filter { f -> runCatching { String(f.readBytes(), Charsets.ISO_8859_1) }.getOrDefault("").let { secret in it || secret in it.replace("\u0000", "") } }.map(File::getPath).toList()
        assertEquals("its words are in the app's own files", emptyList<String>(), found)
    }

    @Test fun whatWasInHandComesBack() {
        val now = System.currentTimeMillis()
        runBlocking { if (container.repository.node("back-1") == null) container.repository.insert(MessageNode("back-1", null, Role.USER, "How long is the ferry?", createdAt = now)) }
        container.sessionStore.setActiveLeafId("back-1")
        container.pickUpStore.unfinished = PickUpStore.Unfinished("back-2", "back-1", "echo-chatml", "About forty minutes, and", now)

        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("the half-written answer", hasText("About forty minutes, and", substring = true))
        waitFor("the way to go on", hasText("Go on") and hasClickAction())
        assertNull(container.pickUpStore.unfinished)
        val box = hasSetTextAction()
        compose.onAllNodes(box).onLast().performTextInput("and the last one back")
        compose.waitForIdle()
        picture("47-picked-up")

        // Android takes the screen down and builds it again with what it saved.
        scenario!!.recreate()
        waitFor("the words after a rebuild", box and hasText("and the last one back"))
        // The task is gone altogether; only what the app wrote down is left.
        scenario!!.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("the words after a relaunch", box and hasText("and the last one back"))
        waitFor("the same chat", hasText("How long is the ferry?", substring = true))
        assertEquals("the half is kept once", 1, runBlocking { container.repository.tree().childrenOf("back-1").size })
    }
}
