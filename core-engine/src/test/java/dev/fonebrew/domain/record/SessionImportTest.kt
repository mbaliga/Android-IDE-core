package dev.fonebrew.domain.record

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.record.sessions.ImportedSession
import dev.fonebrew.domain.record.sessions.NotASession
import dev.fonebrew.domain.record.sessions.SessionImport
import dev.fonebrew.domain.record.sessions.SessionLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Every session here is made up. Only the shapes follow what the tools write. */
class SessionImportTest {
    private fun read(vararg lines: String): ImportedSession = SessionImport.read(lines.joinToString("\n").byteInputStream())
    private inline fun <reified T : RunEvent> ImportedSession.all() = events.filterIsInstance<T>()
    private val ImportedSession.messages: List<MessageNode> get() {
        val lines = ArrayList<String>()
        RunRecordWriter.begin(start, { lines += it }).let { w -> events.forEach(w::record) }
        var n = 0
        return ChatFromRun.messages(RunRecordFile.read(lines.asSequence()), Long.MAX_VALUE) { "n${n++}" }
    }
    private val MessageNode.text get() = content

    // ---- Claude Code

    private fun cc(uuid: String, type: String, rest: String, more: String = "") =
        """{"parentUuid":null,"isSidechain":false,"userType":"external","cwd":"/home/me/kite","sessionId":"s-1","version":"2.0.60","gitBranch":"wind","type":"$type","uuid":"$uuid","timestamp":"2026-03-01T10:00:0${uuid.last()}.000Z"$more,"message":$rest}"""
    private fun asked(uuid: String, text: String, more: String = "") = cc(uuid, "user", """{"role":"user","content":"$text"}""", more)
    private fun reply(uuid: String, id: String, block: String, out: Int, more: String = "") = cc(
        uuid, "assistant",
        """{"model":"claude-test-1","id":"$id","type":"message","role":"assistant","content":[$block],"usage":{"input_tokens":3,"cache_creation_input_tokens":50,"cache_read_input_tokens":100,"output_tokens":$out}}""",
        ""","requestId":"req_1"$more""",
    )
    private fun result(uuid: String, of: String, text: String, more: String = "") =
        cc(uuid, "user", """{"role":"user","content":[{"tool_use_id":"$of","type":"tool_result","content":[{"type":"text","text":"$text"}]}]}""", more)

    private val claude = arrayOf(
        """{"type":"file-history-snapshot","messageId":"m","snapshot":{},"isSnapshotUpdate":false}""",
        """{"type":"summary","summary":"Kite goes up","leafUuid":"u9"}""",
        asked("u1", "Make the kite fly"),
        // One answer over three lines, each repeating the counts.
        reply("a2", "msg_1", """{"type":"thinking","thinking":"private"}""", 1),
        reply("a3", "msg_1", """{"type":"text","text":"I'll look first."}""", 40),
        reply("a4", "msg_1", """{"type":"tool_use","id":"t1","name":"Read","input":{"file_path":"/home/me/kite/tail.kt"}}""", 40),
        result("u5", "t1", "fun tail() = 1"),
        reply("a6", "msg_2", """{"type":"tool_use","id":"t2","name":"Write","input":{"file_path":"/home/me/kite/tail.kt","content":"fun tail() = 2"}}""", 12),
        result("u7", "t2", "ok", ""","toolUseResult":{"type":"update","originalFile":"fun tail() = 1"}"""),
        reply("a8", "msg_3", """{"type":"text","text":"It flies."}""", 5),
    )

    @Test fun a_claude_code_session_becomes_a_run() {
        val s = read(*claude)
        assertEquals("Claude Code", s.tool); assertEquals("2.0.60", s.start.appVersion)
        assertEquals("kite", s.start.project); assertEquals("wind", s.start.branch); assertEquals("Kite goes up", s.start.objective!!.text)
        val turns = s.all<RunEvent.ModelTurn>()
        assertEquals(3, turns.size)
        // Counted once however many lines the answer took, with cached input as input.
        assertEquals(listOf(153L, 40L, 100L), listOf(turns[0].inputTokens, turns[0].outputTokens, turns[0].cachedInputTokens))
        assertEquals("anthropic", turns[0].provider); assertEquals(Place.CLOUD, turns[0].place)
        assertEquals("I'll look first.", turns[0].output!!.text)
        assertEquals("the file gives no price, so neither does the record", CostSource.UNKNOWN, turns[0].cost.source)
        assertEquals(listOf("Read", "Write"), s.all<RunEvent.ToolUse>().map { it.name })
        assertEquals(listOf(ToolStatus.OK, ToolStatus.OK), s.all<RunEvent.ToolUse>().map { it.status })
        val files = s.all<RunEvent.FileTouch>()
        assertEquals(listOf(FileAct.READ, FileAct.MODIFIED), files.map { it.act })
        assertEquals(Sha.hex("fun tail() = 1"), files[1].beforeSha256); assertEquals(Sha.hex("fun tail() = 2"), files[1].afterSha256)
        assertEquals("not_recorded", s.all<RunEvent.Ended>().single().reason)
        assertFalse(s.events.toString().contains("private"))
    }

