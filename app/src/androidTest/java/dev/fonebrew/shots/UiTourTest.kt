package dev.fonebrew.shots

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.asystemofcells.interactionmode.InteractionMode
import dev.fonebrew.FonebrewApp
import dev.fonebrew.ui.MainActivity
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
        Thread.sleep(700)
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
        byLabel(label).performClick()
        runCatching { compose.waitForIdle() }
    }

    private fun back() {
        shell("input keyevent 4")
        Thread.sleep(500)
    }

    @Test
    fun tour() {
        shell("mkdir -p $DIR")
        container.sessionStore.setOnboardingDone()
        container.sessionStore.setSpatialMapSeen(true)
        container.interactionMode.setMode(InteractionMode.ASOC)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        Thread.sleep(3_000)

        stop("01-chat") {}
        stop("02-conversations") { tap("Open chats") }
        back()
        stop("03-settings") { tap("Open settings") }
        for (t in listOf("Models", "Dev", "About")) stop("03-settings-${t.lowercase()}") { tap(t) }
        back()
        stop("04-product") { tap("Open project") }
        back()
        stop("05-develop") { tap("Open develop") }
        for (t in listOf("Files", "Project", "Hardware", "Agent", "Terminal", "Workbench", "Audit")) {
            stop("05-develop-${t.lowercase()}") { tap(t) }
        }
        back()
        stop("06-tree") { tap("Tree") }
        back()
        stop("07-loops") { tap("Open develop"); tap("Loops ▸") }
        back()
        container.interactionMode.setMode(InteractionMode.REGULAR)
        stop("08-regular-chat") {}
        assertTrue("only $taken screenshots taken", taken >= MIN_SHOTS)
    }

    private companion object {
        const val DIR = "/sdcard/Pictures/fonebrew-shots"
        const val MIN_SHOTS = 6
    }
}
