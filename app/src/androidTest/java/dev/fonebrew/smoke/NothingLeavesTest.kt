package dev.fonebrew.smoke

import android.content.Context
import android.net.TrafficStats
import android.os.Process
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * What the app sends, by Android's own count. The kernel counts every byte each app's id puts on the
 * network, whichever library sent it, so this doesn't rest on the app telling the truth about itself.
 *
 * What it proves: this build, on this emulator, doing the things below. Not every phone, and not what
 * other apps (Android's speech service, a browser) do. docs/network.md lists those.
 */
@RunWith(AndroidJUnit4::class)
class NothingLeavesTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private val container get() = (ApplicationProvider.getApplicationContext<Context>() as FonebrewApp).container

    private fun sent(): Long = TrafficStats.getUidTxBytes(Process.myUid())
    private fun received(): Long = TrafficStats.getUidRxBytes(Process.myUid())

    @After fun close() { scenario?.close() }

    private fun present(m: SemanticsMatcher) = compose.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(what: String, more: () -> String = { "" }, condition: () -> Boolean) = try {
        compose.waitUntil(30_000, condition)
    } catch (t: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("Timed out waiting for: $what. ${more()} On screen: ${words()}", t)
    }

    private fun words() = compose.onAllNodes(SemanticsMatcher("anything") { true }, useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() } }.joinToString(" | ") { it.text }.take(1500)

    private fun open(model: String) {
        container.sessionStore.setOnboardingDone()
        container.interactionMode.setMode(InteractionMode.REGULAR)
        container.sessionStore.setActiveModelId(model)
        container.sessionStore.setActiveLeafId(null)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("the chat box") { present(hasSetTextAction()) }
    }

    private fun send(text: String) {
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput(text)
        val button = hasContentDescription("Send") and hasClickAction()
        waitFor("Send") { present(button) }
        compose.onAllNodes(button).onLast().performClick()
    }

    @Test fun nothingIsSentUnlessItIsAskedFor() {
        assertTrue("Android gives no count here, so this proves nothing", sent() >= 0 && received() >= 0)
        assertEquals("bytes sent between installing the app and this test, the tour of its screens included", 0L, sentBeforeThis)
        val before = sent()

        open("echo-chatml")
        send("keep this to yourself")
        waitFor("an answer") { present(hasText("echo: keep this to yourself", substring = true)) }
        for ((label, marker) in listOf("Chats" to hasText("Starred"), "To-do" to hasText("Add a task"), "Develop" to hasText("Hardware"), "Settings" to hasText("General"))) {
            compose.onAllNodesWithContentDescription(label).onLast().performClick()
            waitFor(label) { present(marker) }
        }
        for (page in listOf("Models", "Dev", "About")) {
            compose.onAllNodes(hasText(page) and hasClickAction()).onLast().performClick()
            compose.waitForIdle()
        }
        // The page that tells the person about it, with the same number on it.
        val row = hasText("What leaves this phone") and hasClickAction()
        waitFor("the way to the list") { present(row) }
        compose.onAllNodes(row).onLast().performScrollTo().performClick()
        waitFor("Android's own count") { present(hasText("Android's own count")) }
        picture("11-what-leaves")
        Thread.sleep(5_000) // anything started in the background gets its chance

        assertEquals("bytes sent while chatting with a model on the phone and walking every room", 0L, sent() - before)

        // The counter counts: one small packet to the emulator's host shows up in it.
        DatagramSocket().use { it.send(DatagramPacket(ByteArray(64), 64, InetAddress.getByName("10.0.2.2"), 9)) }
        waitForCount("the counter missed a packet that was sent, so the zero above means nothing") { sent() > before }
    }

    @Test fun aCloudChatReachesOnlyTheChosenProvider() {
        val asked = CopyOnWriteArrayList<String>()
        val usual = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> { asked += uri.host; return listOf(Proxy.NO_PROXY) }
            override fun connectFailed(uri: URI, sa: SocketAddress, e: IOException) = Unit
        })
        val requests = CopyOnWriteArrayList<String>()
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
                    requests += head.toString() + String(body)
                    val events = "data: {\"choices\":[{\"delta\":{\"content\":\"heard in the cloud\"}}]}\n\ndata: [DONE]\n\n"
                    s.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: ${events.length}\r\nConnection: close\r\n\r\n$events".toByteArray())
                        flush()
                    }
                }
            }
        }
        val provider = CloudProvider("leaves-test", "Pretend", ProviderKind.OPENAI_COMPATIBLE, "http://127.0.0.1:${server.localPort}/v1", "pretend-1", 8192)
        try {
            container.providerStore.upsert(provider, "not-a-real-key")
            // Even with the cloud picked last time, a chat opens without it: the cloud is chosen, never resumed.
            open("cloud:${provider.id}")
            for (tap in listOf("No model yet", provider.displayName)) {
                val row = hasText(tap, substring = true) and hasClickAction()
                waitFor(tap) { present(row) }
                compose.onAllNodes(row).onLast().performClick()
            }
            waitFor("the chat, saying that this goes out") { present(hasText("A cloud model will answer", substring = true)) }
            send("for the cloud")
            waitFor("the provider's answer", { "Asked $asked, got ${requests.size} requests." }) { present(hasText("heard in the cloud", substring = true)) }
            assertTrue(requests.any { it.contains("for the cloud") && it.contains("Bearer not-a-real-key") })
            // A server on this phone is asked past any proxy, so it isn't on this list. Anyone else would be.
            assertEquals("who else was contacted", emptySet<String>(), asked.toSet() - "127.0.0.1")
        } finally {
            container.sessionStore.setActiveModelId("echo-chatml")
            container.providerStore.remove(provider.id)
            ProxySelector.setDefault(usual)
            server.close()
        }
    }

    private fun waitForCount(what: String, reached: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!reached()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(250) }
    }

    private fun picture(name: String) {
        compose.waitForIdle()
        Thread.sleep(1_000)
        val dir = "/sdcard/Pictures/fonebrew-shots"
        for (cmd in listOf("mkdir -p $dir", "screencap -p $dir/$name.png")) {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)).use { it.readBytes() }
        }
    }

    private companion object {
        /** Read when this class loads: everything sent since the app was installed, the tour of its screens included. */
        val sentBeforeThis = TrafficStats.getUidTxBytes(Process.myUid())
    }
}
