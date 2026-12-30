package dev.fonebrew.data.project

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentMode
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentSession
import dev.fonebrew.domain.agent.AgentTurnSource
import dev.fonebrew.domain.agent.AgentWorkspace
import dev.fonebrew.domain.agent.ConsentPolicy
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.cost.UsagePricing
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
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.domain.project.ProjectAgentRepo
import dev.fonebrew.domain.project.ProjectEditApplier
import dev.fonebrew.domain.project.ProjectGit
import dev.fonebrew.domain.project.ProjectWork
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.domain.project.WorkOrders
import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.template.TemplateId
import dev.fonebrew.data.AgentEngineTurnSource
import dev.fonebrew.inference.LlamaCppEngine
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The agent with a real model, of the size a phone holds, on small jobs with real tests. It runs only
 * where `FONEBREW_MODEL_FILE` names a model, with the app's own llama.cpp code built for that machine (see
 * `.github/workflows/agent-real-model.yml`), so the prompt, the grammar, the sampling and the engine are
 * the ones in the app. It reports how many jobs came out right. It never fails the build over a model's
 * answer: the number is the point.
 *
 * It says nothing about a phone's speed, heat or memory.
 */
class RealModelAgentTest {
    private class Job(val name: String, val objective: String, val test: String, val files: Map<String, String>)

    private val jobs = listOf(
        Job("Fix the practice project", PracticeProject.OBJECTIVE, PracticeProject.TEST_COMMAND, PracticeProject.files),
        Job(
            "Fix an off-by-one in Python", "The tests fail. Find the bug, fix it and commit.", "python3 -m unittest -q",
            mapOf(
                "pages.py" to "def page(items, number, size):\n    \"\"\"The items on page `number`, counting pages from 1.\"\"\"\n    start = number * size\n    return items[start:start + size]\n\n\ndef page_count(items, size):\n    return len(items) // size + 1\n",
                "test_pages.py" to "import unittest\nfrom pages import page, page_count\n\n\nclass Pages(unittest.TestCase):\n    def test_first_page(self):\n        self.assertEqual(page([1, 2, 3, 4, 5], 1, 2), [1, 2])\n\n    def test_last_page(self):\n        self.assertEqual(page([1, 2, 3, 4, 5], 3, 2), [5])\n\n    def test_count(self):\n        self.assertEqual(page_count([1, 2, 3, 4], 2), 2)\n        self.assertEqual(page_count([1, 2, 3], 2), 2)\n        self.assertEqual(page_count([], 2), 0)\n",
            ),
        ),
        Job(
            "Add a function its tests ask for", "Add the missing slugify function to text.py so that the tests pass, then commit.", "python3 -m unittest -q",
            mapOf(
                "text.py" to "def shout(words):\n    return words.upper() + \"!\"\n",
                "test_text.py" to "import unittest\nimport text\n\n\nclass Text(unittest.TestCase):\n    def test_shout(self):\n        self.assertEqual(text.shout(\"hi\"), \"HI!\")\n\n    def test_slugify(self):\n        self.assertEqual(text.slugify(\"Hello, World\"), \"hello-world\")\n        self.assertEqual(text.slugify(\"  Two   spaces \"), \"two-spaces\")\n        self.assertEqual(text.slugify(\"already-fine\"), \"already-fine\")\n",
            ),
        ),
        Job(
            "Change a rule in two files", "Orders of 50 or more should ship free, not 100 or more. Change it everywhere it is used, then commit.", "python3 -m unittest -q",
            mapOf(
                "shipping.py" to "FREE_FROM = 100\nPRICE = 5\n\n\ndef shipping(total):\n    if total >= FREE_FROM:\n        return 0\n    return PRICE\n",
                "message.py" to "from shipping import shipping\n\n\ndef message(total):\n    if shipping(total) == 0:\n        return \"Free shipping\"\n    return f\"Spend {100 - total} more for free shipping\"\n",
                "test_shop.py" to "import unittest\nfrom message import message\nfrom shipping import shipping\n\n\nclass Shop(unittest.TestCase):\n    def test_free(self):\n        self.assertEqual(shipping(50), 0)\n        self.assertEqual(shipping(49), 5)\n\n    def test_message(self):\n        self.assertEqual(message(60), \"Free shipping\")\n        self.assertEqual(message(30), \"Spend 20 more for free shipping\")\n",
            ),
        ),
        Job(
            "Write a script from its tests", "Write count.sh, which prints how many lines of the file it is given contain a word. test.sh shows how it is called. Then commit.", "sh test.sh",
            mapOf(
                "notes.txt" to "milk and bread\neggs\nmore milk\nMilk again\n",
                "test.sh" to "failed=0\ncheck() {\n  got=${'$'}(sh count.sh \"${'$'}1\" notes.txt)\n  if [ \"${'$'}got\" = \"${'$'}2\" ]; then echo \"ok: ${'$'}1 is on ${'$'}2 lines\"; else echo \"FAILED: ${'$'}1 should be on ${'$'}2 lines, but it said '${'$'}got'\"; failed=1; fi\n}\ncheck milk 3\ncheck eggs 1\ncheck tea 0\nexit ${'$'}failed\n",
            ),
        ),
    )