    @Test fun it_can_be_carried_on_as_a_chat() {
        val s = read(*claude)
        assertEquals(listOf(Role.USER, Role.ASSISTANT), s.messages.map { it.role })
        assertEquals("I'll look first.\n\n[Read] /home/me/kite/tail.kt\n\n[Write] /home/me/kite/tail.kt\n\nIt flies.", s.messages[1].text)
        assertEquals("Claude Code session s-1", s.messages[0].metadata[ChatFromRun.FROM_KEY]); assertEquals("claude-test-1", s.messages[1].metadata[ChatFromRun.MODEL_KEY])
        assertEquals("a chat: each message under the one before", listOf(null, "n0"), s.messages.map { it.parentId })
    }

    @Test fun what_was_summarised_is_said_and_the_chat_starts_from_the_summary() {
        val s = read(
            *claude,
            """{"parentUuid":null,"logicalParentUuid":"a8","sessionId":"s-1","type":"system","subtype":"compact_boundary","content":"Conversation compacted","timestamp":"2026-03-01T10:00:09.000Z","uuid":"c1","compactMetadata":{"trigger":"auto","preTokens":156579,"postTokens":9000}}""",
            asked("u0", "The kite flew.", ""","isCompactSummary":true,"isVisibleInTranscriptOnly":true"""),
            asked("v1", "Now land it"),
        )
        val history = s.all<RunEvent.ContextPart>().single { it.part == "history" }
        assertEquals(Fate.SUMMARISED, history.fate); assertEquals(156579L, history.tokensBefore); assertEquals(9000L, history.tokensAfter)
        assertEquals(listOf(Role.SYSTEM, Role.USER), s.messages.map { it.role })
        assertTrue(s.messages[0].text.endsWith("The kite flew."))
    }

    @Test fun helpers_are_in_the_record_and_not_in_the_chat() {
        val s = read(*claude, asked("h1", "Count the knots").replace("\"isSidechain\":false", "\"isSidechain\":true"), reply("h2", "msg_h", """{"type":"text","text":"Nine"}""", 2).replace("\"isSidechain\":false", "\"isSidechain\":true"))
        assertEquals("A helper", s.all<RunEvent.ModelTurn>().last().role)
        assertFalse(s.messages.any { "Nine" in it.text || "knots" in it.text })
    }

    @Test fun odd_lines_are_passed_over_and_counted() {
        val s = read(
            claude[2], "{\"cut off", "[1,2]", "\"text\"", """{"type":"user"}""", """{"type":"assistant","uuid":"q1","message":"not an object"}""",
            """{"type":"something-new","sessionId":"s-1","data":[]}""", claude[2], reply("a2", "msg_1", """{"type":"new_block","x":1},"loose",null""", 4), "", "   ",
        )
        assertEquals(3, s.unreadable)
        assertEquals("a repeated line counts once", 1, s.all<RunEvent.ContextPart>().size)
        assertEquals(1, s.all<RunEvent.ModelTurn>().size)
    }

    @Test fun a_failed_tool_and_one_that_never_answered() {
        val s = read(
            claude[2], reply("a2", "m", """{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"fly"}},{"type":"tool_use","id":"t2","name":"Edit","input":{"file_path":"a"}}""", 4),
            cc("u3", "user", """{"role":"user","content":[{"tool_use_id":"t1","type":"tool_result","content":"no wind","is_error":true}]}"""),
        )
        assertEquals(listOf(ToolStatus.ERROR, ToolStatus.UNKNOWN), s.all<RunEvent.ToolUse>().map { it.status })
        assertEquals("nothing is said to have changed", emptyList<RunEvent>(), s.all<RunEvent.FileTouch>())
    }

    @Test fun an_old_price_and_an_error_from_the_tool_itself() {
        val s = read(claude[2], reply("a2", "m", """{"type":"text","text":"hi"}""", 4, ""","costUSD":0.1234"""), reply("a3", "n", """{"type":"text","text":"API Error"}""", 0).replace("claude-test-1", "<synthetic>"))
        val t = s.all<RunEvent.ModelTurn>().single()
        assertEquals(Cost(CostSource.REPORTED, 12, "USD"), t.cost)
        assertEquals("API Error", s.all<RunEvent.Note>().last().text.text)
    }

