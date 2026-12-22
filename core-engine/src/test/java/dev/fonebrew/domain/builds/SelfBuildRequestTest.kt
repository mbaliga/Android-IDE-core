package dev.fonebrew.domain.builds

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class SelfBuildRequestTest {
    @get:Rule val folder = TemporaryFolder()

    private fun record(runId: Long? = 42, token: String = "ci_" + "1".repeat(32), at: Instant = Instant.parse("2026-12-04T10:00:00Z")) = CiRunRecord(
        hostId = "h1", repository = "owner/repo", requestId = "req", targetId = "ci:h1", handleId = "hnd",
        reconnectToken = token, workflowId = 91, ref = "main", sourceSha = "c".repeat(40), dispatchHeadSha = "b".repeat(40),
        actorId = 12, nonce = "d".repeat(32), queuedAt = at, dispatchedAt = at, grantId = "g", runId = runId,
    )

    private fun body(vararg artifacts: JSONObject) = JSONObject().put("artifacts", JSONArray(artifacts.toList())).toString()
    private fun art(id: Long, name: String = SelfBuild.ARTIFACT_NAME, expired: Boolean = false) =
        JSONObject().put("id", id).put("name", name).put("expired", expired).put("size_in_bytes", 1000)

    @Test fun `the request is built from the journaled run, not from anything the host says about the run`() {
        val r = SelfBuild.artifactRequest(record(), body(art(7)))
        assertEquals(7L, r.artifactId)
        assertEquals(42L, r.runId)
        assertEquals("c".repeat(40), r.sourceSha)
        assertEquals("b".repeat(40), r.dispatchHeadSha)
        assertEquals("d".repeat(32), r.nonce)
        assertEquals("self-build.yml", r.workflow)
        assertEquals("android", r.target)
        assertEquals(SelfBuild.TOOLCHAIN, r.toolchain)
        assertEquals(12L, r.actorId)
    }

    @Test fun `an unconfirmed run cannot be fetched`() {
        val failure = runCatching { SelfBuild.artifactRequest(record(runId = null), body(art(7))) }.exceptionOrNull()
        assertTrue(failure is ArtifactVerificationException)
    }

    @Test fun `zero or several artifacts with the expected name is refused rather than picking one`() {
        for (b in listOf(body(), body(art(7, name = "something-else")), body(art(7), art(8)))) {
            assertTrue(runCatching { SelfBuild.artifactRequest(record(), b) }.exceptionOrNull() is ArtifactVerificationException)
        }
    }

    @Test fun `an expired artifact is reported as expired`() {
        val failure = runCatching { SelfBuild.artifactRequest(record(), body(art(7, expired = true))) }.exceptionOrNull()
        assertEquals(410, (failure as ArtifactDownloadException).httpStatus)
    }

    @Test fun `garbage metadata is a verification failure not a crash`() {
        assertTrue(runCatching { SelfBuild.artifactRequest(record(), "not json") }.exceptionOrNull() is ArtifactVerificationException)
    }

    @Test fun `the file journal lists every saved run newest first and ignores junk files`() {
        val dir = folder.newFolder()
        val journal = FileCiRunJournal(dir)
        journal.save(record(token = "ci_" + "1".repeat(32), at = Instant.parse("2026-12-04T10:00:00Z")))
        journal.save(record(token = "ci_" + "2".repeat(32), at = Instant.parse("2026-12-04T11:00:00Z")))
        dir.resolve("junk.json").writeText("{}")
        dir.resolve("notes.txt").writeText("x")
        assertEquals(listOf("ci_" + "2".repeat(32), "ci_" + "1".repeat(32)), journal.records().map { it.reconnectToken })
        assertEquals(emptyList<CiRunRecord>(), FileCiRunJournal(folder.newFolder("none")).records())
        assertEquals(2, MemoryCiRunJournal().also { it.save(record()); it.save(record(token = "ci_" + "3".repeat(32))) }.records().size)
    }
}
