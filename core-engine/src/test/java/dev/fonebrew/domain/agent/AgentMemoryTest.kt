package dev.fonebrew.domain.agent

import dev.fonebrew.domain.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentMemoryTest {
    private fun talk(rounds: Int, size: Int): List<AgentMessage> = buildList {
        add(AgentMessage(Role.SYSTEM, "rules")); add(AgentMessage(Role.USER, "the objective"))
        repeat(rounds) { i ->
            add(AgentMessage(Role.ASSISTANT, "<<<TOOL write_file>>>\npath: f$i\n---\n${"w".repeat(size)}\n<<<END>>>"))
            add(AgentMessage(Role.USER, ToolResultFormat.wrap("read_file", "f$i lines 1-9", true, "r".repeat(size)) + "\n"))
        }
    }

    @Test fun `a short run is left alone`() {
        val m = talk(3, 10)
        assertSame(m, AgentMemory.fit(m, 100_000).messages)
    }

    @Test fun `old results shrink to a line that names them, and the newest stays whole`() {
        val m = talk(5, 1_000)
        val f = AgentMemory.fit(m, 6_000)
        assertTrue(f.messages.sumOf { it.text.length } <= 6_000)
        assertEquals("the objective", f.messages[1].text)
        assertEquals(m.last(), f.messages.last())
        assertEquals(m[m.size - 2], f.messages[f.messages.size - 2])
        assertTrue(f.leftOut.first().startsWith("read_file ok f0"))
        assertTrue(f.messages[3].text.contains("read_file ok f0") && !f.messages[3].text.contains("rrrr"))
        assertTrue(f.messages[2].text.contains("path: f0") && !f.messages[2].text.contains("wwww"))
    }

    @Test fun `when even that is too much, whole early steps go and the model is told`() {
        val f = AgentMemory.fit(talk(60, 300), 4_000)
        assertTrue(f.messages.sumOf { it.text.length } <= 4_100)
        assertTrue(f.messages[1].text.contains("steps are left out"))
        assertEquals(Role.ASSISTANT, f.messages[2].role)
    }

    @Test fun `the limits follow what the model can hold`() {
        val small = AgentBudgets().fitting(4_096)
        assertEquals(1_024, small.maxStepOutputTokens)
        assertTrue(small.maxPromptChars in 9_000..9_300)
        assertTrue(small.maxResultBytes < 4_000)
        assertEquals(4_000, AgentBudgets().fitting(200_000).maxStepOutputTokens)
    }
}
