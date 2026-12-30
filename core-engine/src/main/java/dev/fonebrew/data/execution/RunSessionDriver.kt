package dev.fonebrew.data.execution

import dev.fonebrew.contracts.authority.ResourceKind
import dev.fonebrew.contracts.authority.ResourceScope
import dev.fonebrew.contracts.common.ContractEnvelope
import dev.fonebrew.contracts.common.ProducerRef
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.data.GitHostStore
import dev.fonebrew.data.GitTransport
import dev.fonebrew.data.ReceiptStore
import dev.fonebrew.data.RemoteHostStore
import dev.fonebrew.domain.authority.AuditedAuthorityEngine
import dev.fonebrew.domain.authority.InMemoryGrantStore
import dev.fonebrew.domain.contracts.ExecutionCodec
import dev.fonebrew.domain.contracts.IdGenerator
import dev.fonebrew.domain.execution.CiActionsExecutionProvider
import dev.fonebrew.domain.execution.LocalProcessExecutionProvider
import dev.fonebrew.domain.execution.Confirmation
import dev.fonebrew.domain.execution.GuardedLauncher
import dev.fonebrew.domain.execution.Launch
import dev.fonebrew.domain.execution.LaunchAuthority
import dev.fonebrew.domain.execution.LaunchRequest
import dev.fonebrew.domain.execution.LaunchSource
import dev.fonebrew.domain.execution.Preflight
import dev.fonebrew.domain.execution.ProviderResolver
import dev.fonebrew.domain.execution.ReceiptSink
import dev.fonebrew.domain.execution.RunGrants
import dev.fonebrew.domain.execution.RunTarget
import dev.fonebrew.domain.execution.SshExecutionProvider
import dev.fonebrew.domain.remote.Identity
import dev.fonebrew.domain.remote.RemoteTransport
import dev.fonebrew.domain.remote.Trust
import java.time.Instant

/**
 * Android glue for the ONE guarded launch path ([GuardedLauncher]): the audited authority engine
 * behind [LaunchAuthority], the real providers behind [ProviderResolver], and the append-only
 * [ReceiptStore] behind [ReceiptSink]. The Develop Run panel, the terminal's run command, the agent's
 * `run_command` tool and Loop steps all call [launch] — there is no method here that accepts a grant
 * id, so authority is always the live answer at the moment of dispatch.
 *
 * No new secret handling: SSH auth resolves through [remoteHostStore]'s Keystore-backed refs, CI auth
 * through [gitHostStore]'s token; this class stores no credential of its own.
 */
class RunSessionDriver(
    private val authorityEngine: AuditedAuthorityEngine,
    private val principalId: String,
    /** Agent steps and Loop runs are DIFFERENT principals: the user's grant never covers them. */
    private val agentPrincipalId: String,
    private val loopPrincipalId: String,
    private val grantStore: InMemoryGrantStore,
    private val receiptStore: ReceiptStore,
    private val localProvider: LocalProcessExecutionProvider,
    private val termuxProvider: () -> ExecutionProvider?,
    private val remoteHostStore: RemoteHostStore,
    private val newSshTransport: () -> RemoteTransport,
    private val gitHostStore: GitHostStore,
    private val gitTransport: GitTransport,
    private val producer: ProducerRef,
    private val now: () -> Instant = Instant::now,
    /** Where a CI run's reconnect state lives. Production passes a file-backed journal so a relaunched app
     *  reattaches to the same run id; the default is in-memory (tests only). */
    private val ciJournal: dev.fonebrew.domain.builds.CiRunJournal = dev.fonebrew.domain.builds.MemoryCiRunJournal(),
) {
    val launcher: GuardedLauncher by lazy {
        GuardedLauncher(
            authority = LaunchAuthority { objectId, target, source ->
                authorityEngine.evaluate(
                    requestObjectId = objectId, principalId = principalFor(source), capabilityId = target.capabilityId,
                    resourceScope = ResourceScope(ResourceKind.EXECUTION_TARGET, target.targetId), purpose = RunGrants.PURPOSE,
                )
            },
            providers = ProviderResolver(::providerFor),
            receipts = ReceiptSink(::persistReceipt),
            now = now,
        )
    }

    suspend fun preflight(req: LaunchRequest): Preflight = launcher.preflight(req)

    suspend fun launch(req: LaunchRequest, confirmation: Confirmation? = null): Launch = launcher.launch(req, confirmation)

    private fun principalFor(source: LaunchSource): String = when (source) {
        LaunchSource.RUN_PANEL, LaunchSource.TERMINAL -> principalId
        LaunchSource.AGENT -> agentPrincipalId
        LaunchSource.LOOP -> loopPrincipalId
    }

    /** The user's explicit, target-scoped consent (never blanket). Launching still re-checks authority. */
    fun grant(target: RunTarget, forSource: LaunchSource = LaunchSource.RUN_PANEL) {
        grantStore.add(RunGrants.defaultGrantFor(target, principalFor(forSource), now()))
    }

    /**
     * For a loop's command that has the person's kept yes ([dev.fonebrew.data.loop.LoopCommandYes]): long enough
     * to start that one, copying the project to Termux included. Call what comes back as soon as it has begun.
     */
    fun grantForOneStart(target: RunTarget): () -> Unit {
        val grant = RunGrants.defaultGrantFor(target, loopPrincipalId, now(), ttl = RunGrants.ONE_START)
        grantStore.add(grant)
        return { grantStore.removeById(grant.grantId) }
    }

    /** Appends the terminal [ExecutionReceipt] to the append-only receipt store. */
    suspend fun persistReceipt(receipt: ExecutionReceipt) {
        val envelope = ContractEnvelope(schemaVersion = "1.0.0", objectId = receipt.receiptId, createdAtUtc = now(), producer = producer, payload = receipt)
        receiptStore.append("execution-receipt", envelope, ExecutionCodec::encodeExecutionReceipt)
    }

    private fun providerFor(target: RunTarget): ExecutionProvider? = when (target) {
        is RunTarget.Local -> localProvider
        is RunTarget.Termux -> termuxProvider()
        is RunTarget.Ssh -> sshProviderFor(target)
        is RunTarget.Ci -> ciProviderFor(target)
    }

    /** One provider per call (fresh connection per request). Trust is never prompted from inside a run: only an already-vetted host proceeds. */
    private fun sshProviderFor(target: RunTarget.Ssh): SshExecutionProvider = SshExecutionProvider(
        transportFactory = newSshTransport,
        hostResolver = { target.host },
        identityResolver = { identityFor(target.host.alias) },
        initialKnownHosts = remoteHostStore.knownHosts.value,
        approveTrust = { verdict -> verdict is Trust.Vetted },
    )

    private fun identityFor(alias: String): Identity {
        val ref = remoteHostStore.hostSecret(alias)
        return when {
            ref == null -> Identity.Agent
            ref.isKey -> Identity.PublicKey(ref.id)
            else -> Identity.Password(ref.id)
        }
    }

    private fun ciProviderFor(target: RunTarget.Ci): CiActionsExecutionProvider? {
        val token = gitHostStore.token(target.host.id) ?: return null
        return CiActionsExecutionProvider(host = target.host, token = token, transport = gitTransport, journal = ciJournal)
    }
}
