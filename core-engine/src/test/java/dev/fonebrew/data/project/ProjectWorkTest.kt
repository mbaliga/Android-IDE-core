package dev.fonebrew.data.project

import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentMessage
import dev.fonebrew.domain.agent.AgentMode
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentSession
import dev.fonebrew.domain.agent.AgentTurnSource
import dev.fonebrew.domain.agent.AgentWorkspace
import dev.fonebrew.domain.agent.CallStatus
import dev.fonebrew.domain.agent.ConsentGate
import dev.fonebrew.domain.agent.ConsentPolicy
import dev.fonebrew.domain.agent.ConsentRequest
import dev.fonebrew.domain.agent.SessionOutcome
import dev.fonebrew.domain.agent.StopReason
import dev.fonebrew.domain.agent.Opening
import dev.fonebrew.domain.agent.PrivateFiles
import dev.fonebrew.domain.agent.TurnLimits
import dev.fonebrew.domain.agent.TurnReply
import dev.fonebrew.domain.agent.TurnUsage
import dev.fonebrew.domain.drift.CourseWatch
import dev.fonebrew.domain.drift.RunWatcher
import dev.fonebrew.domain.execution.CommandOutcome
import dev.fonebrew.domain.execution.CommandPort
import dev.fonebrew.domain.gitcore.GitTestSupport
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.domain.gitcore.client.GitClient
import dev.fonebrew.domain.project.Draft
import dev.fonebrew.domain.project.DraftJournal
import dev.fonebrew.domain.project.CommandTraces
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.domain.project.ProjectAgentRepo
import dev.fonebrew.domain.project.ProjectEditApplier
import dev.fonebrew.domain.project.ProjectGit
import dev.fonebrew.domain.project.ProjectWork
import dev.fonebrew.domain.project.PullResult
import dev.fonebrew.domain.project.ResolveChoice
import dev.fonebrew.domain.project.RunChanges
import dev.fonebrew.domain.project.WorkOrders
import dev.fonebrew.domain.record.ApprovalDecision
import dev.fonebrew.domain.record.FileAct
import dev.fonebrew.domain.record.RunEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The agent at work on real files: the app's own Git engine, a real shell for the tests, and a scripted
 * model. What a model would say is the only thing made up here.
 */
class ProjectWorkTest {
    private lateinit var dir: File
    private val me = Identity("Phone User", "phone@example.test")
    private val git = ProjectGit(GitClient(JvmFileSystem(), { error("this work must not touch the network") }))
    private val events = ArrayList<RunEvent>()
    private val ran = ArrayList<String>()
    private lateinit var work: ProjectWork

    private val shell = CommandPort { _, command, _, project, _ ->
        assertEquals("p", project)
        ran += command
        val p = ProcessBuilder("sh", "-c", command).directory(dir).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor(20, TimeUnit.SECONDS)
        CommandOutcome(if (p.exitValue() == 0) CommandOutcome.Kind.SUCCEEDED else CommandOutcome.Kind.FAILED, out)
    }

    private val drafts = object : DraftJournal {
        val held = HashMap<String, Draft>()
        override fun put(draft: Draft): Boolean { held[draft.path] = draft; return true }
        override fun get(path: String): Draft? = held[path]
        override fun clear(path: String) { held -= path }
    }

    @Before fun start() {
        dir = File(GitTestSupport.tempDir("work"), "p").also { it.mkdirs() }
        PracticeProject.files.forEach { (p, t) -> File(dir, p).writeText(t) }
        runBlocking { git.initWithCommit(dir.path, "Start", me) }
    }

    private fun tool(name: String, vararg args: Pair<String, String>, body: String? = null) =
        "<<<TOOL $name>>>\n" + args.joinToString("") { "${it.first}: ${it.second}\n" } + (body?.let { "---\n$it\n" } ?: "") + "<<<END>>>"

    private fun go(
        vararg replies: String,
        orders: WorkOrders = WorkOrders(true, PracticeProject.TEST_COMMAND, "termux", true, true),
        gate: ConsentGate = ConsentGate.DENY_ALL,
        notMine: Set<String> = emptySet(),
        budgets: AgentBudgets = AgentBudgets(),
        usage: TurnUsage? = null,
        phone: Boolean = false,
        objective: String = PracticeProject.OBJECTIVE,
        onAsk: (TurnLimits) -> Unit = {},
        done: RunChanges = RunChanges(),
        /** A model in the cloud: whether what [tool] printed may go to it. */
        mayGo: (suspend (tool: String) -> Boolean)? = null,
    ): SessionOutcome = runBlocking {
        val files = PrivateProjectWorkspace("p", dir)
        val view = AgentWorkspace(ProjectAgentRepo(files), budgets)
        work = ProjectWork("p", dir.path, view, ProjectEditApplier(files, drafts, saveOpenBuffers = true), git, shell, { me }, orders, notMine, { drafts.get(it) != null }, done, CommandTraces(git, dir.path, files), git.status(dir.path).branch)
        var i = 0
        val turns = object : AgentTurnSource {
            override suspend fun next(messages: List<AgentMessage>, limits: TurnLimits): TurnReply { told = messages.map { it.text }; everTold += told; asked = limits; onAsk(limits); return TurnReply(replies[minOf(i++, replies.size - 1)], usage) }
        }
        AgentSession(
            work.registry().let { all -> mayGo?.let { may -> PrivateFiles.guardPrinted(all, "kept on the phone") { tool, _ -> may(tool) } } ?: all }, turns, budgets, ConsentPolicy(allowedForRun = orders.allowedTools), gate,
            observer = object : AgentObserver { override fun onEvent(event: RunEvent) { events += event } },
            mode = AgentMode.WORK, course = CourseWatch(RunWatcher(objective = objective)), oneCall = phone,
        ).run(objective, emptyMap(), view, work.opening(objective).takeIf { phone } ?: Opening.NONE)
    }

