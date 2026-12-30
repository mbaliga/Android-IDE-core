package dev.fonebrew.domain.report

import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.loop.GraphStep
import dev.fonebrew.domain.record.FileAct
import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.RunKind
import dev.fonebrew.domain.record.RunRecordFile
import dev.fonebrew.domain.record.RunRecordWriter
import dev.fonebrew.domain.record.RunStart
import dev.fonebrew.domain.record.ToolStatus
import dev.fonebrew.domain.record.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerReportTest {
    @Test fun a_report_says_why_which_model_and_what_it_wrote() {
        assertEquals("Fonebrew output report\nWhy: Other\nModel: qwen\n\nBad words", AnswerReport.body("Other", "qwen", " Bad words\n"))
        assertFalse(AnswerReport.body("Other", null, "x").contains("Model"))
    }

    @Test fun a_picture_has_no_words_so_the_report_asks_for_it() {
        assertTrue(AnswerReport.body("Sexual content", "sd", "").contains("a picture, a video or a 3D object"))
    }

    @Test fun a_very_long_answer_is_cut_whole_and_says_so() {
        val body = AnswerReport.body("Other", null, "a".repeat(AnswerReport.MOST - 1) + "\uD83D\uDE00" + "b".repeat(9))
        assertTrue(body.length < AnswerReport.MOST + 300)
        assertTrue(body.contains("Only the start is here"))
        assertFalse(body.any { it.isSurrogate() })
    }

    @Test fun a_loop_reports_what_its_models_wrote_and_not_what_a_tool_brought() {
        val made = AnswerReport.ofSteps(
            listOf(
                GraphStep(0, "a", "Writer", "qwen", "First"), GraphStep(1, "t", "Fetch", null, "a page", toolId = "http"),
                GraphStep(2, "b", "Checker", "gemma", "Second"), GraphStep(3, "c", "Writer", "qwen", " "),
            ),
        )
        assertEquals("Writer:\nFirst\n\nChecker:\nSecond", made.words)
        assertEquals("qwen, gemma", made.model)
    }

    @Test fun an_agent_reports_its_words_and_its_changes() {
        val made = AnswerReport.ofChanges("I fixed it", ChangeSet(listOf(FileChange("a.kt", "one\n", "two\n"))), "qwen")
        assertTrue(made.words.startsWith("I fixed it")); assertTrue(made.words.contains("a.kt")); assertTrue(made.words.contains("+two"))
        assertEquals("", AnswerReport.ofChanges(null, ChangeSet(emptyList()), "qwen").words)
    }

    @Test fun a_kept_run_reports_only_what_the_models_wrote() {
        val lines = ArrayList<String>()
        val w = RunRecordWriter.begin(RunStart("r", RunKind.AGENT, "Tidy up", Words.of("my secret plan"), app = "Fonebrew", startedAt = 1), { lines += it })
        w.record(RunEvent.ContextPart(1, "file", "mine.txt", text = Words.of("my own file")))
        w.record(RunEvent.ModelTurn(1, model = "qwen", output = Words.of("Rude words")))
        w.record(RunEvent.ToolUse(1, "read", status = ToolStatus.OK, result = Words.of("tool words")))
        w.record(RunEvent.FileTouch("a.kt", FileAct.MODIFIED, diff = Words.of("+rude line")))
        w.record(RunEvent.Ended("finished", null, Words.of("All done")))
        val made = AnswerReport.ofRecord(RunRecordFile.read(lines.asSequence()))
        assertEquals("Rude words\n\na.kt\n+rude line\n\nAll done", made.words)
        assertEquals("qwen", made.model)
    }
}
