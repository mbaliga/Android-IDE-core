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
}
