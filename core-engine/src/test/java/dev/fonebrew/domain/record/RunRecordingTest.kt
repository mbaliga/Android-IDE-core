package dev.fonebrew.domain.record

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentMessage
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentSession
import dev.fonebrew.domain.agent.AgentTurnSource
import dev.fonebrew.domain.agent.AgentWorkspace
import dev.fonebrew.domain.agent.BuiltinTools
import dev.fonebrew.domain.agent.ConsentGate
import dev.fonebrew.domain.agent.FakeRepo
import dev.fonebrew.domain.agent.SideEffect
import dev.fonebrew.domain.agent.ToolResult
import dev.fonebrew.domain.agent.ToolSpec
import dev.fonebrew.domain.agent.TurnLimits
import dev.fonebrew.domain.agent.TurnReply
import dev.fonebrew.domain.agent.TurnUsage
import dev.fonebrew.domain.curation.CompactedMessage
import dev.fonebrew.domain.curation.CompactionContract
import dev.fonebrew.domain.curation.MessageFate
import dev.fonebrew.domain.curation.Receipt
import dev.fonebrew.domain.loop.GraphRunResult
import dev.fonebrew.domain.loop.GraphStep
import dev.fonebrew.domain.loop.RecordedGatewayDecision
import dev.fonebrew.domain.loop.RunConfirmation
import dev.fonebrew.domain.loop.StepCost
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The real agent loop, a loop's result and a chat, each written down and read back. */
class RunRecordingTest {
    private val phone = ModelIdentity("small", null, Place.DEVICE)
    private val cloud = ModelIdentity("big", "anthropic", Place.CLOUD, "api.anthropic.com")

    private class Lines { val lines = ArrayList<String>(); val file get() = RunRecordFile.read(lines.asSequence()) }
    private fun Lines.recorder(kind: RunKind) = RunRecordWriter.begin(RunStart("r", kind, "t", app = "Fonebrew", startedAt = 0), { lines += it })
    private fun Lines.check(): RunRecord {
        val schema = LineSchema.load()
        for (l in lines) assertEquals(l, emptyList<String>(), schema.problems(l))
        return file.also { assertEquals(Chain.Whole, it.chain) }
    }

    private fun tool(name: String, vararg args: Pair<String, String>, body: String? = null) = buildString {
        append("<<<TOOL $name>>>\n"); args.forEach { append("${it.first}: ${it.second}\n") }
        if (body != null) append("---\n").append(body).append('\n')
        append("<<<END>>>")
    }

    private suspend fun agent(who: ModelIdentity, usage: TurnUsage?, vararg replies: String, budgets: AgentBudgets = AgentBudgets(), allow: Boolean = true): RunRecord {
        val out = Lines()
        val ws = AgentWorkspace(FakeRepo(mapOf("a.txt" to "one", "big.txt" to "x".repeat(5000))), budgets)
        val tools = BuiltinTools.registry(ws).register(ToolSpec("run_command", SideEffect.WRITE_LOCAL, "run", takesBody = true) { ToolResult.ok("ran", "2 passed") })
        val source = object : AgentTurnSource {
            var i = 0
            override suspend fun next(messages: List<AgentMessage>, limits: TurnLimits) = TurnReply(replies[minOf(i++, replies.size - 1)], usage)
        }
        val writing = AgentRunRecording(out.recorder(RunKind.AGENT), who, { "INR" }, object : AgentObserver {}, effectOf = { if (it == "run_command") "write_local" else null })
        val outcome = AgentSession(tools, source, budgets, gate = ConsentGate { allow }, observer = writing).run("go", emptyMap(), ws)
        writing.finish(outcome, ws.fetchedFiles)
        return out.check()
    }

    @Test fun an_agent_run_says_what_ran_who_allowed_it_and_what_the_model_saw() = runTest {
        val r = agent(phone, TurnUsage(100, 10, true, 0), tool("read_file", "path" to "a.txt"), tool("propose_change", "path" to "a.txt", body = "two"), tool("run_command", body = "./test"), tool("finish", "summary" to "done"))
        // Within a step: the answer, who allowed what, the tool, then what of its result the model was shown.
        assertEquals(listOf("model", "approval", "tool", "context"), r.entries.filter { it.step == 3L }.map { it.type })
        val turn = r.entries.first { it.type == "model" }
        assertEquals("device", turn.text("place")); assertEquals("counted", turn.text("tokens")); assertEquals("small", turn.text(RunFormat.REQUEST_MODEL))
        val asked = r.entries.single { it.type == "approval" }
        assertEquals("allowed_once", asked.text("decision")); assertEquals("write_local", asked.text("effect"))
        assertEquals("write_local", r.entries.last { it.type == "tool" && it.text(RunFormat.TOOL_NAME) == "run_command" }.text("effect"))
        val files = r.entries.filter { it.type == "file" }
        assertEquals(listOf("read", "proposed"), files.map { it.text("act") })
        assertEquals(Sha.hex("one"), files[1].text("before_sha256")); assertTrue(files[1].words("diff")!!.text!!.contains("+two"))
        assertEquals("finished", r.end!!.text("reason"))
        assertEquals(400L, (r.end!!.fields["totals"] as Map<*, *>).num("input_tokens"))
    }

