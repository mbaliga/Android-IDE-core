package dev.fonebrew.domain.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateFilesTest {
    @Test fun namesThatHoldKeys() {
        for (n in listOf(".env", "app/.env.production", "prod.env", "a/id_rsa", "x.pem", "release.jks", ".npmrc", "secrets.yml", "my-service-account.json", "local.properties", "config/credentials.json", "terraform.tfvars"))
            assertTrue(n, PrivateFiles.byName(n))
        for (n in listOf(".env.example", "env.sample", "README.md", "src/Token.kt", "SecretsManager.kt", "secret_santa.py", "keyboard.kt", "environment.ts", "credentials.template.json"))
            assertFalse(n, PrivateFiles.byName(n))
    }

    @Test fun onlyAKeyThatIsWrittenOutCounts() {
        assertTrue(PrivateFiles.byText("key = \"sk-abcdefghijklmnop1234\""))
        assertTrue(PrivateFiles.byText("-----BEGIN RSA PRIVATE KEY-----"))
        assertTrue(PrivateFiles.byText("\"password\": \"hunter2hunter2\""))
        for (t in listOf("val token = request.header(\"Authorization\")", "password = readLine()", "token: \"your-token-here\"", "secret = \"\${{ secrets.KEY1 }}\"", "apiKey = \"<paste your key 123>\""))
            assertFalse(t, PrivateFiles.byText(t))
    }

    @Test fun aSettingWithoutQuotesCountsAndAWordThatBeginsLikeAKeyDoesNot() {
        for ((p, t) in listOf(
            "application.properties" to "a=1\nspring.datasource.password=Tr0ub4dor3xyz99\n", "docker-compose.yml" to "  environment:\n    POSTGRES_PASSWORD: Tr0ub4dor3xyz99\n",
            "notes" to "aws_secret_access_key = wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPL3KEY", "run.sh" to "export API_KEY=abc123def456ghi", "a.kt" to "val k = \"sk-proj-abcd1234efgh5678ijkl\"",
        )) assertTrue(p, PrivateFiles.byText(t, p))
        for ((p, t) in listOf(
            "lib.rs" to "#[serde(skip_serializing_if = \"Option::is_none\")]", "a.css" to ".sk-loading-dots-animation1 {} .skeleton-loader-animation {}", "p.kt" to "fun skipWhitespaceAndComments() {}",
            "ci.yml" to "run: ./gradlew --skip-integration-tests\n  token: \${{ secrets.TOKEN1234 }}", "k8s.yaml" to "secretName: my-app-secret-v2\n", "a.py" to "password = settings1.password2", "conf.toml" to "token_limit = 128000\ntoken = changeme",
        )) assertFalse(p, PrivateFiles.byText(t, p))
    }

    @Test fun aFileIsAskedAboutOnceAndANoIsKept() = runBlocking {
        val asked = ArrayList<String>()
        val repo = PrivateFiles.guard(FakeFiles(mapOf(".env" to "K=1", "a.kt" to "fun a()", "b.env" to "K=2", "mine.env" to "K=3")), setOf("mine.env")) { p, _ -> asked += p; p == "b.env" }
        assertTrue(repo.read(".env") is RepoOutcome.Failed); assertTrue(repo.read(".env") is RepoOutcome.Failed)
        assertEquals(RepoOutcome.Ok("K=2"), repo.read("b.env")); assertEquals(RepoOutcome.Ok("fun a()"), repo.read("a.kt")); assertEquals(RepoOutcome.Ok("K=3"), repo.read("mine.env"))
        assertEquals(listOf(".env", "b.env"), asked)
    }

    private class FakeFiles(private val files: Map<String, String>) : AgentRepo {
        override suspend fun list(path: String) = RepoOutcome.Ok(files.keys.map { RepoEntry(it, it, false) })
        override suspend fun read(path: String) = files[path]?.let { RepoOutcome.Ok(it) } ?: RepoOutcome.Missing
    }

    @Test fun withoutAYesTheToolForgetsAndTheSummarySaysNothingOfIt() = runBlocking<Unit> {
        val key = "GITHUB_TOKEN=ghp_abcdefghijklmnopqrstuvwxyz0123456789"; var forgot = 0
        val tools = PrivateFiles.guardPrinted(
            ToolRegistry().register(ToolSpec("run_tests", SideEffect.WRITE_LOCAL, "", kind = dev.fonebrew.domain.drift.ActKind.TEST, forget = { forgot++ }) { ToolResult.error("did not run: words before\n$key", "did not run:\nwords before\n$key") }), "kept",
        ) { _, printed -> "yes" in printed }
        val args = (tools.validate(RawCall(0, "run_tests", emptyMap(), null)) as ToolRegistry.Validated.Ok).args
        val r = tools.get("run_tests")!!.execute(args)
        assertEquals(listOf("it ran", "kept", 1), listOf(r.summary, r.data, forgot))
    }

    @Test fun aKeyThatACommandPrintsWaitsForAYes() = runBlocking<Unit> {
        fun says(name: String, kind: dev.fonebrew.domain.drift.ActKind, words: String) = ToolSpec(name, SideEffect.WRITE_LOCAL, "", kind = kind) { ToolResult.ok("ran: $name", words) }
        val key = "GITHUB_TOKEN=ghp_abcdefghijklmnopqrstuvwxyz0123456789"
        val asked = ArrayList<String>(); var yes = false
        val tools = PrivateFiles.guardPrinted(
            ToolRegistry().register(says("run_command", dev.fonebrew.domain.drift.ActKind.COMMAND, key)).register(says("run_tests", dev.fonebrew.domain.drift.ActKind.TEST, "3 passed")).register(says("read_file", dev.fonebrew.domain.drift.ActKind.READ, key)), "kept",
        ) { tool, _ -> asked += tool; yes }
        val args = (tools.validate(RawCall(0, "run_command", emptyMap(), null)) as ToolRegistry.Validated.Ok).args
        assertEquals("kept", tools.get("run_command")!!.execute(args).data)
        assertEquals("3 passed", tools.get("run_tests")!!.execute(args).data)
        assertEquals("a file has its own guard", key, tools.get("read_file")!!.execute(args).data)
        yes = true
        assertEquals(key, tools.get("run_command")!!.execute(args).data)
        assertEquals(listOf("run_command", "run_command"), asked)
    }
}