    // ---- Codex

    private fun cx(type: String, payload: String, second: Int = 1) = """{"timestamp":"2026-08-10T20:05:%02d.101Z","type":"$type","payload":$payload}""".format(second)
    private val meta = cx("session_meta", """{"id":"c-1","timestamp":"2026-08-10T20:05:00Z","cwd":"/home/me/boat","cli_version":"0.130.0","model_provider":"openai","git":{"branch":"tide","commit_hash":"ab"}}""", 0)
    private val turn = cx("turn_context", """{"turn_id":"t","model":"gpt-test","cwd":"/home/me/boat","approval_policy":"on-request","sandbox_policy":{"type":"workspace-write"}}""")
    private fun tokens(input: Int, out: Int, total: Int) = cx(
        "event_msg",
        """{"type":"token_count","info":{"total_token_usage":{"input_tokens":$total,"output_tokens":1,"total_tokens":$total},"last_token_usage":{"input_tokens":$input,"cached_input_tokens":10,"output_tokens":$out,"total_tokens":${input + out}},"model_context_window":200000}}""",
    )
    private val codex = arrayOf(
        meta, turn,
        cx("response_item", """{"type":"message","role":"developer","content":[{"type":"input_text","text":"Be brief"}]}"""),
        cx("response_item", """{"type":"message","role":"user","content":[{"type":"input_text","text":"<environment_context>cwd</environment_context>"}]}"""),
        cx("response_item", """{"type":"message","role":"user","content":[{"type":"input_text","text":"Float the boat"}]}"""),
        cx("event_msg", """{"type":"user_message","message":"Float the boat"}"""),
        cx("response_item", """{"type":"reasoning","summary":[],"encrypted_content":"gAAAA"}"""),
        cx("response_item", """{"type":"function_call","name":"exec_command","arguments":"{\"cmd\":[\"bash\",\"-lc\",\"make float\"]}","call_id":"k1"}"""),
        tokens(120, 8, 120), tokens(120, 8, 120),
        cx("event_msg", """{"type":"exec_command_end","call_id":"k1","exit_code":2,"aggregated_output":"leak","duration":{"secs":1,"nanos":500000000}}"""),
        cx("response_item", """{"type":"function_call_output","call_id":"k1","output":"leak"}"""),
        cx("response_item", """{"type":"custom_tool_call","name":"apply_patch","input":"*** Begin Patch","call_id":"k2","status":"completed"}"""),
        tokens(200, 9, 320),
        cx("event_msg", """{"type":"patch_apply_end","call_id":"k2","success":true,"changes":{"/home/me/boat/hull.kt":{"type":"update","unified_diff":"-a\n+b"},"/home/me/boat/cork.kt":{"add":{"content":"cork"}}}}"""),
        cx("response_item", """{"type":"custom_tool_call_output","call_id":"k2","output":"{\"output\":\"Done\",\"metadata\":{\"exit_code\":0,\"duration_seconds\":0.1}}"}"""),
        cx("response_item", """{"type":"message","role":"assistant","content":[{"type":"output_text","text":"It floats."}],"phase":"final"}"""),
        tokens(220, 5, 540),
    )

    @Test fun a_codex_session_becomes_a_run() {
        val s = read(*codex)
        assertEquals("Codex", s.tool); assertEquals("boat", s.start.project); assertEquals("tide", s.start.branch)
        assertEquals("Float the boat", s.start.objective!!.text)
        val turns = s.all<RunEvent.ModelTurn>()
        assertEquals("the same count sent twice is one answer", listOf(120L, 200L, 220L), turns.map { it.inputTokens })
        assertEquals("openai", turns[0].provider); assertEquals("gpt-test", turns[0].model); assertEquals(Place.CLOUD, turns[0].place)
        val tools = s.all<RunEvent.ToolUse>()
        assertEquals(listOf(2, 0), tools.map { it.exitCode }); assertEquals(listOf(ToolStatus.ERROR, ToolStatus.OK), tools.map { it.status })
        assertEquals(1500L, tools[0].durationMs); assertEquals("Done", tools[1].result!!.text)
        val files = s.all<RunEvent.FileTouch>()
        assertEquals(listOf(FileAct.MODIFIED, FileAct.CREATED), files.map { it.act }); assertEquals(Sha.hex("cork"), files[1].afterSha256)
        assertTrue(s.all<RunEvent.Note>().any { it.text.text == "Asks for approval: on-request, sandbox: workspace-write" })
        assertEquals(listOf("Float the boat", "[exec_command] make float\n\n[apply_patch] *** Begin Patch\n\nIt floats."), s.messages.map { it.text })
    }

