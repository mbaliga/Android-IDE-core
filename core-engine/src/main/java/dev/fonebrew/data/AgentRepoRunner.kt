package dev.fonebrew.data

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.diff.ChangeOp
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.UsagePricing
import dev.fonebrew.domain.cost.UsageReport
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentRunLog
import dev.fonebrew.domain.agent.AgentSeed
import dev.fonebrew.domain.agent.AgentSession
import dev.fonebrew.domain.agent.AgentWorkspace
import dev.fonebrew.domain.agent.BuiltinTools
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.agent.ConsentGate
import dev.fonebrew.domain.agent.ContextPick
import dev.fonebrew.domain.agent.DispatchRequest
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.agent.PublishPlan
import dev.fonebrew.domain.record.AgentRunRecording
import dev.fonebrew.domain.record.ApprovalDecision
import dev.fonebrew.domain.record.Fate
import dev.fonebrew.domain.record.ModelIdentity
import dev.fonebrew.domain.record.Place
import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.RunKind
import dev.fonebrew.domain.record.RunRecorder
import dev.fonebrew.domain.record.RunStart
import dev.fonebrew.domain.record.Words
import dev.fonebrew.domain.git.AgentTarget
import dev.fonebrew.domain.git.CiState
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.title
import dev.fonebrew.domain.ledger.LedgerCapture
import dev.fonebrew.domain.ledger.LedgerEntry
import dev.fonebrew.domain.ledger.Tier
import dev.fonebrew.domain.git.GitTreeApi
import dev.fonebrew.domain.ide.CommitAnchor
import dev.fonebrew.domain.net.Trouble
import dev.fonebrew.inference.EngineProvider
import dev.fonebrew.inference.ModelRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Wires the headless agentic repo loop (the `domain/ide/RepoWorkLoop` seams) to real Git I/O and a
 * model: read candidate files → ask the model for **complete new file bodies** → a [ChangeSet] →
 * (the caller reviews) → commit each changed file via the Contents API.
 *
 * **Review-first (sovereignty):** this never commits without the caller calling [commit] on an
 * approved subset. Network + generation are owner-verified (no host/model in CI); the model-output
 * parser ([parseFileBlocks]) is the pure, JVM-tested part.
 *
 * **Graph-wave lane D:** [treeRepository], when wired (see [AppContainer][dev.fonebrew.di.
 * AppContainer]), closes the gap [commit]'s own pre-lane-D KDoc named — a successful commit now
 * mints a [CommitAnchor] node per returned sha into the real message tree, giving
 * [dev.fonebrew.domain.thread.ThreadGraphProjector] a queryable anchor to project a COMMIT node
 * from. `null` (the default) preserves the exact old behavior for any caller that doesn't wire a
 * tree store — commit succeeds or fails identically, just with nothing recorded.
 */
