// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.loops

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.loop.Ed25519
import dev.fonebrew.data.loop.LoopKeys
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopEvery
import dev.fonebrew.domain.loop.LoopPackageCodec
import dev.fonebrew.domain.loop.LoopSignature
import dev.fonebrew.domain.loop.LoopSigning
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.domain.loop.LoopTiming
import dev.fonebrew.domain.loop.ToolNodes
import dev.fonebrew.ui.loops.LoopQuestion
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.util.zip.ZipInputStream
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What only a real Android can show about loops: its key store, and a loop started without a hand on it. */
@RunWith(AndroidJUnit4::class)
class LoopsOnAndroidTest {
    private val app get() = ApplicationProvider.getApplicationContext<Context>()
    private val container get() = (app as FonebrewApp).container
    private val graph = BpmnGraph(
        "by-itself", "Look around",
        listOf(
            BpmnNode("start", BpmnNodeKind.START_EVENT, "Start", ext = mapOf("objective" to "See what is there")),
            BpmnNode("look", BpmnNodeKind.SERVICE_TASK, "Look", ext = ToolNodes.toExt("search_workspace", mapOf("query" to "scaffold"))),
            BpmnNode("end", BpmnNodeKind.END_EVENT, "Done"),
        ),
        listOf(BpmnEdge("a", "start", "look"), BpmnEdge("b", "look", "end")),
    )

    private fun until(what: String, seconds: Int = 40, holds: () -> Boolean) {
        repeat(seconds * 10) { if (holds()) return; Thread.sleep(100) }
        throw AssertionError("$what didn't happen. ${container.loopsByThemselves.of("by-itself")} ${container.loopRun.error}")
    }

    @Test
    fun aLoopIsSignedWithAKeyThatStaysOnThePhone() = runBlocking {
        val signer = LoopKeys(app).signer()
        val file = LoopPackageCodec.encode(LoopPackageCodec.ExportRequest(graph, "See what is there", "look", "1.0.0", "MIT", "Me", "1"), signer)
        val print = LoopSigning.fingerprint(signer.publicKey)
        assertEquals(LoopSignature.Holds(print), LoopPackageCodec.decode(file).signature(Ed25519))
        val again = LoopKeys(app)
        assertEquals("the same key the next time", print, again.mine())
        assertTrue(signer.publicKey.contentEquals(again.signer().publicKey))

        // Neither the key nor its lock goes along in a copy of everything.
        val copy = ByteArrayOutputStream()
        assertTrue(container.copyOfEverything.saveQuietly { copy })
        ZipInputStream(copy.toByteArray().inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val text = String(zip.readBytes(), Charsets.ISO_8859_1)
                assertFalse(e.name, "loop_keys" in e.name || "\"sealed\"" in text || "loop_keys" in text)
            }
        }
    }

    @Test
    fun aLoopStartsByItselfAndWaitsForAYes() {
        val now = System.currentTimeMillis()
        container.loopStore.save(Loop("by-itself", "Look around", BpmnArchive.write(graph), LoopState.UNUSED, now, now))
        val due = LocalDateTime.now().minusMinutes(2)
        container.workScope.launch {
            container.loopsByThemselves.set(
                LoopTiming("by-itself", "Look around", LoopEvery.ONCE, due.hour, due.minute, due.toLocalDate().toEpochDay()), since = now - 10 * 60_000,
            )
            // Android would get to it when it likes; the test doesn't wait for that.
            container.loopsByThemselves.look()
        }
        try {
            until("the question") { container.loopRun.question is LoopQuestion.Step }
            assertTrue("the notification asks", container.backgroundJobs.jobs.value.any { it.kind == "loop" && it.waiting })
            container.workScope.launch { container.loopRun.answer(true) }
            until("the end") { container.loopsByThemselves.of("by-itself")?.outcome == "Finished." }
            assertFalse("once means once", container.loopsByThemselves.of("by-itself")!!.on)
            assertEquals(listOf("look"), container.loopRun.steps.map { it.nodeId })
        } finally {
            container.workScope.launch { container.loopRun.stop(); container.loopsByThemselves.remove("by-itself"); container.loopStore.delete("by-itself") }
            until("tidying up") { container.loopStore.get("by-itself") == null }
        }
    }
}
