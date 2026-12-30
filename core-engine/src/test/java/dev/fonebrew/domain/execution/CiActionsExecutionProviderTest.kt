package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.execution.AuthorityGrantRef
import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.ExecutionBudget
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ExecutionRequest
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.ExternalDuplicateBehavior
import dev.fonebrew.contracts.execution.FgsType
import dev.fonebrew.contracts.execution.OperationClass
import dev.fonebrew.contracts.execution.ReconnectTokenHandle
import dev.fonebrew.contracts.execution.RequestEnvironment
import dev.fonebrew.contracts.execution.SessionReauthorization
import dev.fonebrew.contracts.execution.TypedOperation
import dev.fonebrew.data.GitTransport
import dev.fonebrew.domain.builds.FileCiRunJournal
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CiActionsExecutionProviderTest {
    @get:Rule val temp = TemporaryFolder()
    private val host = GitHost("gh", "GitHub", GitHostKind.GITHUB, "", "org", "repo", "main", "Bot", "bot@example.com")

    @Test
    fun simultaneousDispatchesNeverSelectEachOtherOrStaleSuccess() = runTest {
        val transport = ActionsFixture()
        val provider = provider(transport)
        val first = async { provider.start(provider.prepare(request("first"))) }
        val second = async { provider.start(provider.prepare(request("second"))) }
        val handles = listOf(first.await(), second.await())
        assertEquals(List(2) { ExecutionState.TARGET_STATE_UNKNOWN }, handles.map { it.state })
        assertNotEquals(transport.dispatches[0].getString("fonebrew_nonce"), transport.dispatches[1].getString("fonebrew_nonce"))

        transport.visible = true
        val receipts = handles.map { handle ->
            provider.observe(handle).toList().filterIsInstance<ExecutionEvent.ReceiptReady>().single().receipt
        }
        assertEquals(listOf("first", "second"), receipts.map { it.requestId })
        assertEquals(List(2) { ExecutionExitState.SUCCEEDED_UNVERIFIED }, receipts.map { it.exitState })
        assertNotEquals(receipts[0].logs.excerpt, receipts[1].logs.excerpt)
        assertTrue(receipts.all { it.revision == HEAD && !it.logs.excerpt.orEmpty().contains("run 9:") })
    }

    @Test
    fun anOrdinaryWorkflowIsStartedWithoutInputsAndItsRunIsFound() = runTest {
        val transport = ActionsFixture().apply { plain = true; visible = true }
        val dir = temp.newFolder()
        val provider = CiActionsExecutionProvider(host, "tok", transport, 1, 2, journal = FileCiRunJournal(dir))
        val handles = listOf("one", "two").map { provider.start(provider.prepare(request(it))) }
        val receipts = handles.map { h -> provider.observe(h).toList().filterIsInstance<ExecutionEvent.ReceiptReady>().single().receipt }
        assertEquals("each its own run, and never the one from before", listOf(42L, 43L), FileCiRunJournal(dir).records().map { it.runId }.sortedBy { it })
        assertEquals(List(2) { ExecutionExitState.SUCCEEDED_UNVERIFIED }, receipts.map { it.exitState })
        assertEquals(2, transport.dispatches.size)

        val older = runCatching { provider.start(provider.prepare(request("old").copy(workingRevision = OTHER))) }.exceptionOrNull()
        assertTrue(older?.message.orEmpty(), older?.message.orEmpty().contains("newest commit"))
        assertEquals("nothing more was started", 2, transport.dispatches.size)
    }

    @Test
    fun movingBranchWrongActorOrOutageNeverPublishesSuccess() = runTest {
        for (problem in listOf("branch", "actor", "outage", "rate", "missing")) {
            val fixture = ActionsFixture().apply {
                visible = problem != "missing"
                when (problem) {
                    "branch" -> overrides = mapOf("head_sha" to OTHER)
                    "actor" -> overrides = mapOf("actor" to JSONObject().put("id", 101))
                    "outage" -> runsStatus = 503
                    "rate" -> runsStatus = 429
                }
            }
            val provider = provider(fixture)
            val handle = provider.start(provider.prepare(request(problem)))
            val events = provider.observe(handle).toList()
            assertTrue(events.none { it is ExecutionEvent.ReceiptReady })
            assertEquals(ExecutionState.TARGET_STATE_UNKNOWN, (events.last() as ExecutionEvent.StateChanged).newState)
            assertEquals(1, fixture.dispatches.size)
        }
    }

    @Test
    fun historicSourceAndAcceptedCancellationSurviveProviderRestart() = runTest {
        val transport = ActionsFixture().apply { visible = true; conclusion = null }
        val dir = temp.newFolder()
        val provider = CiActionsExecutionProvider(host, "token", transport, journal = FileCiRunJournal(dir))
        val req = request("historic").copy(workingRevision = OTHER)
        val handle = provider.start(provider.prepare(req))
        val token = ReconnectTokenHandle(requireNotNull(handle.reconnectToken).token)
        assertEquals(OTHER, transport.dispatches.single().getString("source_sha"))
        val cancel = provider.cancel(handle, CancelMode.COOPERATIVE)
        assertTrue(cancel.accepted)
        assertEquals(ExecutionState.RUNNING, cancel.resultingState)
        assertEquals(listOf(42L), transport.cancelled)

        val journal = FileCiRunJournal(dir)
        assertTrue(requireNotNull(journal.find(token.token)).cancelAccepted)
        transport.conclusion = "cancelled"
        val restarted = CiActionsExecutionProvider(host, "token", transport, journal = journal)
        val recovered = requireNotNull(restarted.reconnect(token))
        assertEquals(ExecutionState.CANCELLED, recovered.state)
        val receipt = restarted.observe(recovered).toList().filterIsInstance<ExecutionEvent.ReceiptReady>().single().receipt
        assertEquals(OTHER, receipt.revision)
        assertEquals(ExecutionExitState.CANCELLED, receipt.exitState)
        assertEquals(1, transport.dispatches.size)
    }

    @Test
    fun failedRunAndUnsupportedGiteaDoNotReportSuccess() = runTest {
        val transport = ActionsFixture().apply { visible = true; conclusion = "failure" }
        val client = provider(transport)
        val handle = client.start(client.prepare(request("failed")))
        val receipt = client.observe(handle).toList().filterIsInstance<ExecutionEvent.ReceiptReady>().single().receipt
        assertEquals(ExecutionExitState.FAILED_SIDE_EFFECTS_POSSIBLE, receipt.exitState)
        val gitea = CiActionsExecutionProvider(host.copy(kind = GitHostKind.GITEA), "token", transport)
        assertTrue(gitea.descriptor.capabilityManifest.supportedOperations.isEmpty())
        assertTrue(runCatching { gitea.prepare(request("gitea")) }.isFailure)
        assertFalse(client.descriptor.capabilityManifest.supportedOperations.isEmpty())
    }

    @Test
    fun aRunThatCannotStartSaysWhatIsInTheWay() = runTest {
        suspend fun why(f: ActionsFixture.() -> Unit): String { val p = provider(ActionsFixture().apply(f)); return runCatching { p.start(p.prepare(request("x"))) }.exceptionOrNull()!!.message!! }
        assertTrue(why { workflowStatus = 404 }.contains("no workflow file called ci.yml"))
        assertTrue(why { offline = true }.contains("can't be reached"))
        assertTrue(why { workflowStatus = 503 }, why { workflowStatus = 503 }.contains("GitHub"))
    }

    private fun provider(transport: GitTransport) = CiActionsExecutionProvider(host, "tok", transport, 1, 2)

    private fun request(id: String) = ExecutionRequest(
        id = id, targetId = "target-actions", operation = TypedOperation(OperationClass.CI_DISPATCH, "ci.yml"),
        workingRevision = "main", environment = RequestEnvironment(), secretHandles = emptyList(),
        budget = ExecutionBudget(SessionReauthorization(300, false)),
        authorityGrant = AuthorityGrantRef("grant_actions", listOf("fb.ci.dispatch")),
        expectedOutputs = emptyList(), idempotencyKey = "idem-$id", sideEffectExternal = true,
        fgsType = FgsType.NONE, openEnded = false, externalDuplicateBehavior = ExternalDuplicateBehavior.REJECT_DUPLICATE,
    )

    private class ActionsFixture : GitTransport() {
        val dispatches = mutableListOf<JSONObject>()
        val cancelled = mutableListOf<Long>()
        var visible = false
        /** A workflow that declares no inputs, as most do. */
        var plain = false
        var conclusion: String? = "success"
        var workflowStatus = 200
        var offline = false
        var runsStatus = 200
        var overrides: Map<String, Any> = emptyMap()

        override suspend fun execute(req: GitRequest): Resp = synchronized(this) {
            if (offline) throw java.io.IOException("no route")
            when {
                req.url.endsWith("/workflows/ci.yml") && workflowStatus != 200 -> Resp(workflowStatus, "{}")
                req.url.endsWith("/user") -> Resp(200, """{"id":100}""")
                req.url.endsWith("/workflows/ci.yml") -> Resp(200, """{"id":7}""")
                req.url.contains("/commits/") -> {
                    val sha = if (req.url.endsWith(OTHER)) OTHER else HEAD
                    Resp(200, """{"sha":"$sha"}""")
                }
                req.method == "POST" && req.url.endsWith("/dispatches") -> {
                    val body = JSONObject(req.body!!)
                    assertEquals("main", body.getString("ref"))
                    if (plain && body.has("inputs")) Resp(422, """{"message":"Unexpected inputs provided: [\\"fonebrew_nonce\\", \\"source_sha\\"]"}""")
                    else {
                        dispatches.add(body.optJSONObject("inputs") ?: JSONObject().put("fonebrew_nonce", "none").put("source_sha", HEAD))
                        Resp(204, "")
                    }
                }
                req.url.endsWith("/cancel") -> {
                    cancelled.add(req.url.substringBeforeLast('/').substringAfterLast('/').toLong())
                    Resp(202, "")
                }
                req.url.contains("/runs?") -> {
                    val runs = JSONArray().put(run(9, JSONObject().put("fonebrew_nonce", "stale").put("source_sha", HEAD)))
                    if (visible) dispatches.forEachIndexed { index, input -> runs.put(run(42L + index, input)) }
                    Resp(runsStatus, JSONObject().put("workflow_runs", runs).toString())
                }
                req.url.contains("/runs/") -> {
                    val id = req.url.substringAfterLast('/').toLong()
                    Resp(runsStatus, run(id, dispatches[(id - 42).toInt()]).toString())
                }
                else -> Resp(404, "")
            }
        }

        private fun run(id: Long, input: JSONObject): JSONObject = JSONObject().apply {
            put("id", id)
            put("name", "CI")
            put("workflow_id", 7)
            put("run_attempt", 1)
            put("display_title", "Fonebrew ${input.getString("fonebrew_nonce")} ${input.getString("source_sha")}")
            put("head_branch", "main")
            put("head_sha", HEAD)
            put("event", "workflow_dispatch")
            put("actor", JSONObject().put("id", 100))
            put("repository", JSONObject().put("full_name", "org/repo"))
            put("status", if (conclusion != null) "completed" else "in_progress")
            put("conclusion", conclusion ?: JSONObject.NULL)
            overrides.forEach { (key, value) -> put(key, value) }
        }
    }

    private companion object {
        const val HEAD = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val OTHER = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
    }
}
