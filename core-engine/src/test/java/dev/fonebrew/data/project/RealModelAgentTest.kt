package dev.fonebrew.data.project

import dev.fonebrew.domain.Role
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentMessage
import dev.fonebrew.domain.agent.AgentMode
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentSession
import dev.fonebrew.domain.agent.AgentTurnSource
import dev.fonebrew.domain.agent.AgentWorkspace
import dev.fonebrew.domain.agent.ConsentPolicy
import dev.fonebrew.domain.agent.TurnLimits
import dev.fonebrew.domain.agent.TurnReply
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
import dev.fonebrew.domain.project.WorkOrders
import dev.fonebrew.domain.record.RunEvent
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * The agent with a real model, of the size a phone holds, on small jobs with real tests. It runs only
 * where `FONEBREW_MODEL_URL` points at a llama.cpp server on the same machine (see
 * `.github/workflows/agent-real-model.yml`), and it reports how many jobs came out right. It never fails
 * the build over a model's answer: the number is the point.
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
    )

    @Test fun `how many jobs a real model finishes`() {
        val url = System.getenv("FONEBREW_MODEL_URL")
        assumeTrue("no model server to ask", !url.isNullOrBlank())
        val window = System.getenv("FONEBREW_MODEL_WINDOW")?.toInt() ?: 8192
        val rounds = System.getenv("FONEBREW_MODEL_ROUNDS")?.toInt() ?: 2
        val out = StringBuilder("| Job | Try | Right | Committed | Ended | Steps | Time |\n|---|---|---|---|---|---|---|\n")
        val talk = StringBuilder()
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
                val budgets = AgentBudgets(maxSteps = AgentBudgets.DEFAULT_WORK_STEPS, maxContextBytes = 2_000_000, maxWallMs = 12 * 60_000).fitting(window)
                val view = AgentWorkspace(ProjectAgentRepo(files), budgets)
                val orders = WorkOrders(true, job.test, "phone", true, true, 60)
                val work = ProjectWork("p", dir.path, view, ProjectEditApplier(files, NoDrafts, saveOpenBuffers = true), git, shell, { me }, orders)
                val done = AgentSession(
                    work.registry(), server(url!!, talk), budgets, ConsentPolicy(allowedForRun = orders.allowedTools),
                    observer = object : AgentObserver { override fun onEvent(event: RunEvent) { if (event is RunEvent.Check) talk.append("[app] ${event.detail?.text}\n") } },
                    mode = AgentMode.WORK, course = CourseWatch(RunWatcher(objective = job.objective)),
                ).run(job.objective, emptyMap(), view)
                // Judged on the original tests, whatever the run did to them.
                job.files.filterKeys { it.startsWith("test") }.forEach { (p, t) -> File(dir, p).writeText(t) }
                val right = ProcessBuilder("sh", "-c", job.test).directory(dir).redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() == 0 }
                "| ${job.name} | $round | ${if (right) "yes" else "no"} | ${if (work.commits.isEmpty()) "no" else "yes"} | ${done.stop.label} | ${done.steps.size} | ${(System.currentTimeMillis() - started) / 1000} s |\n"
            }
            out.append(line); talk.append(line)
        }
        println(out); println(talk)
        System.getenv("FONEBREW_MODEL_REPORT")?.let { File(it).writeText("$out"); File("$it.talk").writeText("$talk") }
    }

    private object NoDrafts : DraftJournal {
        override fun put(draft: Draft) = Unit
        override fun get(path: String): Draft? = null
        override fun clear(path: String) = Unit
    }

    private fun server(url: String, talk: StringBuilder) = object : AgentTurnSource {
        private var told = 2
        override suspend fun next(messages: List<AgentMessage>, limits: TurnLimits): TurnReply {
            messages.lastOrNull()?.takeIf { it.role == Role.USER && messages.size > 2 }?.let { talk.append("--- app\n${it.text}\n") }
            val list = JSONArray()
            messages.forEach { list.put(JSONObject().put("role", if (it.role == Role.SYSTEM) "system" else if (it.role == Role.USER) "user" else "assistant").put("content", it.text)) }
            // The settings the phone uses for the agent.
            val s = dev.fonebrew.domain.SamplingParams()
            val body = JSONObject().put("messages", list).put("max_tokens", limits.maxOutputTokens).put("temperature", s.temperature.toDouble()).put("top_p", s.topP.toDouble()).put("top_k", s.topK).put("cache_prompt", true)
            val c = URI("$url/v1/chat/completions").toURL().openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.readTimeout = 600_000; c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            check(c.responseCode == 200) { "the server said ${c.responseCode}: ${c.errorStream?.bufferedReader()?.readText()?.take(300)}" }
            val text = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
            talk.append("--- model\n$text\n")
            return TurnReply(text)
        }
    }
}