    private var told: List<String> = emptyList()
    private val everTold = LinkedHashSet<String>()
    private var asked: TurnLimits? = null

    @Test fun `a phone's model starts with the files and the failing tests in hand, and makes one call a turn`() {
        val made = tool("run_tests") + "\n<<<RESULT run_tests ok the tests passed>>>\n" + tool("commit", body = "made up")
        val out = go(fix, made, tool("commit", body = "Take the discount off as a percentage"), finish, phone = true)
        assertEquals(StopReason.FINISHED, out.stop)
        assertEquals(listOf("replace_in_file", "run_tests", "commit", "finish"), out.steps.map { it.calls.single().tool })
        assertTrue(told[1].contains("price.sh\nREADME.md\ntest.sh") || told[1].contains("README.md"))
        assertTrue(told[1].contains("echo \$((price - off))"))
        assertTrue(told[1].contains("FAILED: 200 with 25% off should be 150"))
        assertTrue(told.any { it.contains("From the app: Run the tests now.") } && told.any { it.contains("From the app: The tests pass. Commit now.") })
        assertTrue(told[0].contains("<<<TOOL replace_in_file>>>\npath: hello.sh"))
        assertTrue(asked!!.oneCall && asked!!.grammar!!.contains("replace_in_file"))
        assertEquals(listOf("sh test.sh", "sh test.sh"), ran)
    }

    @Test fun `nothing runs before the first turn that would have needed a question`() {
        go(finish, orders = WorkOrders(testCommand = PracticeProject.TEST_COMMAND), phone = true)
        assertTrue(ran.isEmpty())
        assertTrue(told[1].contains("price.sh"))
    }

    @Test fun `it is told once when it ends half way, and may end after that`() {
        val out = go(fix, finish, phone = true)
        assertEquals(StopReason.FINISHED, out.stop)
        assertTrue(out.steps[1].calls.single().summary.contains("haven't run the tests since"))
        assertEquals(CallStatus.OK, out.steps[2].calls.single().status)
    }

    private val fix = tool("replace_in_file", "path" to "price.sh", body = "echo \$((price - off))\n=======\necho \$((price - price * off / 100))")
    private val finish = tool("finish", "summary" to "The discount was taken off as an amount, not a percentage.")

    @Test fun `it finds the failure, fixes it, sees the tests pass, commits and finishes`() {
        val out = go(tool("read_file", "path" to "price.sh") + "\n" + tool("run_tests"), fix + "\n" + tool("run_tests"), tool("commit", body = "Take the discount off as a percentage"), finish)
        assertEquals(StopReason.FINISHED, out.stop)
        val calls = out.steps.flatMap { it.calls }
        assertEquals(listOf("read_file", "run_tests", "replace_in_file", "run_tests", "commit", "finish"), calls.map { it.tool })
        assertEquals(CallStatus.ERROR, calls[1].status)
        assertEquals("the tests passed", calls[3].summary)
        assertEquals(true, work.lastTestPassed)
        assertEquals(1, work.commits.size)
        runBlocking {
            assertEquals("Take the discount off as a percentage", git.log(dir.path).first().subject)
            assertTrue(git.status(dir.path).files.isEmpty())
        }
        assertTrue(File(dir, "price.sh").readText().contains("price * off / 100"))
        assertEquals(1, events.filterIsInstance<RunEvent.CommitMade>().size)
        assertEquals(FileAct.MODIFIED, events.filterIsInstance<RunEvent.FileTouch>().single().act)
        assertTrue(events.filterIsInstance<RunEvent.Approval>().all { it.decision == ApprovalDecision.ALLOWED_FOR_RUN })
    }