    @Test fun codex_compaction_and_newer_usage_records() {
        val s = read(
            *codex, cx("compacted", """{"message":"The boat floats.","replacement_history":[{"type":"message","role":"user","content":[{"type":"input_text","text":"Float the boat"}]}]}"""),
            cx("event_msg", """{"type":"context_compacted"}"""),
            cx("response_item", """{"type":"message","role":"assistant","content":[{"type":"output_text","text":"Now sail."}]}"""),
            cx("token_usage_record", """{"response_id":"r9","usage":{"input_tokens":50,"cached_input_tokens":0,"output_tokens":6,"total_tokens":56}}"""), tokens(50, 6, 600),
        )
        assertEquals(1, s.all<RunEvent.ContextPart>().count { it.part == "history" })
        assertEquals(listOf(Role.SYSTEM, Role.ASSISTANT), s.messages.map { it.role })
        assertEquals(4, s.all<RunEvent.ModelTurn>().size); assertEquals(6L, s.all<RunEvent.ModelTurn>().last().outputTokens)
    }

    @Test fun the_first_codex_files_had_no_envelope() {
        val s = read(
            """{"id":"old","timestamp":"2025-07-01T00:00:00Z","instructions":null,"git":{"branch":"main"}}""", """{"record_type":"state"}""",
            """{"type":"message","role":"user","content":[{"type":"input_text","text":"Row"}]}""",
            """{"type":"local_shell_call","call_id":"z","status":"completed","action":{"type":"exec","command":["ls"]}}""",
            """{"type":"function_call_output","call_id":"z","output":"Exit code: 0\noar"}""",
        )
        assertEquals("Row", s.start.objective!!.text); assertEquals(0, s.all<RunEvent.ToolUse>().single().exitCode)
        assertEquals("[shell] ls", s.messages[1].text); assertEquals(Place.UNKNOWN, s.all<RunEvent.ModelTurn>().single().place)
        assertNull(s.all<RunEvent.ModelTurn>().single().inputTokens)
    }

    @Test fun codex_with_a_model_of_its_own_machine_cost_nothing_and_says_where() {
        val s = read(meta.replace("\"openai\"", "\"ollama\""), turn, *codex.drop(4).toTypedArray())
        assertEquals(Place.DEVICE, s.all<RunEvent.ModelTurn>()[0].place); assertEquals(Cost.FREE, s.all<RunEvent.ModelTurn>()[0].cost)
    }

    @Test fun a_session_with_only_the_screen_log_still_reads() {
        val s = read(meta, turn, cx("event_msg", """{"type":"user_message","message":"Anchor"}"""), cx("event_msg", """{"type":"agent_message","message":"Down"}"""))
        assertEquals(listOf("Anchor", "Down"), s.messages.map { it.text }); assertEquals(1, s.all<RunEvent.ModelTurn>().size)
    }

    // ---- Both

    @Test fun something_else_is_refused_in_plain_words() {
        for (t in listOf("", "hello\nthere", "{\"a\":1}", "[]")) try { SessionImport.read(t.byteInputStream()); fail(t) } catch (e: NotASession) { assertTrue(e.message!!.startsWith("That file isn't")) }
    }

    @Test fun a_line_too_long_to_hold_is_skipped_and_the_next_one_read() {
        val l = SessionLines(("{\"a\":1}\n{\"big\":\"" + "x".repeat(100_000) + "\"}\n{\"b\":2}").byteInputStream(), maxChars = 50_000)
        assertEquals(listOf(setOf("a"), setOf("b")), l.map { it.keys }); assertEquals(1, l.unreadable)
    }

    @Test fun an_import_written_out_fits_the_format() {
        val schema = LineSchema.load()
        for (s in listOf(read(*claude), read(*codex))) {
            val lines = ArrayList<String>()
            RunRecordWriter.begin(s.start, { lines += it }).let { w -> s.events.forEach(w::record) }
            for (l in lines) assertEquals(l, emptyList<String>(), schema.problems(l))
            val r = RunRecordFile.read(lines.asSequence())
            assertEquals(Chain.Whole, r.chain)
            assertTrue(RunRecordView({ m, _ -> "$m" }).facts(r).toMap()["Answered by"]!!.isNotEmpty())
        }
    }
}
