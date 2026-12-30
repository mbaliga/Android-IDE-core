package dev.fonebrew.data.project

import dev.fonebrew.domain.agent.AgentRunLog
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.CallStatus
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.agent.SessionOutcome
import dev.fonebrew.domain.agent.StepCall
import dev.fonebrew.domain.agent.StopReason
import dev.fonebrew.domain.agent.TurnUsage
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SuggestionFileTest {
    @get:Rule val folder = TemporaryFolder()

    private val changes = ChangeSet(listOf(FileChange("a/\"q\".txt", "line\r\n", "line\nmore\n"), FileChange("new.txt", "", "x"), FileChange("old.txt", "y", "")))
    private val steps = listOf(
        AgentStep(1, listOf(StepCall("read_file", "a.txt", CallStatus.OK, "3 lines")), TurnUsage(10, 5, estimated = false, costMinor = 7)),
        AgentStep(2, emptyList(), null, "it said nothing"),
        AgentStep(3, emptyList(), TurnUsage(1, 1, estimated = true, costMinor = null)),
    )
    private val log = AgentRunLog(
        EngineBadge("Big", cloud = true), "Tidy up", listOf("a.txt is in the context"),
        SessionOutcome(StopReason.SPEND_LIMIT, "used 7", steps, changes, "Did it", listOf("a.txt"), steps.fold(RunTotals()) { t, s -> t.plus(s.usage) }),
    )

    @Test fun `what was suggested comes back whole, with who suggested it and how`() {
        val whole = Suggestion("host-1", "Tidy \"up\"", "cloud:big", false, Suggestion.Made(changes, listOf("a.txt"), "Did it", log, "rec", 42))
        val at = File(folder.root, "deep/suggestion.json")
        SuggestionFile(at).write(whole)
        assertEquals(whole, SuggestionFile(at).read())
    }

    @Test fun `a run that was never finished reads as one`() {
        val s = Suggestion(null, "Tidy up", "m", true)
        assertEquals(s, SuggestionFile.decode(SuggestionFile.encode(s)))
    }

    @Test fun `changes are worth having without steps this version doesn't know`() {
        val json = SuggestionFile.encode(Suggestion(null, "x", "m", true, Suggestion.Made(changes, emptyList(), "", log, null, 1))).replace("SPEND_LIMIT", "SOMETHING_NEW")
        val made = SuggestionFile.decode(json).made
        assertNotNull(made); assertNull(made!!.log); assertEquals(changes, made.changes)
    }

    @Test fun `none, a damaged one and one that was put away all read as none`() {
        val at = File(folder.root, "s.json")
        val file = SuggestionFile(at)
        assertNull(file.read())
        at.writeText("{ half"); assertNull(file.read())
        file.write(Suggestion(null, "x", "m", true)); file.clear(); assertNull(file.read())
    }
}