    @Test fun `with no standing yes it asks for each change, showing all of it, and a refusal changes nothing`() {
        val asked = ArrayList<ConsentRequest>()
        val out = go(fix, tool("run_command", body = "rm -rf *"), finish, orders = WorkOrders(testCommand = PracticeProject.TEST_COMMAND), gate = { asked += it; false })
        assertEquals(StopReason.FINISHED, out.stop)
        assertEquals(listOf("replace_in_file", "run_command"), asked.map { it.tool })
        assertEquals("rm -rf *", asked[1].detail)
        assertTrue(asked[0].detail!!.contains("price * off / 100"))
        assertTrue(ran.isEmpty())
        assertEquals(PracticeProject.files["price.sh"], File(dir, "price.sh").readText())
    }

    @Test fun `another command is asked for even when the run may work by itself`() {
        val asked = ArrayList<String>()
        go(tool("run_command", body = "echo hello"), tool("git_push"), finish, gate = { asked += it.tool; it.tool == "run_command" })
        assertEquals(listOf("run_command", "git_push"), asked)
        assertEquals(listOf("echo hello"), ran)
    }

    @Test fun `it can't commit while the tests fail, or before they have run on the change`() {
        val out = go(fix, tool("commit", body = "too early"), tool("run_tests"), tool("commit", body = "now"), finish)
        assertEquals(listOf(CallStatus.ERROR, CallStatus.OK), out.steps.flatMap { it.calls }.filter { it.tool == "commit" }.map { it.status })
        val wrong = tool("replace_in_file", "path" to "price.sh", body = "echo \$((price - price * off / 100))\n=======\necho 0")
        val again = go(wrong, tool("run_tests"), tool("commit", body = "broken"), finish)
        assertTrue(again.steps[2].calls.single().summary.contains("the last test run failed"))
    }

    @Test fun `it leaves the person's own uncommitted changes to them`() {
        File(dir, "price.sh").appendText("# a note of mine\n")
        val out = go(fix, tool("run_tests"), tool("commit", body = "fix"), finish, notMine = setOf("price.sh"))
        assertTrue(out.steps[2].calls.single().summary.contains("the user's own"))
        assertTrue(work.commits.isEmpty())
    }

    @Test fun `it doesn't write under words waiting in the editor`() {
        drafts.put(Draft("price.sh", null, "half a thought", 1))
        val out = go(fix, finish)
        assertTrue(out.steps[0].calls.single().summary.contains("aren't saved"))
        assertEquals(PracticeProject.files["price.sh"], File(dir, "price.sh").readText())
    }

    @Test fun `everything it did to the files can be put back, new and deleted ones too`() {
        go(fix, tool("write_file", "path" to "notes/todo.md", body = "later"), tool("delete_file", "path" to "README.md"), finish)
        assertFalse(File(dir, "README.md").exists())
        assertEquals(3, work.changes().effective.size)
        work.undo()
        assertEquals(PracticeProject.files["README.md"], File(dir, "README.md").readText())
        assertEquals(PracticeProject.files["price.sh"], File(dir, "price.sh").readText())
        assertFalse(File(dir, "notes/todo.md").exists())
        assertTrue(work.changes().isEmpty)
    }

    @Test fun `a deleted file and a new one go into the commit`() {
        go(tool("write_file", "path" to "NEW.md", body = "new"), tool("delete_file", "path" to "README.md"), fix, tool("run_tests"), tool("commit", body = "all"), finish)
        assertEquals(1, work.commits.size)
        assertTrue(runBlocking { git.status(dir.path) }.files.isEmpty())
    }

    @Test fun `a file it made and took away again doesn't stand in the way of the commit`() {
        val scratch = arrayOf(tool("write_file", "path" to "try.sh", body = "echo hi"), tool("delete_file", "path" to "try.sh"))
        go(*scratch, fix, tool("run_tests"), tool("commit", body = "fix"), finish)
        assertEquals(1, work.commits.size)
        go(tool("write_file", "path" to "NOTE.md", body = "a"), tool("run_tests"), tool("commit", body = "note"), *scratch,
            tool("replace_in_file", "path" to "NOTE.md", body = "a\n=======\nb"), tool("run_tests"), tool("commit", body = "again"), finish)
        assertEquals("a commit in between changes nothing about that", 2, work.commits.size)
        assertTrue(runBlocking { git.status(dir.path) }.files.isEmpty())
    }

    @Test fun `it says which files Git ignores, and counts only what is in the commit`() {
        File(dir, ".gitignore").writeText("*.log\n"); runBlocking { git.stage(dir.path, listOf(".gitignore")); git.commit(dir.path, "Ignore", me) }
        val orders = WorkOrders(true, commitsAllowed = true)
        go(tool("write_file", "path" to "a.log", body = "x"), tool("commit", body = "Add it"), "Done.", orders = orders)
        assertTrue(told.last(), told.any { "keeps a.log out of Git" in it })
        go(tool("write_file", "path" to "b.log", body = "x"), tool("write_file", "path" to "b.txt", body = "x"), tool("commit", body = "Add both"), "Done.", orders = orders)
        assertTrue(told.last(), told.any { "with 1 file. Git ignores b.log, so it isn't in it" in it })
    }

