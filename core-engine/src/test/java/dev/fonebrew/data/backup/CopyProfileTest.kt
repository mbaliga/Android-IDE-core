package dev.fonebrew.data.backup

import dev.fonebrew.data.Note
import dev.fonebrew.data.Participant
import dev.fonebrew.data.docs.DocRecord
import dev.fonebrew.data.entity.TaskEntity
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.docs.DocKind
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.domain.tasks.TaskState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CopyProfileTest {
    private val full = CopyProfile(
        filesDir = "/data/user/0/dev.fonebrew.full/files", looks = mapOf("mode" to "DARK"), starred = setOf("r1"), archived = setOf("r2"),
        titles = mapOf("r1" to "Hampi"), projects = mapOf("r1" to "Trips"), notes = listOf(Note("n", "Remember", 5)),
        loops = listOf(Loop("l", "Weekly", "<x/>", LoopState.RETIRED, 1, 2, 3)),
        tasks = listOf(TaskEntity(id = "t", title = "Book", state = TaskState.DONE, orderKey = 1.5, dueAt = 9, tags = listOf("a"), createdAt = 1, updatedAt = 2, doneAt = 3)),
        council = listOf(Participant("p", "Skeptic", "Doubt", null, "", listOf(DocRef("ab12cd34", "Plan")), on = false)), documents = listOf(DocRecord("ab12cd34", "Plan", DocKind.PDF, 4, 900, 7, "original.pdf")),
    )

    @Test fun `a profile reads back as it was`() = assertEquals(full, CopyProfile.fromJson(full.toJson(1)))

    @Test fun `a loop that was running comes back as a draft`() {
        val p = CopyProfile(loops = listOf(Loop("l", "Weekly", state = LoopState.RUNNING)))
        assertEquals(LoopState.UNUSED, CopyProfile.fromJson(p.toJson(1)).loops.single().state)
    }

    @Test fun `the older export is still read, and reading it twice makes the same things`() {
        val old = """{"format":"fonebrew.export.v1","bookmarks":["r1"],"conversationTitles":{"r1":"Hampi"},
            "notes":[{"text":"Remember","updatedAt":5},{"updatedAt":6}],"loops":[{"name":"Weekly","state":"RUNNING","bpmn":"<x/>"}]}"""
        val p = CopyProfile.fromJson(old)
        assertEquals("Hampi", p.titles["r1"]); assertEquals(1, p.notes.size); assertEquals("<x/>", p.loops.single().bpmnXml)
        assertEquals(p, CopyProfile.fromJson(old))
    }

    @Test fun `a picture is found again in this app's own folder`() {
        val n = MessageNode(id = "a", parentId = null, role = Role.USER, content = "", createdAt = 0, metadata = mapOf("image" to "/old/files/images/a.png", "list" to """["\/old\/files\/attachments\/b.jpg"]""", "x" to "/older/files/c"))
        val m = n.movedFrom("/old/files", "/new/files").metadata
        assertEquals("/new/files/images/a.png", m["image"]); assertEquals("""["\/new\/files\/attachments\/b.jpg"]""", m["list"]); assertEquals("/older/files/c", m["x"])
        assertEquals(n, n.movedFrom("", "/new/files"))
    }

    @Test fun `the closing sentence says what came back`() {
        assertEquals("Everything in that copy is already here.", Brought(0, 0, 0, 0, 0, 0, 0).toString())
        assertEquals("Brought back 1 chat, 2 loops and 1 to-do.", Brought(1, 6, 2, 1, 0, 0, 0).toString())
        assertEquals("Brought back 3 messages.", Brought(0, 3, 0, 0, 0, 0, 0).toString())
        assertTrue(Brought(1, 1, 0, 0, 0, 0, 2).toString().endsWith("2 messages had no chat to belong to and stayed out."))
    }
}
