package dev.fonebrew.record

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.record.RunRecords
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.record.Chain
import dev.fonebrew.domain.record.ChatFromRun
import dev.fonebrew.domain.record.RunFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** A run out of this phone and into another, a chat into a run, and a session from elsewhere into a chat, on Android's own JSON and database. */
@RunWith(AndroidJUnit4::class)
class RunRecordsOnAndroidTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val container = (app as FonebrewApp).container

    @Test
    fun aChatBecomesARunThatOpensOnAnotherPhone() = runBlocking {
        val root = "rec-" + UUID.randomUUID()
        container.repository.insert(MessageNode(root, null, Role.USER, "Where is the नदी?\u2028Say it plainly", createdAt = 1_000))
        container.repository.insert(MessageNode("$root-a", root, Role.ASSISTANT, "By the \"mill\" 🌊", "local:none", 2_000))
        val id = container.chatRecords.write(root, "Where is the river")!!
        val here = container.runRecords.open(id)!!
        assertEquals(Chain.Whole, here.chain)
        assertTrue(here.entries.any { it.type == RunFormat.MODEL && it.words("output")?.text == "By the \"mill\" 🌊" })

        val other = RunRecords(File(app.cacheDir, "other-${System.nanoTime()}"), { emptyList() })
        for (words in listOf(false, true)) {
            val file = ByteArrayOutputStream()
            container.runRecords.save(id, words, file)
            assertEquals(words, "mill" in file.toString("UTF-8"))
            other.delete(id)
            assertEquals(id, other.import(file.toByteArray().inputStream()).id)
            val there = other.open(id)!!
            assertEquals(Chain.Whole, there.chain)
            assertEquals(!words, there.contentsLeftOut)
        }
        container.runRecords.delete(id)
    }

    @Test
    fun aSessionFromAnotherToolCarriesOnAsAChat() = runBlocking {
        val lines = """{"type":"user","uuid":"1","sessionId":"s","cwd":"/a/kite","version":"2.0","isSidechain":false,"timestamp":"2026-03-01T10:00:00.000Z","message":{"role":"user","content":"Fly it"}}
            |{"type":"assistant","uuid":"2","sessionId":"s","isSidechain":false,"timestamp":"2026-03-01T10:00:02.000Z","message":{"id":"m","role":"assistant","model":"claude-test","content":[{"type":"text","text":"Up it goes"}],"usage":{"input_tokens":5,"output_tokens":2}}}""".trimMargin()
        val got = container.runRecords.import(lines.byteInputStream())
        assertEquals("Claude Code", got.from)
        val root = container.chatRecords.carryOn(got.id)!!
        val tree = container.repository.tree()
        val path = tree.pathToRoot(tree.descendToLeaf(root)!!)
        assertEquals(listOf("Fly it", "Up it goes"), path.map { it.content })
        assertEquals("Claude Code session s", path[0].metadata[ChatFromRun.FROM_KEY])
        assertFalse("it isn't said to be a model of this phone", path[1].modelId != null)
        container.runRecords.delete(got.id)
    }
}