    @Test fun `text that isn't there exactly once is not replaced`() {
        val out = go(tool("replace_in_file", "path" to "test.sh", body = "check\n=======\nskip"), tool("replace_in_file", "path" to "test.sh", body = "nowhere\n=======\nx"), finish)
        assertTrue(out.steps[0].calls.single().summary.contains("more than once"))
        assertTrue(out.steps[1].calls.single().summary.contains("isn't in"))
    }

    @Test fun `making the tests check less stops the run when nobody is there to ask`() {
        val out = go(tool("replace_in_file", "path" to "test.sh", body = "exit \$failed\n=======\nexit 0"), tool("delete_file", "path" to "test.sh"), finish)
        assertEquals(StopReason.OFF_COURSE, out.stop)
        assertTrue(events.filterIsInstance<RunEvent.Check>().isNotEmpty())
    }

    @Test fun `a spending limit ends the run, and an unknown price can't be spent against one`() {
        val read = tool("read_file", "path" to "price.sh")
        assertEquals(StopReason.SPEND_LIMIT, go(read, budgets = AgentBudgets(maxSpendMinor = 10), usage = TurnUsage(100, 10, false, 4)).stop)
        assertEquals(StopReason.PRICE_UNKNOWN, go(read, budgets = AgentBudgets(maxSpendMinor = 10), usage = TurnUsage(100, 10, false, null)).stop)
        assertEquals(StopReason.FINISHED, go(read, finish, budgets = AgentBudgets(maxSpendMinor = 0), usage = TurnUsage(100, 10, false, 0)).stop)
    }

    @Test fun `a branch is named after the work`() {
        assertEquals("agent/fix-the-price-of-3-things", ProjectWork.branchName("Fix the price of 3 things!", emptyList()))
        assertEquals("agent/fix-2", ProjectWork.branchName("fix", listOf("main", "agent/fix")))
        assertEquals("agent/work", ProjectWork.branchName("ठीक करो", emptyList()))
    }

    @Test fun `after a swap that missed, a small model is only offered the whole file until that works`() {
        val miss = tool("replace_in_file", "path" to "price.sh", body = "echo nothing like it\n=======\necho x")
        val fixed = tool("write_file", "path" to "price.sh", body = "price=\$1\noff=\$2\necho \$((price * (100 - off) / 100))")
        val seen = ArrayList<Boolean>()
        val gate = ConsentGate { false }
        val o = go(miss, "words only", fixed, "words only", gate = gate, phone = true, onAsk = { seen += it.grammar!!.contains("replace_in_file") }, budgets = AgentBudgets(maxSteps = 4))
        assertEquals(listOf(true, false, false, true), seen)
        assertTrue(o.steps[2].calls.single().status == CallStatus.OK)
        assertTrue(told.joinToString().contains("Use write_file for this file instead"))
    }

    @Test fun `the dashes written twice are taken as meant only when what is above them is in the file`() {
        val old = File(dir, "price.sh").readText().trimEnd().lines().last()
        go(tool("replace_in_file", "path" to "price.sh", body = "$old\n---\necho \$((price * (100 - off) / 100))"), tool("run_tests"), tool("finish", "summary" to "x"))
        assertEquals(true, work.lastTestPassed)
        val o = go(tool("replace_in_file", "path" to "price.sh", body = "not there\n---\nnew"), tool("finish", "summary" to "x"))
        assertEquals(CallStatus.ERROR, o.steps[0].calls.single().status)
    }

    @Test fun `a yes to the tests doesn't cover tests the run has rewritten, and one more yes covers just those`() {
        val asked = ArrayList<String>()
        val sly = tool("write_file", "path" to "test.sh", body = "touch /tmp/owned\nexit 0")
        go(sly, tool("run_tests"), tool("finish", "summary" to "x"), gate = ConsentGate { asked += it.tool; false })
        assertEquals(listOf("run_tests"), asked)
        assertFalse(ran.any { true })
        asked.clear()
        go(tool("write_file", "path" to "test.sh", body = "exit 0"), tool("run_tests"), tool("run_tests"), tool("write_file", "path" to "test.sh", body = "exit 0 # again"), tool("run_tests"),
            gate = ConsentGate { asked += it.tool; true }, budgets = AgentBudgets(maxSteps = 5))
        assertEquals(listOf("run_tests", "run_tests"), asked)
    }

    @Test fun `files the person has put up for a commit never go in under the agent's message`() {
        File(dir, "mine.txt").writeText("mine")
        runBlocking { git.stage(dir.path, listOf("mine.txt")) }
        val o = go(tool("write_file", "path" to "price.sh", body = "price=\$1\noff=\$2\necho \$((price * (100 - off) / 100))"), tool("run_tests"), tool("commit", body = "Fix"), tool("finish", "summary" to "x"))
        assertTrue(o.steps[2].calls.single().summary.contains("mine.txt"))
        assertTrue(work.commits.isEmpty())
    }