    @Test fun a_refusal_is_on_the_record() = runTest {
        val r = agent(phone, null, tool("run_command", body = "rm"), tool("finish", "summary" to "x"), allow = false)
        assertEquals("refused", r.entries.single { it.type == "approval" }.text("decision"))
        assertEquals("refused", r.entries.first { it.type == "tool" }.text("status"))
        assertEquals("unknown", r.entries.first { it.type == "model" }.text("tokens"))
    }

    @Test fun what_the_model_did_not_get_to_see_is_on_the_record() = runTest {
        val short = agent(phone, null, tool("read_file", "path" to "big.txt"), tool("finish", "summary" to "x"), budgets = AgentBudgets(maxResultBytes = 1000))
        val cut = short.entries.first { it.type == "context" }
        assertEquals("shortened", cut.text("fate")); assertTrue(cut.number("bytes_before")!! > cut.number("bytes_after")!!)
    }

    @Test fun a_cloud_run_carries_its_price_and_where_it_went() = runTest {
        val r = agent(cloud, TurnUsage(100, 10, false, 4), tool("finish", "summary" to "x"))
        val t = r.entries.first { it.type == "model" }
        assertEquals("api.anthropic.com", t.text("server.address")); assertEquals("reported", t.text("tokens"))
        assertEquals(mapOf("source" to "price_list", "minor" to 4L, "currency" to "INR"), (t.fields["cost"] as Map<*, *>).mapValues { (_, v) -> if (v is Number) v.toLong() else v })
        val none = agent(cloud, TurnUsage(100, 10, true, null), tool("finish", "summary" to "x"))
        assertEquals("unknown", (none.entries.first { it.type == "model" }.fields["cost"] as Map<*, *>)["source"])
    }

    @Test fun a_loop_run_says_which_way_it_went_and_where_its_tools_reached() {
        val out = Lines()
        val writing = LoopRunRecording(out.recorder(RunKind.LOOP), { if (it == "big") cloud else phone }, { "INR" })
        writing.allowed(RunConfirmation(setOf("http_get"), setOf("example.org")))
        val steps = listOf(
            GraphStep(0, "n1", "Drafts", null, "draft", 10, 5, 20, estimated = true, cost = StepCost.Free),
            GraphStep(1, "n2", "tool:http_get", null, "page", toolId = "http_get", hosts = listOf("example.org"), truncated = true),
            GraphStep(2, "n3", "Checks", "big", "fine", 30, 6, 40, estimated = false, cost = StepCost.Unknown("no price is set for this model")),
        )
        steps.take(2).forEach(writing::step)
        writing.finish(GraphRunResult(steps, "hit step cap (3)", false, gatewayDecisions = listOf(RecordedGatewayDecision("g", "e1", "approved"))))
        writing.stopped() // too late to matter
        val r = out.check()
        assertEquals(listOf("run", "approval", "model", "tool", "context", "model", "choice", "end", "seal"), r.entries.map { it.type })
        assertEquals("allowed_for_run", r.entries[1].text("decision")); assertEquals("shortened", r.entries[4].text("fate"))
        assertEquals("cloud", r.entries[5].text("place")); assertEquals("limit", r.end!!.text("reason"))
    }

    @Test fun a_loop_that_failed_or_was_stopped() {
        fun reason(why: String) = Lines().let { o -> LoopRunRecording(o.recorder(RunKind.LOOP), { phone }, { null }).finish(GraphRunResult(emptyList(), why, false)); o.check().end!!.text("reason") }
        assertEquals("stopped", reason("cancelled")); assertEquals("error", reason("error: over the limit")); assertEquals("limit", reason("cost unknown - cannot enforce the money budget"))
    }

    @Test fun a_chat_says_what_later_answers_no_longer_saw() {
        val path = listOf(
            MessageNode("u1", null, Role.USER, "a long question", createdAt = 1), MessageNode("a1", "u1", Role.ASSISTANT, "a long answer", "small", 2),
            MessageNode("u2", "a1", Role.USER, "and?", createdAt = 3), MessageNode("a2", "u2", Role.ASSISTANT, "yes", "big", 4),
        )
        val how = CompactionContract.resolve("u1", null, null, isBookmarked = false, isOnVersionSpine = false)
        val receipt = Receipt(9, listOf(CompactedMessage("u1", MessageFate.GIST, how, "question"), CompactedMessage("a1", MessageFate.DROPPED, how, null)), 0, 0)
        val events = ChatRunRecord.events(path, emptyMap(), listOf(ChatRunRecord.Tidied("a1", receipt)), { if (it == "big") cloud else phone }, "INR")
        val out = Lines(); val w = out.recorder(RunKind.CHAT); events.forEach(w::record)
        val r = out.check()
        val changed = r.entries.filter { it.type == "context" && it.text("why") != null }
        assertEquals(listOf("summarised", "left_out"), changed.map { it.text("fate") }); assertEquals(listOf(2L, 2L), changed.map { it.step })
        assertEquals(listOf("device", "cloud"), r.entries.filter { it.type == "model" }.map { it.text("place") })
        assertEquals("1 left out, 1 shortened", RunRecordView({ m, _ -> "$m" }).facts(r).toMap()["Not all remembered"])
    }
}
