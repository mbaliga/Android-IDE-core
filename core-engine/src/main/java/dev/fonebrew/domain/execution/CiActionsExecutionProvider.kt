package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.common.CapabilityManifest
import dev.fonebrew.contracts.common.CapabilitySubjectKind
import dev.fonebrew.contracts.common.CapabilityVersions
import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.CancelResult
import dev.fonebrew.contracts.execution.CancellationMode
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ExecutionHandle
import dev.fonebrew.contracts.execution.ExecutionLogs
import dev.fonebrew.contracts.execution.ExecutionProvenance
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.contracts.execution.ExecutionProviderDescriptor
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.contracts.execution.ExecutionRequest
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.ExecutionTargetType
import dev.fonebrew.contracts.execution.Heartbeat
import dev.fonebrew.contracts.execution.PreparedExecution
import dev.fonebrew.contracts.execution.ReceiptVerification
import dev.fonebrew.contracts.execution.ReconnectAttempt
import dev.fonebrew.contracts.execution.ReconnectOutcome
import dev.fonebrew.contracts.execution.ReconnectToken
import dev.fonebrew.contracts.execution.ReconnectTokenHandle
import dev.fonebrew.contracts.execution.ResourceSummary
import dev.fonebrew.contracts.execution.TargetSnapshot
import dev.fonebrew.contracts.execution.TargetTrust
import dev.fonebrew.contracts.execution.TerminationCause
import dev.fonebrew.contracts.execution.Timings
import dev.fonebrew.contracts.execution.VerificationState
import dev.fonebrew.data.GitTransport
import dev.fonebrew.domain.builds.CiRunJournal
import dev.fonebrew.domain.builds.CiRunRecord
import dev.fonebrew.domain.builds.CiTrigger
import dev.fonebrew.domain.builds.MemoryCiRunJournal
import dev.fonebrew.domain.builds.WorkflowRun
import dev.fonebrew.domain.contracts.Digest
import dev.fonebrew.domain.contracts.IdGenerator
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitRequest
import dev.fonebrew.domain.net.Trouble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** GitHub Actions dispatch with exact run correlation. Gitea lacks a verified equivalent. */
class CiActionsExecutionProvider(
    private val host: GitHost,
    private val token: String,
    private val transport: GitTransport,
    private val pollIntervalMillis: Long = 3_000,
    private val correlationAttempts: Int = 40,
    private val idGenerator: () -> String = { "exec_" + IdGenerator.generate() },
    private val now: () -> Instant = Instant::now,
    private val journal: CiRunJournal = MemoryCiRunJournal(),
) : ExecutionProvider {
    private val supported = host.kind == GitHostKind.GITHUB
    private val repository = "${host.owner}/${host.repo}"
    private val preparedRequests = ConcurrentHashMap<String, ExecutionRequest>()

    override val descriptor = ExecutionProviderDescriptor(
        providerId = "ci-actions-${host.kind.name.lowercase()}",
        supportedTargetTypes = listOf(if (supported) ExecutionTargetType.GITHUB_ACTIONS else ExecutionTargetType.GITEA_ACTIONS),
        capabilityManifest = CapabilityManifest(
            manifestId = "cap_ci-actions-provider", subjectKind = CapabilitySubjectKind.EXECUTION,
            supportedOperations = if (supported) listOf("CI_DISPATCH") else emptyList(), limits = emptyMap(),
            versions = CapabilityVersions(subjectVersion = "2.0.0"),
        ),
    )

    override suspend fun prepare(request: ExecutionRequest): PreparedExecution {
        require(supported) { "Exact Actions run correlation is unavailable for this provider" }
        require(request.operation.command.isNotBlank()) { "Workflow ID is required" }
        require(request.sideEffectExternal) { "CI dispatch must declare an external side effect" }
        preparedRequests[request.id] = request
        return PreparedExecution(requestId = request.id, targetId = request.targetId, preparedAtUtc = now())
    }

    override suspend fun start(prepared: PreparedExecution): ExecutionHandle {
        val request = preparedRequests.remove(prepared.requestId) ?: error("No prepared CI request")
        require(prepared.targetId == request.targetId)

        val workflow = metadata(CiTrigger.workflow(host, token, request.operation.command), "There is no workflow file called ${request.operation.command} in this repository, or the token may not see it.")
            .optLong("id").also { require(it > 0) { "Invalid workflow ID" } }
        val actor = metadata(CiTrigger.actor(host, token)).optLong("id")
            .also { require(it > 0) { "The Actions token did not resolve to a user" } }
        val revision = request.workingRevision ?: host.branch
        val pinnedSource = revision.takeIf(CiTrigger::isCommitSha)?.lowercase()
        val ref = (if (pinnedSource == null) revision else host.branch).removePrefix("refs/heads/")
        require(ref.isNotBlank() && !ref.startsWith("refs/")) { "A dispatch branch is required" }
        val head = resolveCommit(ref)
        val source = if (pinnedSource == null || pinnedSource == head) head else resolveCommit(pinnedSource)
        require(pinnedSource == null || source == pinnedSource) { "The requested commit did not resolve" }

        var run = CiRunRecord(
            hostId = host.id, repository = repository, requestId = request.id, targetId = request.targetId,
            handleId = idGenerator(), reconnectToken = "ci_" + newNonce(), workflowId = workflow,
            ref = ref, sourceSha = source, dispatchHeadSha = head, actorId = actor, nonce = newNonce(),
            queuedAt = prepared.preparedAtUtc, dispatchedAt = now(), grantId = request.authorityGrant.grantId,
        )
        withContext(Dispatchers.IO) { journal.save(run) }

        // The newest run there is now, should this workflow not take the mark that tells ours apart.
        val newest = execute(CiTrigger.correlatedRuns(host, token, workflow.toString(), ref, head))
            ?.takeIf { it.code == 200 }?.let { r -> CiTrigger.parseRuns(r.body, host.kind).maxOfOrNull { it.id } ?: 0L }
        var response = execute(CiTrigger.dispatchCorrelated(host, workflow.toString(), ref, token, run.nonce, source))
        // An ordinary workflow declares no inputs, and GitHub starts nothing when it is sent some. Then it is started plainly.
        if (response?.code == 422 && "nexpected inputs" in response.body) {
            require(source == head) { "That workflow can only run the newest commit of $ref." }
            require(newest != null) { "Your Git host didn't say which runs there are already, so nothing was started. Try again." }
            run = run.copy(after = newest)
            withContext(Dispatchers.IO) { journal.save(run) }
            response = execute(CiTrigger.dispatch(host, workflow.toString(), ref, token))
        }
        if (response != null && response.code in 400..499 && response.code !in setOf(408, 429)) {
            error("The run wasn't started. " + dev.fonebrew.domain.net.Trouble.answered(host.displayName, response.code, dev.fonebrew.domain.net.Trouble.reasonIn(response.body)))
        }
        // An outage after sending the POST has an ambiguous outcome. Never dispatch again.
        val current = refresh(run)
        return handle(run, current)
    }

    override fun observe(handle: ExecutionHandle): Flow<ExecutionEvent> = flow {
        val initial = lookup(handle.reconnectToken?.token) ?: return@flow
        if (initial.handleId != handle.handleId || initial.requestId != handle.requestId ||
            initial.targetId != handle.targetId
        ) return@flow
        var missed = 0
        var lastStatus: String? = null
        while (missed < correlationAttempts.coerceAtLeast(1)) {
            val run = lookup(initial.reconnectToken) ?: return@flow
            val current = refresh(run)
            if (current == null) {
                missed++
            } else {
                missed = 0
                if (current.status != lastStatus) {
                    lastStatus = current.status
                    emit(ExecutionEvent.StateChanged(run.handleId, now(), ExecutionState.RUNNING, "CI run status: ${current.status}"))
                }
                val exit = exitState(current)
                if (exit != null) {
                    val finished = now()
                    emit(ExecutionEvent.ReceiptReady(run.handleId, finished, buildReceipt(run, exit, finished, current)))
                    return@flow
                }
            }
            if (missed < correlationAttempts.coerceAtLeast(1)) delay(pollIntervalMillis)
        }
        emit(ExecutionEvent.StateChanged(initial.handleId, now(), ExecutionState.TARGET_STATE_UNKNOWN, UNKNOWN))
    }

    override suspend fun cancel(handle: ExecutionHandle, mode: CancelMode): CancelResult {
        val run = lookup(handle.reconnectToken?.token)
        if (run == null || run.handleId != handle.handleId || run.requestId != handle.requestId) {
            return CancelResult(false, "CI run correlation is unavailable", ExecutionState.TARGET_STATE_UNKNOWN)
        }
        val current = refresh(run)
            ?: return CancelResult(false, UNKNOWN, ExecutionState.TARGET_STATE_UNKNOWN)
        val terminal = state(current)
        if (terminal.isTerminal) return CancelResult(false, "CI run has completed", terminal)
        val response = execute(CiTrigger.cancel(host, token, current.id))
        val accepted = response?.code == 202
        if (accepted) update(run.reconnectToken) { it.copy(cancelAccepted = true) }
        val description = if (accepted) "Cancellation accepted, waiting for the run to stop" else "Cancellation was not confirmed"
        val resultingState = if (accepted) ExecutionState.RUNNING else ExecutionState.TARGET_STATE_UNKNOWN
        return CancelResult(accepted, description, resultingState)
    }

    override suspend fun reconnect(token: ReconnectTokenHandle): ExecutionHandle? {
        val run = lookup(token.token) ?: return null
        val current = refresh(run)
        return handle(run, current, reconnect = true)
    }

    private suspend fun refresh(run: CiRunRecord): WorkflowRun? {
        run.runId?.let { id ->
            val response = execute(CiTrigger.run(host, token, id))
            return response?.takeIf { it.code == 200 }?.let { CiTrigger.parseRun(it.body) }?.takeIf(run::matches)
        }
        val response = execute(CiTrigger.correlatedRuns(host, token, run.workflowId.toString(), run.ref, run.dispatchHeadSha))
        if (response?.code != 200) return null
        val found = CiTrigger.parseRuns(response.body, host.kind).filter(run::matches)
        val match = (if (run.after == null) found.singleOrNull() else {
            val others = withContext(Dispatchers.IO) { journal.records() }.filter { it.reconnectToken != run.reconnectToken }.mapNotNull { it.runId }
            found.filter { it.id !in others }.minByOrNull { it.id }
        }) ?: return null
        val stored = update(run.reconnectToken) { previous ->
            if (previous.runId == null) previous.copy(runId = match.id) else previous
        }
        return match.takeIf { stored?.runId == match.id }
    }

    private suspend fun lookup(reconnectToken: String?): CiRunRecord? = withContext(Dispatchers.IO) {
        reconnectToken?.let(journal::find)?.takeIf { it.hostId == host.id && it.repository == repository && supported }
    }

    private suspend fun update(reconnectToken: String, transform: (CiRunRecord) -> CiRunRecord): CiRunRecord? =
        withContext(Dispatchers.IO) {
            synchronized(journal) {
                journal.find(reconnectToken)?.let { previous -> transform(previous).also(journal::save) }
            }
        }

    private suspend fun execute(request: GitRequest): GitTransport.Resp? =
        try {
            transport.execute(request)
        } catch (_: IOException) {
            null
        }

    private suspend fun metadata(request: GitRequest, missing: String? = null): JSONObject {
        val response = execute(request) ?: throw IllegalStateException("${host.displayName} can't be reached. Check the connection and try again.")
        if (response.code == 404 && missing != null) throw IllegalStateException(missing)
        check(response.code == 200) { dev.fonebrew.domain.net.Trouble.answered(host.displayName, response.code, dev.fonebrew.domain.net.Trouble.reasonIn(response.body)) }
        return JSONObject(response.body)
    }

    private suspend fun resolveCommit(ref: String): String =
        metadata(CiTrigger.commit(host, token, ref)).optString("sha").lowercase()
            .also { require(CiTrigger.isCommitSha(it)) { "GitHub did not resolve a full commit SHA" } }

    private fun handle(run: CiRunRecord, current: WorkflowRun?, reconnect: Boolean = false): ExecutionHandle =
        ExecutionHandle(
            handleId = run.handleId, requestId = run.requestId, targetId = run.targetId,
            state = current?.let(::state) ?: ExecutionState.TARGET_STATE_UNKNOWN,
            enteredStateAtUtc = now(), heartbeat = Heartbeat(heartbeatIntervalSeconds = 5),
            cancellationMode = CancellationMode.COOPERATIVE,
            stateReason = current?.conclusion ?: if (current == null) UNKNOWN else null,
            reconnectToken = ReconnectToken(run.reconnectToken, issuedAtUtc = run.dispatchedAt),
            reconnectAttempt = if (!reconnect) null else ReconnectAttempt(
                attemptedAtUtc = now(),
                outcome = if (current != null) ReconnectOutcome.ESTABLISHED else ReconnectOutcome.UNREACHABLE_UNKNOWN,
            ),
        )

    private fun exitState(run: WorkflowRun): ExecutionExitState? {
        if (run.status != "completed" || run.conclusion.isNullOrBlank()) return null
        return when (run.conclusion) {
            "success" -> ExecutionExitState.SUCCEEDED_UNVERIFIED
            "cancelled" -> ExecutionExitState.CANCELLED
            else -> ExecutionExitState.FAILED_SIDE_EFFECTS_POSSIBLE
        }
    }

    private fun state(run: WorkflowRun): ExecutionState = when (exitState(run)) {
        ExecutionExitState.SUCCEEDED_UNVERIFIED -> ExecutionState.SUCCEEDED_UNVERIFIED
        ExecutionExitState.CANCELLED -> ExecutionState.CANCELLED
        ExecutionExitState.FAILED_SIDE_EFFECTS_POSSIBLE -> ExecutionState.FAILED_SIDE_EFFECTS_POSSIBLE
        else -> ExecutionState.RUNNING
    }

    private fun buildReceipt(
        run: CiRunRecord,
        exit: ExecutionExitState,
        finishedAt: Instant,
        workflowRun: WorkflowRun,
    ): ExecutionReceipt = ExecutionReceipt(
        receiptId = "rcpt_" + IdGenerator.generate(), requestId = run.requestId, handleId = run.handleId,
        targetSnapshot = TargetSnapshot(id = run.targetId, type = ExecutionTargetType.GITHUB_ACTIONS,
            displayName = workflowRun.name, trust = TargetTrust.TRUSTED, arch = "n/a"),
        revision = run.sourceSha, capsuleDigest = Digest.ofUtf8("${run.workflowId}@${run.sourceSha}"),
        timings = Timings(queuedAtUtc = run.queuedAt, finishedAtUtc = finishedAt, startedAtUtc = run.dispatchedAt),
        exitState = exit,
        logs = ExecutionLogs(redactionApplied = false, excerpt = "CI run ${workflowRun.id}: ${workflowRun.status}/${workflowRun.conclusion} -- ${workflowRun.htmlUrl}"),
        resourceSummary = ResourceSummary(), outputs = emptyList(), sideEffects = listOf(
            dev.fonebrew.contracts.execution.SideEffect(description = "Dispatched CI workflow run ${workflowRun.id} on ${host.displayName}", external = true, reversible = false),
        ),
        verification = ReceiptVerification(state = VerificationState.NOT_PERFORMED),
        provenance = ExecutionProvenance(sourceLocation = "ci-actions-execution-provider", projectRevision = run.sourceSha,
            initiatingPrincipal = run.grantId),
        terminationCause = if (exit == ExecutionExitState.CANCELLED) TerminationCause.USER_CANCELLED else TerminationCause.NORMAL,
    )

    private fun newNonce(): String = UUID.randomUUID().toString().replace("-", "")

    private companion object {
        const val UNKNOWN = "The exact dispatched CI run could not be verified"
    }
}