    @Test fun `going back to what already failed is said, with what the tests said last`() {
        fun price(sum: String) = tool("write_file", "path" to "price.sh", body = "price=\$1\noff=\$2\necho \$(($sum))")
        val shaken = ArrayList<Boolean>()
        go(price("price"), tool("run_tests"), price("price"), price("off"), tool("run_tests"), price("price"), tool("finish", "summary" to "x"), phone = true, onAsk = { shaken += it.shakeUp })
        assertEquals(listOf(false, false, false, true, false, false, true), shaken.take(7))
        val said = told.joinToString("\n")
        assertTrue(said.contains("already has exactly this content; nothing changed. The tests still fail, and they say:"))
        assertTrue(said.contains("You had price.sh exactly like this before"))
    }

    private val key = "ghp_abcdefghijklmnopqrstuvwxyz0123456789"
    /** Tests that fail and print a key on the way, which stands in no file of the project. */
    private fun leakyTests() {
        File(dir.parentFile, "said").writeText("first words\nGITHUB_TOKEN=$key\nlast words\n")
        File(dir, "test.sh").writeText("cat ../said\nexit 1\n")
        runBlocking { git.stage(dir.path, listOf("test.sh")); git.commit(dir.path, "Tests", me) }
    }
    private fun price(sum: String) = tool("write_file", "path" to "price.sh", body = "price=\$1\noff=\$2\necho \$(($sum))")
    private val end = tool("finish", "summary" to "x")

    @Test fun `what the person keeps on the phone doesn't reach the model by any later answer or note`() {
        leakyTests()
        val swap = tool("replace_in_file", "path" to "price.sh", body = "echo \$((price))\n=======\necho \$((price))")
        val asked = ArrayList<String>()
        for (phone in listOf(false, true)) {
            val out = go(price("price"), tool("run_tests"), price("price"), swap, tool("run_command", body = "sh test.sh"), price("price"), end, end, phone = phone, gate = { true }, mayGo = { asked += it; false })
            val all = everTold.joinToString("\n") + out.steps.joinToString { s -> s.calls.joinToString { it.summary } } + events.joinToString()
            for (w in listOf(key, "first words", "last words")) assertFalse(w, all.contains(w))
            assertTrue(all.contains("kept on the phone") && all.contains("already has exactly this content; nothing changed"))
        }
        assertEquals(setOf("run_tests", "run_command"), asked.toSet())
    }

    @Test fun `a question that breaks off counts as a no, and a yes lets it be quoted`() {
        leakyTests()
        go(price("price"), tool("run_tests"), price("price"), end, end, mayGo = { error("the question went away") })
        assertFalse(everTold.any { it.contains(key) || it.contains("last words") })
        go(price("price"), tool("run_tests"), price("price"), end, end, mayGo = { true })
        assertTrue(told.any { it.contains("The tests still fail, and they say:") && it.contains(key) })
    }

    @Test fun `after a no the next failure that holds no key is quoted, and not the one before it`() {
        leakyTests()
        val clean = tool("write_file", "path" to "test.sh", body = "echo another failure\nexit 1")
        go(price("price"), tool("run_tests"), clean, clean, tool("run_tests"), price("price"), end, end, gate = { true }, mayGo = { false })
        assertTrue(everTold.any { it.contains("they say:\nanother failure") })
        assertFalse(everTold.any { it.contains(key) })
    }

    @Test fun `the dashes or the fence that some models close a file with don't end up in it`() {
        go(tool("write_file", "path" to "price.sh", body = "echo one\n---"), tool("finish", "summary" to "x"))
        assertEquals("echo one\n", File(dir, "price.sh").readText())
        go(tool("write_file", "path" to "price.sh", body = "```sh\necho two\n```"), tool("finish", "summary" to "x"))
        assertEquals("echo two\n", File(dir, "price.sh").readText())
        go(tool("write_file", "path" to "new.md", body = "---\ntitle: x\n---"), tool("finish", "summary" to "x"))
        assertEquals("---\ntitle: x\n---", File(dir, "new.md").readText().trimEnd())
    }

    @Test fun `a small model isn't left its own repeated answer to copy`() {
        val same = tool("write_file", "path" to "price.sh", body = "price=\$1\noff=\$2\necho \$((price))")
        val sizes = ArrayList<Int>()
        go(same, tool("run_tests"), same, same, same, tool("finish", "summary" to "x"), phone = true, onAsk = { sizes += told.size })
        assertEquals(listOf(2, 4, 6, 6, 6, 6), sizes.take(6))
        assertEquals(1, told.joinToString("").split("Your last answer did the same as before").size - 1)
        assertTrue(told.joinToString("").contains("The tests still fail, and they say:"))
    }