class AgentRepoRunner(
    private val transport: GitTransport,
    private val hostStore: GitHostStore,
    private val registry: ModelRegistry,
    private val engines: EngineProvider,
    private val treeRepository: MessageTreeRepository? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGen: () -> String = { UUID.randomUUID().toString() },
    /** Usage-ledger sink ("Myself" record). Wired in AppContainer; the default drops rows. */
    private val appendLedger: suspend (LedgerEntry) -> Unit = {},
    /** Returns when the next step may begin: at once, unless Android has stopped work out of sight. */
    private val mayGoOn: suspend () -> Unit = {},
    /** Returns when no chat is being answered: a person at the screen comes before a run they left going. */
    private val chatIsQuiet: suspend () -> Unit = {},
    /** Price lookup by engine tokenizer id - the same book a chat turn prices through. */
    private val priceFor: (String) -> UsagePricing = { PricingBook().priceFor(it) },
    /** Whether that price is one the person set, by the same id. */
    private val isPriced: (String) -> Boolean = { true },
    /** Keeps the parts of a cent from one step and one run to the next. */
    private val till: () -> dev.fonebrew.domain.cost.Till = { dev.fonebrew.domain.cost.Till() },
    /** Counts a cloud call against the provider's free tier, as chat does. */
    private val recordFreeTier: (providerId: String, tokensIn: Long, tokensOut: Long) -> Unit = { _, _, _ -> },
    /** Where a run is written down as it goes. The default keeps nothing. */
    private val writeDown: RunWriting = RunWriting(),
    /** For hosts whose files come by Git. */
    private val mirrors: () -> GitMirrors? = { null },
) {
    /** [log] is the multi-step run log kept with the proposal (null for the single-shot [propose]).
     *  [recordId] names the run's record, so what a person does with the proposal can join it. */
    data class Proposal(
        val changeSet: ChangeSet, val filesRead: List<String>, val rawModelOutput: String, val log: AgentRunLog? = null, val recordId: String? = null,
    )

    /** How a run's record is begun and added to, and how it names a model. */
    class RunWriting(
        val begin: (RunStart) -> RunRecorder = { RunRecorder.NONE },
        val addTo: (id: String?, events: List<RunEvent>) -> Unit = { _, _ -> },
        val identify: (dev.fonebrew.domain.model.ModelSpec) -> ModelIdentity = { ModelIdentity(it.displayName, null, if (it.isOnDevice) Place.DEVICE else Place.CLOUD) },
        val currency: () -> String? = { null },
        val appVersion: String? = null,
    )

    /** What the agent works on, as its record names it. */
    data class Subject(val project: String, val branch: String? = null)

    /** The host the user picked in the Agent tab (only consulted when several are connected). */
    @Volatile var chosenHostId: String? = null

    /** Which host Run/Commit will target - explicit, never "whichever is first" (see [AgentTarget]). */
    fun target(): AgentTarget.Resolution = AgentTarget.resolve(hostStore.hosts.value, chosenHostId)

    private fun hostAndToken(): Pair<GitHost, String>? {
        val host = (target() as? AgentTarget.Resolution.Resolved)?.host ?: return null
        if (!hostStore.canSignIn(host)) return null
        return host to hostStore.token(host.id).orEmpty()
    }

    private fun signIn(host: GitHost): String {
        if (!hostStore.canSignIn(host)) error("${host.displayName} needs a token. Add it in Settings, Dev.")
        return hostStore.token(host.id).orEmpty()
    }

    /** A read-only view of the resolved target's repo (for the context picker); null until a host is resolved. */
    fun repoView(): dev.fonebrew.domain.agent.AgentRepo? =
        hostAndToken()?.let { (host, token) -> agentRepoFor(transport, mirrors(), host, token) }

    /** True when any Git host is connected (the target may still need choosing - see [target]). */
    val hasHost: Boolean get() = hostStore.hosts.value.isNotEmpty()

    /** Read [paths] from the connected repo (the model's read-set — shown to the user). */
    suspend fun read(paths: List<String>): Map<String, String> {
        val (host, token) = hostAndToken() ?: return emptyMap() // ambiguous/none: the UI gates Run on target()
        val browse = GitBrowse(transport, mirrors())
        val out = LinkedHashMap<String, String>()
        for (p in paths) browse.read(host, token, p).getOrNull()?.let { out[p] = it }
        return out
    }

    /** Ask [modelId] for a [ChangeSet] addressing [objective] over the read [context]. */
    suspend fun propose(objective: String, context: Map<String, String>, modelId: String): Result<Proposal> = runCatching {
        val spec = registry.byId(modelId) ?: error("That model isn't here any more. Choose another.")
        val engine = engines.engineFor(spec) ?: error("That model can't run on this phone. Choose another.")
        engine.loadModel(spec.modelPath ?: "(dev)", spec.contextWindow)
        val now = clock()
        val userMsg = buildString {
            append("Objective:\n").append(objective).append("\n\n")
            if (context.isEmpty()) append("(no files were provided as context)\n\n")
            for ((path, body) in context) {
                append("<<<FILE ").append(path).append(">>>\n").append(body)
                if (!body.endsWith("\n")) append('\n')
                append("<<<END>>>\n\n")
            }
            append("Return the COMPLETE new content for each file you change, each wrapped exactly ")
            append("as <<<FILE path>>> on its own line, the full file body, then <<<END>>> on its ")
            append("own line. Only include files you actually change. No commentary outside the blocks.")
        }
        val msgs = listOf(
            MessageNode("agent-sys", null, Role.SYSTEM, AGENT_SYSTEM, createdAt = now),
            MessageNode("agent-usr", "agent-sys", Role.USER, userMsg, createdAt = now + 1),
        )
        val sb = StringBuilder()
        engine.generate(msgs, SamplingParams()).collect { sb.append(it.text) }
        val raw = sb.toString()
        // Ledger: a write failure must never fail the proposal itself.
        runCatching {
            recordAgentUsage(
                spec = spec,
                tokenizerId = engine.tokenizerId,
                reported = (engine as? dev.fonebrew.inference.cloud.CloudEngine)?.lastUsage,
                countTokens = { engine.countTokens(it) },
                promptText = msgs.joinToString("\n") { it.content },
                outputText = raw,
                startedAt = now,
                finishedAt = clock(),
                runId = idGen(),
                appendLedger = appendLedger,
                priceFor = priceFor,
                recordFreeTier = recordFreeTier,
                till = till(),
            )
        }
        val changes = parseFileBlocks(raw).map { (path, newText) ->
            FileChange(path = path, oldText = context[path] ?: "", newText = newText)
        }
        Proposal(ChangeSet(changes), context.keys.toList(), raw)
    }

    /**
     * Commit the change set. Prefers **one squashed commit** via the Git tree API; if that fails
     * (e.g. a host that doesn't expose Git Data), falls back to per-file Contents-API commits.
     * Returns the commit id(s).
     *
     * **Graph-wave lane D (closes the 2026-08-29 audit gap this KDoc used to document):** every
     * returned sha is now also handed to [recordCommitAnchors], which mints one [CommitAnchor]
     * node per sha and, when [treeRepository] is wired, inserts it — giving the thread graph a
     * real, queryable anchor. Unlike a loop run (`RunLog`/`GraphRunLog` already tag a tree root
     * with `loopRunId` — see `ThreadGraphProjector`'s `RUN_ROOT` kind), this call site had no such
     * anchor before lane D; see [CommitAnchor]'s own KDoc for why the minted node is a fresh,
     * self-standing root rather than attached to an existing conversation node (there is no
     * existing message/run node in scope here to attach it to). A caller that hasn't wired
     * [treeRepository] sees byte-identical behavior to before this lane — [recordCommitAnchors]
     * is a no-op when it's null.
     */
    suspend fun commit(changeSet: ChangeSet, message: String): Result<List<String>> = runCatching {
        val (host, token) = hostAndToken() ?: error("Choose which Git host to commit to first.")
        commitTo(host, token, changeSet, message)
    }

    /** One squashed commit (per-file fallback) on [host]'s branch, then the tree anchors. */
    private suspend fun commitTo(host: GitHost, token: String, changeSet: ChangeSet, message: String): List<String> =
        AgentPublisher(transport, treeRepository, clock, idGen, mirrors()).commitTo(host, token, changeSet, message)

    /**
     * The multi-step agent (docs/design/agent-multistep.md). Reads and proposes only: the returned
     * [Proposal] still goes through per-hunk review and [publish]; nothing here writes to the host.
     * [picks] seed the context and the log says so. Engine selection is the caller's explicit
     * [modelId]; a cloud engine is reported in the log as a watched object, never chosen silently.
     */
    suspend fun runAgent(
        objective: String,
        picks: List<ContextPick>,
        modelId: String,
        budgets: AgentBudgets = AgentBudgets(),
        cancel: CancelToken = CancelToken(),
        observer: AgentObserver = object : AgentObserver {},
        gate: ConsentGate = ConsentGate.DENY_ALL,
    ): Result<Proposal> = runCatching {
        val (host, token) = hostAndToken() ?: error("Choose which Git host the agent works on first.")
        runAgentOn(
            agentRepoFor(transport, mirrors(), host, token), objective, picks, modelId, budgets, cancel, observer, gate,
            subject = Subject(host.title, host.branch),
        ).getOrThrow()
    }

    /**
     * The same agent over ANY [repo] (the phone project's workspace, for instance), with the tools
     * [toolsFor] gives it. [policy] and [gate] govern every one of them. With the built-in tools nothing
     * is written by the run itself: it returns a [Proposal].
     */
    suspend fun runAgentOn(
        repo: dev.fonebrew.domain.agent.AgentRepo,
        objective: String,
        picks: List<ContextPick>,
        modelId: String,
        budgets: AgentBudgets = AgentBudgets(),
        cancel: CancelToken = CancelToken(),
        observer: AgentObserver = object : AgentObserver {},
        gate: ConsentGate = ConsentGate.DENY_ALL,
        subject: Subject? = null,
        mode: dev.fonebrew.domain.agent.AgentMode = dev.fonebrew.domain.agent.AgentMode.PROPOSE,
        policy: dev.fonebrew.domain.agent.ConsentPolicy = dev.fonebrew.domain.agent.ConsentPolicy(),
        /** Made once the engine is ready, because its judge may be the model that is doing the work. */
        course: (suspend (dev.fonebrew.domain.model.ModelSpec, dev.fonebrew.inference.InferenceEngine) -> dev.fonebrew.domain.drift.CourseWatch)? = null,
        /** How [modelId] was come to, when this phone chose it; goes into the run's record. */
        choice: RunEvent.Choice? = null,
        /** What to look up before the first turn; asked for once the tools exist. */
        opening: suspend () -> dev.fonebrew.domain.agent.Opening = { dev.fonebrew.domain.agent.Opening.NONE },
        toolsFor: (AgentWorkspace) -> dev.fonebrew.domain.agent.ToolRegistry = BuiltinTools::registry,
    ): Result<Proposal> = runCatching {
        val spec = registry.byId(modelId) ?: error("That model isn't here any more. Choose another.")
        val engine = engines.engineFor(spec) ?: error("That model can't run on this phone. Choose another.")
        if (spec.isOnDevice) chatIsQuiet()
        engine.loadWhenFree(spec.modelPath ?: "(dev)", spec.contextWindow)
        val fitting = budgets.fitting(spec.contextWindow)
        val keptHere = LinkedHashSet<String>()
        // What would leave this phone is asked about when it may hold a key; the files the person picked for the run are their own word.
        val seen = if (spec.isOnDevice) repo else dev.fonebrew.domain.agent.PrivateFiles.guard(repo, picks.filter { !it.isDir }.mapTo(HashSet()) { it.path }, if (gate === ConsentGate.DENY_ALL) NOBODY_TO_ASK else NOT_GIVEN) { path, why ->
            // Nobody is there to ask while it suggests changes, so the file stays here and the person reads how to let it be read.
            if (gate === ConsentGate.DENY_ALL) { keptHere += path; false }
            else gate.approve(dev.fonebrew.domain.agent.ConsentRequest(READ_PRIVATE, dev.fonebrew.domain.agent.SideEffect.NETWORK, "path=$path", null, dev.fonebrew.domain.agent.Asking(path, "$why ${spec.displayName.removePrefix("☁").trim()} runs in the cloud and would get all of it.")))
        }
        val ws = AgentWorkspace(seen, fitting)
        val tools = toolsFor(ws).let { all ->
            if (spec.isOnDevice) all else dev.fonebrew.domain.agent.PrivateFiles.guardPrinted(all, PRINTED_KEPT) { tool, printed ->
                gate !== ConsentGate.DENY_ALL && gate.approve(dev.fonebrew.domain.agent.ConsentRequest(SHOW_PRINTED, dev.fonebrew.domain.agent.SideEffect.NETWORK, "from=$tool", null, dev.fonebrew.domain.agent.Asking(printed, "Something in it looks like a key or a password. ${spec.displayName.removePrefix("☁").trim()} runs in the cloud and would get all of it.")))
            }
        }
        val record = writeDown.begin(
            RunStart(
                id = idGen(), kind = RunKind.AGENT, title = "Agent" + (subject?.let { " on ${it.project}" } ?: ""), objective = Words.of(objective),
                app = "Fonebrew", appVersion = writeDown.appVersion, startedAt = clock(), project = subject?.project, branch = subject?.branch,
                limits = linkedMapOf("max_steps" to budgets.effectiveSteps.toLong(), "max_tokens" to budgets.maxTotalTokens).also { l ->
                    budgets.maxSpendMinor?.let { l["max_spend_minor"] = it }
                    budgets.maxWallMs?.let { l["max_ms"] = it }
                },
            ),
        )
        val writing = AgentRunRecording(record, writeDown.identify(spec), writeDown.currency, observer, clock) { name -> tools.get(name)?.effect?.name?.lowercase() }
        try {
            choice?.let(record::record)
            val seed = AgentSeed.build(ws, picks)
            for ((path, text) in seed.files) record.record(RunEvent.ContextPart(part = "file", name = path, fate = Fate.INCLUDED, bytesAfter = text.toByteArray().size.toLong(), text = Words.of(text)))
            seed.notes.forEach { record.record(RunEvent.Note(Words.of(it))) }
            val model = AgentEngineTurnSource(
                engine, spec, cancel, clock, idGen, appendLedger, priceFor, isPriced, recordFreeTier, chatIsQuiet, till(),
            )
            val turns = dev.fonebrew.domain.agent.AgentTurnSource { messages, limits -> mayGoOn(); model.next(messages, limits) }
            val outcome = AgentSession(tools, turns, fitting, policy, gate, cancel, writing, mode, course?.invoke(spec, engine), clock, oneCall = spec.isOnDevice)
                .run(objective, seed.files, ws, opening())
            writing.finish(outcome, ws.fetchedFiles)
            val log = AgentRunLog(
                EngineBadge(spec.displayName, cloud = !spec.isOnDevice), objective,
                seed.notes + keptHere.map { "Fonebrew kept $it on this phone, because it may hold a key or a password. To have it read, use a model on this phone${if (picks.isEmpty()) "" else ", or pick the file yourself before the run"}." }, outcome,
            )
            Proposal(outcome.changeSet, outcome.filesRead, outcome.summary.orEmpty(), log, record.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            writing.stopped()
            throw e
        } catch (e: Throwable) {
            writing.failed(e.message)
            throw e
        }
    }

    /** Adds a person's yes to a proposal, and what came of it, to the record of the run that made it. */
    fun recordApplied(recordId: String?, approved: ChangeSet, what: List<RunEvent>) = writeDown.addTo(
        recordId,
        listOf(RunEvent.Approval("changes", "write_local", approved.effective.joinToString(", ") { it.path }, ApprovalDecision.ALLOWED_ONCE)) + what,
    )

    private val publisher by lazy { AgentPublisher(transport, treeRepository, clock, idGen, mirrors()) }

    /**
     * Apply an explicit [PublishPlan] (only [dev.fonebrew.domain.agent.PublishPlanner] builds one,
     * and only from a chosen option and a non-empty approved set). See [AgentPublisher.publish].
     */
    suspend fun publish(plan: PublishPlan, message: String, engine: EngineBadge, summary: String?, recordId: String? = null, madeBefore: String? = null): Result<AgentPublisher.Outcome> = runCatching {
        val resolved = (target() as? AgentTarget.Resolution.Resolved)?.host
            ?: error("Choose which Git host to publish to first.")
        check(resolved.id == plan.host.id) { "Another Git host was chosen since you reviewed this. Start publishing again." }
        val token = signIn(resolved)
        // It is on the host by now, so a full phone loses this note and nothing else.
        fun note(there: ChangeSet, ids: List<String>, branch: String) { runCatching {
            recordApplied(recordId, there, AgentRunRecording.written(there) + ids.filter { it.isNotBlank() }.map { RunEvent.CommitMade(it, branch, Words.of(message)) })
        } }
        try {
            publisher.publish(resolved, token, plan, message, engine, summary, madeBefore).also { note(plan.approved, it.commitIds, it.branch) }
        } catch (e: AgentPublisher.HalfSent) {
            if (!e.arrived.isEmpty) note(e.arrived, e.commitIds, e.branch)
            throw e
        }
    }

    /** ONE explicit CI check (the user tapped Check CI): never polls. See [AgentPublisher.checkCi]. */
    suspend fun checkCi(host: GitHost, sha: String): Result<CiState> = runCatching {
        val token = signIn(host)
        publisher.checkCi(host, token, sha)
    }

    /** Starts a workflow only for a prepared [DispatchRequest] the user confirmed; refuses otherwise. */
    suspend fun runWorkflow(request: DispatchRequest, confirmed: Boolean): Result<Unit> = runCatching {
        check(confirmed) { "workflow run not confirmed" }
        val token = signIn(request.host)
        publisher.runWorkflow(request, token, confirmed)
    }

    companion object {
        /** Not a tool: the question before a file that may hold a key goes to a model in the cloud. */
        const val READ_PRIVATE = "read_private_file"
        const val SHOW_PRINTED = "show_printed_words"
        private const val PRINTED_KEPT = "the user keeps what this printed on the phone, because it may hold a key or a password; go on without it"
        private const val NOT_GIVEN = "the user keeps this file on the phone, because it may hold a key or a password"
        private const val NOBODY_TO_ASK = "Fonebrew kept this file on the phone, because it may hold a key or a password. Work without it and say so"

        private const val AGENT_SYSTEM =
            "You are a precise coding agent working on the user's own repository. You make the " +
                "smallest change that fully meets the objective. You output complete file bodies " +
                "only, in the requested block format, and nothing else."

        private val BLOCK = Regex("<<<FILE\\s+(.+?)>>>\\r?\\n(.*?)<<<END>>>", RegexOption.DOT_MATCHES_ALL)

        /** Parse the model's `<<<FILE path>>> … <<<END>>>` blocks into (path, newText) pairs. Pure. */
        fun parseFileBlocks(raw: String): List<Pair<String, String>> =
            BLOCK.findAll(raw).map { m ->
                val path = m.groupValues[1].trim()
                val body = m.groupValues[2].removeSuffix("\n").removeSuffix("\r")
                path to body
            }.filter { it.first.isNotEmpty() }.toList()

        /**
         * One commit for the whole change set: get-ref → tree → commit → update-ref.
         *
         * **Graph-wave lane D:** moved from a private instance method to `internal` in the
         * companion object, taking [transport] explicitly instead of reading an instance field —
         * [AgentRepoRunner]'s own constructor needs a real [GitHostStore]/[ModelRegistry]/
         * [EngineProvider] (all Android/Context-dependent, none fakeable in a plain JVM test — see
         * `AgentRepoRunnerCommitTest`'s own header comment), so this call site had **zero** test
         * coverage before lane D (`AgentRepoParseTest` only ever exercised [parseFileBlocks]).
         * Behavior is byte-identical to before; only the visibility/shape changed, exactly so a
         * test can drive it with a fake [GitTransport] (the same idiom `GitEditTest` already
         * uses) without needing the rest of [AgentRepoRunner]'s heavy dependencies at all.
         */
        internal suspend fun squashedCommit(transport: GitTransport, host: GitHost, token: String, changeSet: ChangeSet, message: String): Result<List<String>> = runCatching {
            val files = changeSet.effective.filter { it.op != ChangeOp.DELETE }.map { it.path to it.newText }
            // A reviewed deletion is a real change: a tree entry with sha null on the base tree.
            val deletions = changeSet.effective.filter { it.op == ChangeOp.DELETE }.map { it.path }
            require(files.isNotEmpty() || deletions.isNotEmpty()) { "There is nothing to commit." }
            suspend fun exec(req: dev.fonebrew.domain.git.GitRequest): String {
                val r = transport.execute(req)
                if (r.code !in 200..299) error(Trouble.answered(host.displayName, r.code, Trouble.reasonIn(r.body)))
                return r.body
            }
            val headSha = parseRefSha(exec(GitTreeApi.getRef(host, token)))
            val baseTree = JSONObject(exec(GitTreeApi.getCommit(host, headSha, token))).getJSONObject("tree").getString("sha")
            val modes = GitTreeApi.modes(baseTree, files.map { it.first }) { exec(GitTreeApi.getTree(host, it, token)) }
            val newTree = JSONObject(exec(GitTreeApi.createTree(host, baseTree, files, token, deletions, modes))).getString("sha")
            // They read that way already: a commit would have nothing in it.
            if (newTree == baseTree) return@runCatching emptyList()
            val newCommit = JSONObject(exec(GitTreeApi.createCommit(host, message, newTree, headSha, token))).getString("sha")
            exec(GitTreeApi.updateRef(host, newCommit, token))
            listOf(newCommit)
        }

        /** Fallback: one Contents-API commit per file (CREATE/MODIFY via PUT, DELETE via the blob sha;
         *  a delete that cannot be applied fails the whole call naming the file - never skipped). It ends at the
         *  first file that fails, and when others are there by then it says so with [AgentPublisher.HalfSent].
         *  See [squashedCommit]'s own KDoc for why this moved to the companion object in lane D. */
        internal suspend fun perFileCommit(transport: GitTransport, host: GitHost, token: String, changeSet: ChangeSet, message: String): Result<List<String>> = runCatching {
            val edit = GitEdit(transport)
            val ids = mutableListOf<String>()
            suspend fun send(req: dev.fonebrew.domain.git.GitRequest): String {
                val r = transport.execute(req)
                if (r.code !in 200..299) error(Trouble.answered(host.displayName, r.code, Trouble.reasonIn(r.body)))
                return r.body
            }
            fun commitIn(body: String) = JSONObject(body).optJSONObject("commit")?.optString("sha").orEmpty()
            // An earlier try may have put it there without its answer coming back. Then this is where the branch stands with it.
            suspend fun landed(fc: FileChange): String? =
                if (fc.op == ChangeOp.DELETE || edit.open(host, token, fc.path).getOrNull()?.text != fc.newText) null
                else runCatching { parseRefSha(send(GitTreeApi.getRef(host, token))) }.getOrNull()
            val all = changeSet.effective
            for ((i, fc) in all.withIndex()) try {
                when (fc.op) {
                    ChangeOp.CREATE -> ids += commitIn(send(GitContentsApi.putFile(host, fc.path, fc.newText, message, null, token)))
                    ChangeOp.MODIFY -> {
                        val state = edit.open(host, token, fc.path).getOrThrow()
                        ids += edit.commit(host, token, state, fc.newText, message).getOrThrow()
                    }
                    ChangeOp.DELETE -> {
                        val sha = JSONObject(send(GitContentsApi.getFile(host, fc.path, token))).optString("sha").ifBlank { error("${host.displayName} didn't say which version it has.") }
                        ids += commitIn(send(GitContentsApi.deleteFile(host, fc.path, message, sha, token)))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val there = landed(fc)
                if (there != null) { ids += there; continue }
                val why = "${fc.path} couldn't be ${when (fc.op) { ChangeOp.CREATE -> "made"; ChangeOp.MODIFY -> "changed"; ChangeOp.DELETE -> "deleted" }}. " + Trouble.of(e, "Try again.")
                if (i == 0) throw IllegalStateException(why, e)
                throw AgentPublisher.HalfSent(host.branch, ChangeSet(all.take(i)), ChangeSet(all.drop(i)), ids, why, e)
            }
            ids
        }

        /** The success line for a commit: adds, changes and deletes stated separately (never a bare
         *  file count that could hide a dropped deletion). Counts the effective, approved set. */
        fun describeCommit(changeSet: ChangeSet, ids: List<String>): String {
            val ops = changeSet.effective.groupingBy { it.op }.eachCount()
            return "committed: ${ops[ChangeOp.CREATE] ?: 0} added, ${ops[ChangeOp.MODIFY] ?: 0} changed, " +
                "${ops[ChangeOp.DELETE] ?: 0} deleted (${ids.size} commit${if (ids.size == 1) "" else "s"})"
        }

        /**
         * Writes one `surface = "agent"` ledger row for a finished proposal call. Provider-reported
         * usage when the engine gave any; otherwise the tokenizer's own counts flagged estimated;
         * if neither is known, no row (see [LedgerCapture.agentRun]). On-device is recorded as
         * on-device at zero cost. Companion + explicit deps so a JVM test drives it without Android.
         */
        internal suspend fun recordAgentUsage(
            spec: dev.fonebrew.domain.model.ModelSpec,
            tokenizerId: String,
            reported: UsageReport?,
            countTokens: suspend (String) -> Int,
            promptText: String,
            outputText: String,
            startedAt: Long,
            finishedAt: Long,
            runId: String,
            appendLedger: suspend (LedgerEntry) -> Unit,
            priceFor: (String) -> UsagePricing,
            recordFreeTier: (String, Long, Long) -> Unit,
            till: dev.fonebrew.domain.cost.Till = dev.fonebrew.domain.cost.Till(),
        ) {
            val tier = if (spec.isOnDevice) Tier.ON_DEVICE else Tier.CLOUD
            val usage = reported?.takeIf { it.totalTokens > 0 }
            val estIn = if (usage == null) runCatching { countTokens(promptText).toLong() }.getOrNull() else null
            val estOut = if (usage == null) runCatching { countTokens(outputText).toLong() }.getOrNull() else null
            val entry = LedgerCapture.agentRun(
                timestampMillis = finishedAt,
                runId = runId,
                projectId = null,
                model = spec.id,
                provider = spec.providerId ?: "on-device",
                tier = tier,
                reported = usage,
                estimatedIn = estIn,
                estimatedOut = estOut,
                latencyMs = finishedAt - startedAt,
                priceMinor = { u -> till.take(u, priceFor(tokenizerId)) },
            ) ?: return
            if (usage != null) spec.providerId?.let { recordFreeTier(it, usage.inputTokens, usage.outputTokens) }
            appendLedger(entry)
        }

        internal fun parseRefSha(body: String): String {
            val trimmed = body.trimStart()
            val obj = if (trimmed.startsWith("[")) JSONArray(body).getJSONObject(0) else JSONObject(body)
            return obj.getJSONObject("object").getString("sha")
        }

        /**
         * **Graph-wave lane D.** Mints one [CommitAnchor] node per entry in [ids] (a squashed
         * commit returns exactly one; the per-file fallback returns one per file — see
         * [CommitAnchor.node]'s own KDoc for why this is one-call-per-sha, not a single node) and,
         * when [treeRepository] is non-null, inserts each into the real message tree. A no-op
         * (mints nothing, inserts nothing) when [treeRepository] is null — the default, and
         * exactly the pre-lane-D behavior for a caller that hasn't wired one.
         *
         * The commit is on the host by now, so a note that can't be written (a full phone) is lost and nothing else:
         * a throw from here would read as "it was not published".
         *
         * `internal` + companion-object (not an instance method) for the same testability reason
         * [squashedCommit]/[perFileCommit] moved: a test can call this directly with a fake
         * [MessageTreeRepository] (real fake DAOs, no Room/Android — the same idiom
         * `ThreadObserverTest` already uses) without constructing a full [AgentRepoRunner].
         */
        internal suspend fun recordCommitAnchors(
            treeRepository: MessageTreeRepository?,
            host: GitHost,
            ids: List<String>,
            message: String,
            clock: () -> Long,
            idGen: () -> String,
        ) {
            val repo = treeRepository ?: return
            try {
                val repoRef = CommitAnchor.repoRef(host)
                for (sha in ids) {
                    repo.insert(CommitAnchor.node(id = idGen(), sha = sha, repoRef = repoRef, createdAt = clock(), label = message))
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) {}
        }
    }
}
