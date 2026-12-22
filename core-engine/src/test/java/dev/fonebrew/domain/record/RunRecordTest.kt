package dev.fonebrew.domain.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RunRecordTest {
    private val schema = LineSchema.load()
    private val start = RunStart(
        id = "r1", kind = RunKind.AGENT, title = "Agent on notes", objective = Words.of("Make the test pass"), app = "Fonebrew", appVersion = "1.0", startedAt = 1_766_000_000_000,
        project = "notes", branch = "main", limits = mapOf("max_steps" to 12L),
    )

    private fun written(clean: (String) -> String = { it }, build: (RunRecorder) -> Unit): List<String> {
        val lines = ArrayList<String>()
        var t = start.startedAt
        build(RunRecordWriter.begin(start, { lines += it }, { t += 1000; t }, clean))
        return lines
    }

    /** One of everything. */
    private fun full(clean: (String) -> String = { it }) = written(clean) { r ->
        r.record(RunEvent.ContextPart(1, "file", "a.kt", Fate.SHORTENED, bytesBefore = 9000, bytesAfter = 4000, why = "too long", text = Words.of("val a = 1")))
        r.record(RunEvent.ModelTurn(1, model = "qwen", place = Place.DEVICE, inputTokens = 100, outputTokens = 20, tokens = TokenSource.COUNTED, cost = Cost.FREE, output = Words.of("I'll run the tests")))
        r.record(RunEvent.Approval("run_command", "write_local", "body 12 bytes", ApprovalDecision.ALLOWED_ONCE, step = 1))
        r.record(RunEvent.ToolUse(1, "run_command", effect = "write_local", arguments = Words.of("./test"), status = ToolStatus.ERROR, result = Words.of("1 failed"), exitCode = 1, hosts = listOf("example.org")))
        r.record(RunEvent.ModelTurn(2, model = "big", provider = "openai", place = Place.CLOUD, host = "api.openai.com", inputTokens = 200, outputTokens = 30, tokens = TokenSource.REPORTED, cost = Cost(CostSource.PRICE_LIST, 7, "INR")))
        r.record(RunEvent.FileTouch("a.kt", FileAct.MODIFIED, Sha.hex("1"), Sha.hex("2"), Words.of("-1\n+2")))
        r.record(RunEvent.CommitMade("abc123", "main", Words.of("Fix")))
        r.record(RunEvent.Choice("a model", "qwen", "the router", listOf("qwen", "big"), Words.of("short job")))
        r.record(RunEvent.Check("staying on the job", CheckResult.NOT_RUN))
        r.record(RunEvent.Note(Words.of("hello")))
        r.record(RunEvent.Ended("finished", Words.of("done"), Words.of("Made it pass")))
    }

    @Test fun every_line_fits_the_schema() {
        val lines = full()
        assertEquals(13, lines.size)
        for (l in lines) assertEquals(l, emptyList<String>(), schema.problems(l))
        for (l in RunRecordFile.withoutContents(RunRecordFile.read(lines.asSequence()), lines.last())) assertEquals(l, emptyList<String>(), schema.problems(l))
    }

    @Test fun the_schema_notices_what_is_wrong() {
        val line = full()[2]
        assertTrue(schema.problems(line.replace("\"device\"", "\"moon\"")).isNotEmpty())
        assertTrue(schema.problems(line.replace("\"tokens\":\"counted\",", "")).isNotEmpty())
    }

    @Test fun reads_back_whole_with_totals_that_add_up() {
        val r = RunRecordFile.read(full().joinToString("\n"))
        assertEquals(Chain.Whole, r.chain)
        val t = r.end!!.fields["totals"] as Map<*, *>
        assertEquals(300L, t.num("input_tokens")); assertEquals(50L, t.num("output_tokens"))
        assertEquals(7L, t.num("cost_minor")); assertEquals("INR", t["currency"])
        assertEquals(1L, t.num("on_device")); assertEquals(1L, t.num("in_cloud"))
        assertEquals("I'll run the tests", r.entries[2].words("output")!!.text)
    }

    @Test fun a_changed_line_shows_and_says_where() {
        val lines = full()
        fun chain(l: List<String>) = RunRecordFile.read(l.asSequence()).chain
        assertEquals(Chain.Broken(6), chain(lines.toMutableList().also { it[4] = it[4].replace("\"exit_code\":1", "\"exit_code\":0") }))
        assertEquals(Chain.Broken(4), chain(lines.toMutableList().also { it.removeAt(3) }))
        assertEquals(Chain.Broken(4), chain(lines.toMutableList().also { it.add(3, "not json") }))
        assertEquals(Chain.Open, chain(lines.dropLast(1)))
    }

    @Test fun leaving_contents_out_leaves_no_words_behind() {
        val lines = full().toMutableList()
        val kept = RunRecordFile.withoutContents(RunRecordFile.read(lines.asSequence()), lines.last())
        val all = kept.joinToString("\n")
        for (word in listOf("Make the test pass", "I'll run the tests", "./test", "1 failed", "Made it pass", "hello", "short job", "val a", "body 12")) assertFalse(word, word in all)
        val r = RunRecordFile.read(all)
        assertEquals(Chain.Whole, r.chain)
        assertTrue(r.contentsLeftOut)
        assertEquals(Sha.hex(lines.last()), r.start!!.text("original_last_line_sha256"))
        // What it was made of can still be checked by whoever has the text.
        assertEquals(Sha.hex("Make the test pass"), r.start!!.words("objective")!!.sha256)
        assertEquals("a.kt", r.entries.first { it.type == RunFormat.FILE }.text("path"))
    }

    @Test fun unknown_fields_and_types_are_kept_when_read_and_dropped_when_contents_are() {
        val first = """{"seq":0,"at":"2027-01-01T00:00:00Z","type":"run","format":"fonebrew.run","version":"1.7","id":"x","kind":"agent","title":"t","app":{"name":"Other"},"contents":"included","mood":"secret plan","prev":"${"0".repeat(64)}"}"""
        val second = """{"seq":1,"at":"2027-01-01T00:00:01Z","type":"dream","about":"sheep","prev":"${Sha.hex(first)}"}"""
        val r = RunRecordFile.read("$first\n$second\n")
        assertEquals("secret plan", r.start!!.text("mood")); assertEquals("sheep", r.entries[1].text("about"))
        assertNull(r.problem)
        assertFalse(RunRecordFile.withoutContents(r, second).any { "secret plan" in it || "sheep" in it })
    }

    @Test fun a_later_major_version_still_opens_and_says_so() {
        val line = full()[0].replace("\"version\":\"1.0\",\"id\"", "\"version\":\"2.0\",\"id\"")
        assertTrue(RunRecordFile.read(line).problem!!.contains("newer"))
    }

    @Test fun another_file_is_not_a_record() {
        for (t in listOf("", "hello", "{}", "{\"type\":\"run\"}")) try { RunRecordFile.read(t); fail(t) } catch (_: RunRecordFile.NotARecord) {}
    }

    @Test fun secrets_never_reach_a_line_and_hashes_match_what_is_left() {
        val key = "sk-" + "a1B2".repeat(10)
        val lines = written(SecretRemover { listOf("hunter2-token") }) { r ->
            r.record(RunEvent.Note(Words.of("use hunter2-token and $key now")))
        }
        assertFalse(lines.any { "hunter2-token" in it || key in it })
        val w = RunRecordFile.read(lines.asSequence()).entries[1].words("text")!!
        assertEquals("use [secret removed] and [secret removed] now", w.text)
        assertEquals(Sha.hex(w.text!!), w.sha256)
    }

    @Test fun ordinary_text_is_not_taken_for_a_secret() {
        val text = "task-list ask-me sk-short disk-usage-of-a-long-directory-name-here"
        assertEquals(text, SecretRemover.SHAPES_ONLY(text))
    }

    @Test fun long_text_is_cut_but_hashed_whole_and_never_through_an_emoji() {
        val text = "x".repeat(9) + "😀" + "y".repeat(50)
        val w = Words.of(text, 10)
        assertEquals("x".repeat(9), w.text); assertTrue(w.cut)
        assertEquals(Sha.hex(text), w.sha256); assertEquals(text.toByteArray().size.toLong(), w.bytes)
    }

    @Test fun odd_characters_come_back_as_they_were() {
        val text = "a\"b\\c\nd\te\u0001f\u2028g नमस्ते 😀 \u007f"
        val lines = written { it.record(RunEvent.Note(Words.of(text))) }
        assertFalse(lines[1].contains('\n'))
        assertEquals(text, RunRecordFile.read(lines.asSequence()).entries[1].words("text")!!.text)
    }

    @Test fun a_line_that_cannot_be_written_stops_the_record_and_not_the_run() {
        var n = 0
        val w = RunRecordWriter.begin(start, { if (++n == 3) throw java.io.IOException("full") })
        repeat(5) { w.record(RunEvent.Note(Words.of("n$it"))) }
        assertTrue(w.failed); assertEquals(3, n)
    }

    @Test fun a_closed_record_can_be_added_to_and_closed_again() {
        val lines = full().toMutableList()
        RunRecordWriter.goOn("r1", lines.last(), { lines += it }, { start.startedAt })!!.apply { record(RunEvent.CommitMade("def")); seal() }
        val r = RunRecordFile.read(lines.asSequence())
        assertEquals(Chain.Whole, r.chain); assertEquals(15, r.entries.size)
    }

    @Test fun the_page_says_where_it_ran_what_it_cost_and_who_allowed_it() {
        val view = RunRecordView({ m, c -> "$c $m" })
        val r = RunRecordFile.read(full().asSequence())
        val facts = view.facts(r).toMap()
        assertEquals("this phone, once\napi.openai.com, once", facts["Answered by"])
        assertEquals("INR 7, by your price list", facts["Cost"])
        assertEquals("example.org", facts["Tools reached"])
        assertEquals("Its lines agree with each other", facts["This file"])
        val lines = view.lines(r)
        assertTrue(lines.any { it.title == "Allowed once" && it.detail == "run_command  ·  by a person  ·  body 12 bytes" })
        assertTrue(lines.any { it.title == "Used run_command" && it.detail!!.startsWith("failed  ·  exit 1  ·  reached example.org") })
        assertTrue(lines.any { it.title == "Shortened for the model" && it.detail!!.contains("8 KB became 3 KB") })
    }

    @Test fun an_unknown_cost_is_never_called_nothing() {
        val lines = written { r -> r.record(RunEvent.ModelTurn(1, place = Place.CLOUD)); r.record(RunEvent.Ended("finished")) }
        val facts = RunRecordView({ m, _ -> "$m" }).facts(RunRecordFile.read(lines.asSequence())).toMap()
        assertEquals("Unknown", facts["Cost"]); assertEquals("Not reported", facts["Tokens"])
    }

    /** The published example is made by this code, so the two can't drift apart. */
    @Test fun the_published_example_is_sound() {
        val text = LineSchema.file("docs/format/example.run.jsonl").readText()
        assertEquals(Chain.Whole, RunRecordFile.read(text).chain)
        for (l in text.trim().lines()) assertEquals(emptyList<String>(), schema.problems(l))
    }
}