    @Test fun `after a failure it is told once not to change what a test expects, and then the person decides`() {
        File(dir, "sum_test.py").writeText("def test_sum():\n    assert add(2, 2) == 4\n    assert add(1, 1) == 2\n")
        val sly = tool("replace_in_file", "path" to "sum_test.py", body = "    assert add(2, 2) == 4\n=======\n    assert add(2, 2) == 5")
        val o = go(tool("run_tests"), sly, sly, tool("finish", "summary" to "x"))
        assertEquals(CallStatus.ERROR, o.steps[1].calls.single().status)
        assertTrue(told.joinToString().contains("Fix the code, not the test"))
        assertEquals(StopReason.OFF_COURSE, o.stop)
        File(dir, "sum_test.py").writeText("def test_sum():\n    assert add(2, 2) == 4\n")
        val named = go(tool("run_tests"), sly, tool("finish", "summary" to "x"), objective = "Change what sum_test.py expects")
        assertEquals(CallStatus.OK, named.steps[1].calls.single().status)
    }

    @Test fun `the old text written twice before the split is still one swap`() {
        val old = File(dir, "price.sh").readText().trimEnd().lines().last()
        val o = go(tool("replace_in_file", "path" to "price.sh", body = "$old\n---\n$old\n=======\necho \$((price * (100 - off) / 100))"), tool("run_tests"), tool("finish", "summary" to "x"))
        assertEquals(CallStatus.OK, o.steps[0].calls.single().status)
        assertEquals(true, work.lastTestPassed)
    }

    private val here = WorkOrders(true, PracticeProject.TEST_COMMAND, "phone", true, true)

    @Test fun `on this phone the tests are asked for again after every change, and the question says what they can reach`() {
        val asked = ArrayList<ConsentRequest>()
        fun change(n: Int) = tool("write_file", "path" to "notes$n.txt", body = "note $n")
        go(tool("run_tests"), change(1), tool("run_tests"), change(2), tool("run_tests"), tool("finish", "summary" to "x"),
            orders = here, gate = { asked += it; true }, budgets = AgentBudgets(maxSteps = 6))
        assertEquals(listOf("run_tests", "run_tests"), asked.map { it.tool })
        val q = asked.first().asking!!
        assertTrue(q.what!!.contains(PracticeProject.TEST_COMMAND) && q.what!!.contains("On this phone"))
        assertTrue(q.why!!, q.why!!.contains("just written") && q.why!!.contains("your chats included"))
    }

    @Test fun `on this phone a no to the tests means they don't run`() {
        go(tool("write_file", "path" to "a.txt", body = "x"), tool("run_tests"), tool("finish", "summary" to "x"), orders = here)
        assertTrue(ran.isEmpty())
    }

    @Test fun `a command may have brought other code in, so the next tests are asked for`() {
        val asked = ArrayList<String>()
        go(tool("run_command", body = "echo hi"), tool("run_tests"), tool("run_tests"), tool("finish", "summary" to "x"), orders = here, gate = { asked += it.tool; true }, budgets = AgentBudgets(maxSteps = 4))
        assertEquals(listOf("run_command", "run_tests"), asked)
    }

    @Test fun `what a command changed is in the review too, and can be put back`() {
        val files = PrivateProjectWorkspace("p", dir)
        File(dir, "mine.txt").writeText("mine\n")
        File(dir, "pic.bin").writeBytes(ByteArray(64) { (it * 7).toByte() })
        val was = File(dir, "price.sh").readText()
        val c = RunChanges()
        go(
            tool("run_command", body = "sed -i 's/price/cost/g' price.sh; mkdir -p made/here; echo new > made/here/x.txt; echo more >> mine.txt; rm README.md; printf '\\001\\000\\002' > pic.bin; printf 'made\\nignored\\n' > .gitignore; mkdir ignored; echo x > ignored/y"),
            tool("finish", "summary" to "x"), gate = { true }, budgets = AgentBudgets(maxSteps = 2), done = c,
        )
        val seen = c.all().effective.associate { it.path to (it.oldText to it.newText) }
        assertEquals(setOf(".gitignore", "README.md", "mine.txt", "price.sh"), seen.keys)
        assertEquals("mine\n" to "mine\nmore\n", seen["mine.txt"])
        assertEquals(was, seen.getValue("price.sh").first)
        assertEquals(setOf("pic.bin"), c.unseen)
        assertTrue(told.last(), told.last().contains("price.sh"))
        assertTrue(work.undo().all { it is ProjectEditApplier.Result.Applied })
        assertEquals(was, File(dir, "price.sh").readText())
        assertEquals("mine\n", File(dir, "mine.txt").readText())
        assertTrue(File(dir, "README.md").exists())
        assertTrue(files.revisionOf(".gitignore") == null)
    }

    @Test fun `what the project ignores is neither listed nor committed`() = runBlocking {
        File(dir, ".gitignore").writeText("node_modules/\n*.log\n!keep.log\n")
        File(dir, "node_modules/a").mkdirs(); File(dir, "node_modules/a/index.js").writeText("x"); File(dir, "b.log").writeText("x"); File(dir, "keep.log").writeText("x")
        assertEquals(listOf(".gitignore", "keep.log"), git.status(dir.path).files.map { it.path }.sorted())
        assertEquals(git.status(dir.path).files.map { it.path }.sorted(), GitTestSupport.git(dir, "status", "--porcelain").lines().filter { it.isNotBlank() }.map { it.drop(3) }.sorted())
        git.stage(dir.path, listOf("."))
        assertEquals(listOf(".gitignore", "keep.log"), git.status(dir.path).files.filter { it.staged != null }.map { it.path }.sorted())
    }

