package dev.fonebrew.smoke

import android.content.Context
import android.net.ConnectivityManager
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.asystemofcells.interactionmode.InteractionMode
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.AgentChoices
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * The agent at work with the phone in airplane mode: it starts a project, sees its tests fail, fixes the
 * file, sees them pass and commits. The files, the shell and Git are Android's and the app's own. The one
 * thing made up is the model, a small server inside the test that says what a model would.
 *
 * So this proves the app's half with no network. That a model on a phone gives good enough answers is for
 * a real phone to show.
 */
@RunWith(AndroidJUnit4::class)
class WorksOfflineTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private val app get() = ApplicationProvider.getApplicationContext<Context>() as FonebrewApp
    private val container get() = app.container

    @After fun close() { scenario?.close(); shell("cmd connectivity airplane-mode disable") }

    private fun shell(cmd: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)).use { String(it.readBytes()) }

    private fun present(m: SemanticsMatcher) = compose.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()
    private fun words() = compose.onAllNodes(SemanticsMatcher("anything") { true }, useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { it.config.getOrElse(SemanticsProperties.Text) { emptyList() } }.joinToString(" | ") { it.text }.take(1500)

    private fun waitFor(what: String, m: SemanticsMatcher) = try {
        compose.waitUntil(60_000) { present(m) }
    } catch (t: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("Timed out waiting for: $what. The agent: ${container.projectAgentWork.state.value.let { "${it.status} ${it.steps.map { s -> s.calls }}" }}. On screen: ${words()}", t)
    }

    private fun tap(label: String) {
        val m = hasText(label, substring = true) and hasClickAction()
        waitFor(label, m)
        val node = compose.onAllNodes(m).onLast()
        runCatching { node.performScrollTo() }
        node.performClick()
        compose.waitForIdle()
    }

    private fun picture(name: String) {
        compose.waitForIdle(); Thread.sleep(800)
        shell("mkdir -p /sdcard/Pictures/fonebrew-shots"); shell("screencap -p /sdcard/Pictures/fonebrew-shots/$name.png")
    }

    private val script = listOf(
        "<<<TOOL read_file>>>\npath: price.sh\n<<<END>>>\n<<<TOOL run_tests>>>\n<<<END>>>",
        "<<<TOOL replace_in_file>>>\npath: price.sh\n---\necho \$((price - off))\n=======\necho \$((price - price * off / 100))\n<<<END>>>\n<<<TOOL run_tests>>>\n<<<END>>>",
        "<<<TOOL commit>>>\n---\nTake the discount off as a percentage\n<<<END>>>",
        "<<<TOOL finish>>>\nsummary: The discount came off as an amount. It now comes off as a percentage, and the tests pass.\n<<<END>>>",
    )

    @Test fun inAirplaneModeItFixesTestsAndCommits() {
        shell("cmd connectivity airplane-mode enable")
        val net = app.getSystemService(ConnectivityManager::class.java)
        val end = System.currentTimeMillis() + 30_000
        while (net.activeNetwork != null && System.currentTimeMillis() < end) Thread.sleep(250)
        assertNull("airplane mode is on, and there is still a network", net.activeNetwork)

        val heard = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { s ->
                    val input = s.getInputStream().buffered()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) { val b = input.read(); if (b < 0) break; head.append(b.toChar()) }
                    val size = Regex("(?i)content-length: *(\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                    val body = ByteArray(size); var n = 0
                    while (n < size) { val r = input.read(body, n, size - n); if (r < 0) break; n += r }
                    heard += String(body)
                    val delta = JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("delta", JSONObject().put("content", script[minOf(heard.size, script.size) - 1]))))
                    val events = "data: $delta\n\ndata: [DONE]\n\n".toByteArray()
                    s.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: ${events.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(events); flush()
                    }
                }
            }
        }
        val provider = CloudProvider("offline-test", "Stand-in", ProviderKind.OPENAI_COMPATIBLE, "http://127.0.0.1:${server.localPort}/v1", "stand-in-1", 16_384)
        try {
            container.providerStore.upsert(provider, "not-a-real-key")
            container.sessionStore.setOnboardingDone()
            // Android's own question about notices comes up when the agent starts, and would cover the app.
            container.sessionStore.askedToNotify = true
            container.sessionStore.setActiveModelId("echo-chatml")
            container.interactionMode.setMode(InteractionMode.REGULAR)
            container.gitAccessStore.setIdentity("Phone User", "phone@example.test")
            container.agentChoices.set(AgentChoices(works = true, withoutAsking = true, ownBranch = true, noSpendLimit = true))
            scenario = ActivityScenario.launch(MainActivity::class.java)
            waitFor("the chat box", hasSetTextAction())
            compose.onAllNodesWithContentDescription("Develop").onLast().performClick()
            tap("See the agent work")
            waitFor("the practice project's agent", hasText("What should it do?"))
            tap("Model")
            tap(provider.displayName)
            picture("44-agent-start")
            tap("Start")
            // On the phone alone the tests run with the app's own reach, so changed code is asked about, even without asking each time.
            waitFor("the question before changed code is tested", hasText("May it run the tests?"))
            assertTrue("it says what the tests can reach", present(hasText("your chats included", substring = true)))
            picture("45-agent-asks")
            tap("Allow")
            waitFor("the end of the run", hasText("The tests passed on what is there now", substring = true))
            picture("46-agent-done")

            assertTrue("it committed", present(hasText("Committed", substring = true)))
            val project = container.projectRegistry.projects.value.single { it.name == PracticeProject.NAME }
            val dir = container.projectRegistry.directoryOf(project)
            assertTrue(File(dir, "price.sh").readText().contains("price * off / 100"))
            runBlocking {
                assertEquals("Take the discount off as a percentage", container.projectGit.log(dir.path).first().subject)
                assertTrue(container.projectGit.status(dir.path).files.isEmpty())
                assertTrue(container.projectGit.status(dir.path).branch!!.startsWith("agent/"))
            }
            assertTrue(
                "the failing tests' own words didn't reach the model, which was asked ${heard.size} times: ${heard.map { it.length to it.takeLast(900) }}",
                heard[1].contains("FAILED: 200 with 25% off should be 150"),
            )
            assertNull("still no network at the end", net.activeNetwork)
            tap("Look at the changes")
            waitFor("the changes", hasText("price.sh", substring = true))
            picture("47-agent-changes")
        } finally {
            container.projectAgentWork.clear()
            container.projectRegistry.projects.value.filter { it.name == PracticeProject.NAME }.forEach { container.projectRegistry.remove(it.id) }
            container.agentChoices.set(AgentChoices())
            container.sessionStore.setActiveModelId("echo-chatml")
            container.providerStore.remove(provider.id)
            server.close()
        }
    }
}
