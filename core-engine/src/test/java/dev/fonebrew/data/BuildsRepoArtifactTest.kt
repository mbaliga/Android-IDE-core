package dev.fonebrew.data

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
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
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
        private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val downloads = AtomicInteger()
        val apiCredential = AtomicReference<String?>()
        val signedUrlCredential = AtomicReference<String?>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val original = chain.request()
            val local = original.url.newBuilder().scheme("http").host("127.0.0.1").port(server.localPort).build()
            chain.proceed(original.newBuilder().url(local).build())
        }.build()

        private val worker = Thread {
            while (!server.isClosed) {
                try {
                    server.accept().use { serve(it) }
                } catch (failure: SocketException) {
                    if (!server.isClosed) throw failure
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        private fun serve(socket: Socket) {
            socket.soTimeout = 3_000
            val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
            val target = input.readLine()?.split(' ')?.getOrNull(1)?.substringBefore('?') ?: return
            val headers = generateSequence(input::readLine).takeWhile { it.isNotEmpty() }
                .map { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }.toMap()
            when (target) {
                "/repos/owner/repo/actions/runs/42" -> {
                    val result = JSONObject().put("id", 42).put("workflow_id", 91)
                        .put("path", ".github/workflows/flipper-build.yml@main")
                        .put("actor", JSONObject().put("id", if (mode == "wrong-run") 15 else 12))
                        .put("repository", JSONObject().put("full_name", "owner/repo"))
                        .put("head_branch", "main").put("head_sha", REQUEST.dispatchHeadSha)
                        .put("display_title", "Fonebrew ${REQUEST.nonce} ${REQUEST.sourceSha}")
                        .put("event", "workflow_dispatch").put("run_attempt", 1)
                        .put("status", "completed").put("conclusion", "success")
                    socket.respond(200, result.toString().encodeToByteArray())
                }
                "/repos/owner/repo/actions/runs/42/artifacts" -> {
                    val artifact = JSONObject().put("id", 7).put("size_in_bytes", bytes.size)
                        .put("expired", mode == "expired").put("digest", "sha256:${digest(bytes)}")
                        .put("workflow_run", JSONObject().put("id", 42))
                    socket.respond(200, JSONObject().put("artifacts", JSONArray().put(artifact)).toString().encodeToByteArray())
                }
                "/repos/owner/repo/actions/artifacts/7/zip" -> {
                    downloads.incrementAndGet()
                    apiCredential.set(headers["authorization"])
                    if (mode == "denied") {
                        socket.respond(403)
                    } else {
                        socket.respond(302, location = "http://localhost:${server.localPort}/signed")
                    }
                }
                "/signed" -> {
                    signedUrlCredential.set(headers["authorization"])
                    socket.respond(200, bytes)
                }
                else -> socket.respond(404)
            }
        }

        private fun Socket.respond(status: Int, body: ByteArray = ByteArray(0), location: String? = null) {
            val reason = when (status) {
                200 -> "OK"
                302 -> "Found"
                403 -> "Forbidden"
                else -> "Not Found"
            }
            val headers = buildString {
                append("HTTP/1.1 $status $reason\r\n")
                append("Content-Length: ${body.size}\r\nConnection: close\r\n")
                location?.let { append("Location: $it\r\n") }
                append("\r\n")
            }
            getOutputStream().buffered().apply {
                write(headers.toByteArray(Charsets.US_ASCII))
                write(body)
                flush()
            }
        }

        override fun close() {
            client.connectionPool.evictAll()
            server.close()
            worker.join(3_000)
        }
    }
}