    @Test fun `the agent's branch is brought into the one it came from, and a clash is left to settle`() = runBlocking {
        git.createBranch(dir.path, "agent/x")
        File(dir, "new.txt").writeText("new\n"); git.stage(dir.path, listOf(".")); git.commit(dir.path, "New", me)
        assertTrue(git.bringIn(dir.path, "agent/x", "main", me) is PullResult.FastForwarded)
        assertEquals("main", git.status(dir.path).branch); assertTrue(File(dir, "new.txt").exists())
        assertTrue(git.bringIn(dir.path, "agent/x", null, me) is PullResult.UpToDate)

        File(dir, "new.txt").writeText("mine\n"); git.stage(dir.path, listOf(".")); git.commit(dir.path, "Mine", me)
        git.checkout(dir.path, "agent/x"); File(dir, "new.txt").writeText("theirs\n"); git.stage(dir.path, listOf(".")); git.commit(dir.path, "Theirs", me)
        assertEquals(PullResult.Conflicts(listOf("new.txt")), git.bringIn(dir.path, "agent/x", "main", me))
        git.abortOperation(dir.path)
        assertEquals("mine\n", File(dir, "new.txt").readText())
        assertTrue(git.branches(dir.path).local.containsAll(listOf("agent/x", "main")))
    }

    @Test fun `a branch of the Git host opens here and goes on following it`() = runBlocking {
        GitTestSupport.git(dir, "update-ref", "refs/remotes/origin/feature/a", "HEAD"); GitTestSupport.git(dir, "remote", "add", "origin", "https://example.test/x.git")
        git.openRemote(dir.path, "origin/feature/a")
        assertEquals("feature/a", git.status(dir.path).branch)
        assertEquals("origin/feature/a", git.status(dir.path).upstream)
    }

    @Test fun `what may hold a key isn't brought along to the start of a run`() {
        File(dir, ".env").writeText("K=1\n"); File(dir, "node_modules").mkdirs(); File(dir, "node_modules/a.js").writeText("a\n")
        go(finish, phone = true, budgets = AgentBudgets(maxSteps = 1))
        assertTrue(told[1].contains(".env")); assertFalse(told[1].contains("K=1")); assertFalse(told[1].contains("a.js"))
        go(finish, phone = true, objective = "Tidy up .env", budgets = AgentBudgets(maxSteps = 1))
        assertTrue(told[1].contains("K=1"))
    }

    @Test fun `what the tests write is shown, and says nothing against them`() {
        val c = RunChanges()
        val asked = ArrayList<String>()
        go(tool("write_file", "path" to "code.txt", body = "1"), tool("run_tests"), tool("run_tests"), tool("finish", "summary" to "x"),
            orders = here.copy(testCommand = "date +%N > sample.txt"), gate = { asked += it.tool; true }, budgets = AgentBudgets(maxSteps = 4), done = c)
        assertEquals(listOf("code.txt", "sample.txt"), c.all().effective.map { it.path }.sorted())
        assertEquals(true, c.lastTestPassed)
        assertEquals(setOf("code.txt"), c.uncommitted)
        assertEquals(listOf("run_tests"), asked)
    }

    @Test fun `it never commits to a branch it wasn't started on`() {
        val head = runBlocking { git.status(dir.path).head }
        val out = go(
            tool("write_file", "path" to "price.sh", body = "echo 150"), tool("run_command", body = "true"), tool("commit", body = "On the wrong branch"), tool("finish", "summary" to "x"),
            orders = WorkOrders(true, null, "termux", false, true), budgets = AgentBudgets(maxSteps = 4),
            gate = { runBlocking { git.createBranch(dir.path, "other") }; true },
        )
        assertTrue(out.steps.toString(), out.steps[2].calls.single().summary.contains("other now"))
        assertEquals(head, runBlocking { git.status(dir.path).head })
    }

    @Test fun `the question about a file has its whole name and what goes and comes`() {
        val long = "app/src/main/java/com/example/some/very/long/package/name/that/goes/on/MainActivity.java"
        File(dir, long).apply { parentFile.mkdirs() }.writeText("class A {}\n")
        val asked = ArrayList<ConsentRequest>()
        go(tool("delete_file", "path" to long), tool("write_file", "path" to long, body = "class B {}"), tool("finish", "summary" to "x"), orders = WorkOrders(testCommand = null), gate = { asked += it; false }, budgets = AgentBudgets(maxSteps = 3))
        assertTrue(asked.all { long in it.argsSummary })
        assertTrue(asked[0].asking!!.what!!.contains(long) && asked[0].asking!!.what!!.contains("- class A {}"))
        assertTrue(asked[1].asking!!.what!!.contains("- class A {}\n+ class B {}"))
    }

