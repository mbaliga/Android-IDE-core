package dev.fonebrew.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.fonebrew.domain.builds.ArtifactDownloadException
import dev.fonebrew.domain.builds.ArtifactVerificationException
import dev.fonebrew.domain.builds.BuildArtifactStoreTest.Companion.REQUEST
import dev.fonebrew.domain.builds.BuildArtifactStoreTest.Companion.archive
import dev.fonebrew.domain.builds.BuildArtifactStoreTest.Companion.digest
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class BuildsRepoArtifactTest {
    @get:Rule val temp = TemporaryFolder()
    private val host = GitHost("id", "GitHub", GitHostKind.GITHUB, "", "owner", "repo", "main", "User", "user@example.com")

    @Test
    fun correlatedArchiveDownloadsThroughRedirectWithoutForwardingCredentials() = runTest {
        Fixture().use { test ->
            val repo = BuildsRepo(GitTransport(test.client)) { "fixture-token" }
            val stored = repo.retrieveArtifact(temp.newFolder(), host, REQUEST, test.client)
            assertEquals("demo.fap", stored.files.single().entry.name)
            assertEquals(1, test.downloads.get())
            assertEquals("Bearer fixture-token", test.apiCredential.get())
            assertNull(test.signedUrlCredential.get())
        }
    }

    @Test
    fun uncorrelatedRunAndExpiredOrDeniedArtifactDoNotWriteToAppStorage() = runTest {
        for (mode in listOf("wrong-run", "expired", "denied")) {
            Fixture(mode).use { test ->
                val files = temp.newFolder()
                val repo = BuildsRepo(GitTransport(test.client)) { "fixture-token" }
                val failure = runCatching { repo.retrieveArtifact(files, host, REQUEST, test.client) }.exceptionOrNull()
                when (mode) {
                    "wrong-run" -> assertTrue(failure is ArtifactVerificationException)
                    "expired" -> assertEquals(410, (failure as ArtifactDownloadException).httpStatus)
                    "denied" -> assertEquals(403, (failure as ArtifactDownloadException).httpStatus)
                }
                assertEquals(if (mode == "denied") 1 else 0, test.downloads.get())
                assertFalse(files.resolve("build-artifacts").exists())
            }
        }
    }

    private class Fixture(private val mode: String = "valid") : AutoCloseable {
        private val bytes = archive()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val downloads = AtomicInteger()
        val apiCredential = AtomicReference<String?>()
        val signedUrlCredential = AtomicReference<String?>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val original = chain.request()
            val local = original.url.newBuilder().scheme("http").host("127.0.0.1").port(server.address.port).build()
            chain.proceed(original.newBuilder().url(local).build())
        }.build()

        init {
            server.createContext("/") { request ->
                request.use { serve(it) }
            }
            server.start()
        }

        private fun serve(request: HttpExchange) {
            when (request.requestURI.path) {
                "/repos/owner/repo/actions/runs/42" -> {
                    val result = JSONObject().put("id", 42).put("workflow_id", 91)
                        .put("path", ".github/workflows/flipper-build.yml@main")
                        .put("actor", JSONObject().put("id", if (mode == "wrong-run") 15 else 12))
                        .put("repository", JSONObject().put("full_name", "owner/repo"))
                        .put("head_branch", "main").put("head_sha", REQUEST.dispatchHeadSha)
                        .put("display_title", "Fonebrew ${REQUEST.nonce} ${REQUEST.sourceSha}")
                        .put("event", "workflow_dispatch").put("run_attempt", 1)
                        .put("status", "completed").put("conclusion", "success")
                    request.respond(200, result.toString().encodeToByteArray())
                }
                "/repos/owner/repo/actions/runs/42/artifacts" -> {
                    val artifact = JSONObject().put("id", 7).put("size_in_bytes", bytes.size)
                        .put("expired", mode == "expired").put("digest", "sha256:${digest(bytes)}")
                        .put("workflow_run", JSONObject().put("id", 42))
                    request.respond(200, JSONObject().put("artifacts", JSONArray().put(artifact)).toString().encodeToByteArray())
                }
                "/repos/owner/repo/actions/artifacts/7/zip" -> {
                    downloads.incrementAndGet()
                    apiCredential.set(request.requestHeaders.getFirst("Authorization"))
                    if (mode == "denied") {
                        request.sendResponseHeaders(403, -1)
                    } else {
                        request.responseHeaders.set("Location", "http://localhost:${server.address.port}/signed")
                        request.sendResponseHeaders(302, -1)
                    }
                }
                "/signed" -> {
                    signedUrlCredential.set(request.requestHeaders.getFirst("Authorization"))
                    request.respond(200, bytes)
                }
                else -> request.sendResponseHeaders(404, -1)
            }
        }

        private fun HttpExchange.respond(status: Int, body: ByteArray) {
            sendResponseHeaders(status, body.size.toLong())
            responseBody.use { it.write(body) }
        }

        override fun close() {
            client.connectionPool.evictAll()
            server.stop(0)
        }
    }
}