    @Test fun `how many jobs a real model finishes`() {
        val model = System.getenv("FONEBREW_MODEL_FILE")
        assumeTrue("no model to ask", !model.isNullOrBlank())
        val engine = LlamaCppEngine()
        val window = System.getenv("FONEBREW_MODEL_WINDOW")?.toInt() ?: 8192
        val rounds = System.getenv("FONEBREW_MODEL_ROUNDS")?.toInt() ?: 2
        runBlocking { engine.loadModel(model!!, window) }
        val spec = ModelSpec("m", "m", "m", window, engine.tokenizerId, TemplateId.PLAIN, Runtime.LOCAL_GGUF, modelPath = model)
        val out = StringBuilder("| Job | Try | Right | Committed | Ended | Steps | Time |\n|---|---|---|---|---|---|---|\n")
        // Written as it goes, so a slow run can be watched.
        val live = System.getenv("FONEBREW_MODEL_REPORT")?.let { File("$it.talk").apply { writeText("") } }
        val talk = object { fun append(s: String) { live?.appendText(s) ?: print(s) } }
        for (job in jobs) for (round in 1..rounds) {
            val dir = File(GitTestSupport.tempDir("real"), "p").also { it.mkdirs() }
            job.files.forEach { (p, t) -> File(dir, p).writeText(t) }
            val me = Identity("Phone User", "phone@example.test")
            val git = ProjectGit(GitClient(JvmFileSystem(), { error("no network") }))
            val started = System.currentTimeMillis()
            talk.append("\n===== ${job.name}, try $round\n")
            val line = runBlocking {
                git.initWithCommit(dir.path, "Start", me)
                File(dir, ".git/info").mkdirs(); File(dir, ".git/info/exclude").writeText("__pycache__/\n")
                val shell = CommandPort { _, command, _, _, wait ->
                    val p = ProcessBuilder("sh", "-c", command).directory(dir).redirectErrorStream(true).start()
                    val text = p.inputStream.bufferedReader().readText()
                    p.waitFor(wait.toLong(), TimeUnit.SECONDS)
                    CommandOutcome(if (p.exitValue() == 0) CommandOutcome.Kind.SUCCEEDED else CommandOutcome.Kind.FAILED, text.takeLast(4000))
                }
                val files = PrivateProjectWorkspace("p", dir)
                val budgets = AgentBudgets(maxSteps = AgentBudgets.DEFAULT_WORK_STEPS, maxContextBytes = 2_000_000, maxWallMs = 8 * 60_000).fitting(window)
                val view = AgentWorkspace(ProjectAgentRepo(files), budgets)
                val orders = WorkOrders(true, job.test, "termux", true, true, 60)
                val work = ProjectWork("p", dir.path, view, ProjectEditApplier(files, NoDrafts, saveOpenBuffers = true), git, shell, { me }, orders)
                val done = AgentSession(
                    work.registry(), listening(AgentEngineTurnSource(engine, spec, CancelToken(), priceFor = { UsagePricing.ON_DEVICE }), talk::append), budgets, ConsentPolicy(allowedForRun = orders.allowedTools),
                    observer = object : AgentObserver { override fun onEvent(event: RunEvent) { if (event is RunEvent.Check) talk.append("[app] ${event.detail?.text}\n") } },
                    mode = AgentMode.WORK, course = CourseWatch(RunWatcher(objective = job.objective)), oneCall = spec.isOnDevice,
                ).run(job.objective, emptyMap(), view, work.opening(job.objective))
                // Judged on the original tests, whatever the run did to them.
                job.files.filterKeys { it.startsWith("test") }.forEach { (p, t) -> File(dir, p).writeText(t) }
                val right = ProcessBuilder("sh", "-c", job.test).directory(dir).redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() == 0 }
                "| ${job.name} | $round | ${if (right) "yes" else "no"} | ${if (work.commits.isEmpty()) "no" else "yes"} | ${done.stop.label} | ${done.steps.size} | ${(System.currentTimeMillis() - started) / 1000} s |\n"
            }
            out.append(line); talk.append(line)
        }
        println(out)
        System.getenv("FONEBREW_MODEL_REPORT")?.let { File(it).writeText("$out") }
    }

    /** Facts about the engine itself, so these do fail: they don't hang on what a model happens to say. */
    @Test fun `the engine takes a long prompt, keeps to a grammar, and picks up where the last prompt ended`() {
        val model = System.getenv("FONEBREW_MODEL_FILE")
        assumeTrue("no model to ask", !model.isNullOrBlank())
        val engine = LlamaCppEngine()
        runBlocking {
            engine.loadModel(model!!, 8192)
            suspend fun ask(words: List<Pair<Role, String>>, p: SamplingParams): Pair<String, Long> {
                val at = System.nanoTime()
                val nodes = words.mapIndexed { i, (r, t) -> MessageNode("n$i", if (i == 0) null else "n${i - 1}", r, t, createdAt = 0) }
                return engine.generate(nodes, p).toList().joinToString("") { it.text } to (System.nanoTime() - at) / 1_000_000
            }
            // llama.cpp ends the whole process on more than 512 tokens at once; this is about 3,000.
            val long = (1..400).joinToString("\n") { "Line $it: the shop sold ${it * 7} apples." }
            val yesNo = SamplingParams(temperature = 0f, topK = 1, maxTokens = 8, grammar = "root ::= \"yes\" | \"no\"")
            assertTrue(engine.countTokens(long) > 2_000)
            val start = listOf(Role.SYSTEM to "Answer from the list.", Role.USER to "$long\n\nIs there a line 12?")
            val (first, slow) = ask(start, yesNo)
            assertTrue("it said $first", first in setOf("yes", "no"))
            val (second, quick) = ask(start + listOf(Role.ASSISTANT to first, Role.USER to "And a line 900?"), yesNo)
            assertTrue("it said $second", second in setOf("yes", "no"))
            assertTrue("the second answer read everything again: $slow ms, then $quick ms", quick * 3 < slow)
            // The same question on a fresh engine has to come out the same, or the kept words were wrong.
            engine.unload(); engine.loadModel(model, 8192)
            assertEquals(ask(start + listOf(Role.ASSISTANT to first, Role.USER to "And a line 900?"), yesNo).first, second)
            val bad = runCatching { ask(start, yesNo.copy(grammar = "root ::= nothing")) }
            assertTrue(bad.exceptionOrNull()?.message.orEmpty().contains("grammar"))
            println("engine: first $slow ms, then $quick ms")
        }
    }

    private object NoDrafts : DraftJournal {
        override fun put(draft: Draft) = true
        override fun get(path: String): Draft? = null
        override fun clear(path: String) = Unit
    }

    /** What the model is sent and what it says, written down as it happens; the turns themselves are the app's own. */
    private fun listening(turns: AgentTurnSource, say: (String) -> Unit) = AgentTurnSource { messages, limits ->
        val last = messages.last()
        say(if (messages.size == 2) "--- first message\n${last.text}\n" else "--- app\n${last.text}\n")
        turns.next(messages, limits).also { say("--- model (${it.usage?.outputTokens ?: 0} tokens)\n${it.text}\n") }
    }
}