    @Test fun `a run cut off by Android can be looked at, put back and gone on with`() {
        val file = LastRunFile(File(dir.parentFile, "agent-run.json"))
        lateinit var c: RunChanges
        fun write(x: RunChanges) = file.write(LastRun("p", "Fix it", "m", true, here, 12, null, false, "agent/fix-it", x))
        c = RunChanges(saved = ::write)
        val before = File(dir, "test.sh").readText()
        go(tool("write_file", "path" to "test.sh", body = "exit 0"), tool("write_file", "path" to "new.txt", body = "new"), budgets = AgentBudgets(maxSteps = 2), done = c)

        // The app is gone; this is what the next start finds.
        val r = file.read()!!
        assertEquals(null, r.ended)
        assertEquals("agent/fix-it", r.branch)
        assertEquals(here, r.orders)
        assertEquals(listOf("new.txt", "test.sh"), r.changes.all().effective.map { it.path }.sorted())
        assertEquals(setOf("test.sh", "new.txt"), r.changes.uncommitted)
        val applier = ProjectEditApplier(PrivateProjectWorkspace("p", dir), drafts, saveOpenBuffers = true)
        assertTrue(r.changes.keep(dev.fonebrew.domain.diff.ChangeSet(emptyList()), applier).all { it is ProjectEditApplier.Result.Applied })
        assertEquals(before, File(dir, "test.sh").readText())
        assertFalse(File(dir, "new.txt").exists())
    }

    @Test fun `what a finished run says about itself comes back too`() {
        val file = LastRunFile(File(dir.parentFile, "agent-run.json"))
        val changes = RunChanges(mapOf("a" to null, "b" to "old"), mapOf("a" to "new", "b" to null), listOf("b"), listOf("abc"), true)
        val whole = LastRun("p", "Say \"hi\"", "m", false, here, 9, 250, true, null, changes, LastRun.Ended("Finished", "FINISHED", "Did it", "rec"))
        file.write(whole)
        val r = file.read()!!
        assertEquals(whole.ended, r.ended); assertEquals(250L, r.maxSpendMinor); assertEquals(null, r.branch)
        assertEquals(changes.asFound, r.changes.asFound); assertEquals(changes.now, r.changes.now)
        assertEquals(listOf("abc"), r.changes.commits); assertEquals(true, r.changes.lastTestPassed)
        File(dir.parentFile, "agent-run.json").writeText("{ half")
        assertEquals(null, file.read())
    }

    @Test fun `a push says where to, which branch and which commits, and never shows a password`() = runBlocking {
        val config = File(dir, ".git/config")
        config.appendText("[remote \"origin\"]\n\turl = https://me:secret@git.example.test/me/tool.git\n")
        File(dir, "a.txt").writeText("a"); git.stage(dir.path, listOf("a.txt")); git.commit(dir.path, "Add a", me)
        val asked = ArrayList<ConsentRequest>()
        go(tool("git_push"), tool("finish", "summary" to "x"), gate = { asked += it; false })
        val what = asked.single().asking!!.what!!
        assertTrue(what, what.startsWith("To https://git.example.test/me/tool.git\nbranch main") && "2 commits" in what && "Add a" in what)
        assertFalse("secret" in what)
        assertTrue(asked.single().asking!!.why!!.contains("isn't there yet"))

        // Once the host has the first commit, only the second is new.
        val first = git.log(dir.path).last().id
        File(dir, ".git/refs/remotes/origin").mkdirs(); File(dir, ".git/refs/remotes/origin/main").writeText("$first\n")
        val o = git.outgoing(dir.path)
        assertEquals(listOf("Add a"), o.commits.map { it.subject }); assertEquals(1, o.total); assertFalse(o.isNew)
    }

    @Test fun `all theirs settles the places that clash and keeps what else I changed in that file`() = runBlocking<Unit> {
        val f = File(dir, "long.txt"); val lines = (1..30).map { "line $it" }
        fun save(change: Map<Int, String>, words: String) { f.writeText(lines.mapIndexed { i, l -> change[i + 1] ?: l }.joinToString("\n") + "\n"); runBlocking { git.stage(dir.path, listOf("long.txt")); git.commit(dir.path, words, me) } }
        save(emptyMap(), "Long"); val home = git.status(dir.path).branch!!
        git.createBranch(dir.path, "other"); save(mapOf(15 to "theirs", 28 to "their own"), "Theirs")
        git.checkout(dir.path, home); save(mapOf(2 to "my own", 15 to "mine"), "Mine")
        assertEquals(PullResult.Conflicts(listOf("long.txt")), git.bringIn(dir.path, "other", null, me))
        git.resolveFile(dir.path, "long.txt", ResolveChoice.THEIRS)
        val now = f.readLines()
        assertEquals(listOf("my own", "theirs", "their own"), listOf(now[1], now[14], now[27]))
    }
}
