package dev.fonebrew.data

import dev.fonebrew.domain.agent.DispatchRequest
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.agent.PublishChoice
import dev.fonebrew.domain.agent.PublishPlan
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.git.CiState
import dev.fonebrew.domain.git.GitActionsApi
import dev.fonebrew.domain.git.GitApiResult
import dev.fonebrew.domain.git.GitBranchApi
import dev.fonebrew.domain.git.GitBuild
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitPullRequestApi
import dev.fonebrew.domain.git.GitRequest
import dev.fonebrew.domain.git.GitTreeApi
import dev.fonebrew.domain.net.Trouble

/**
 * The write side of the agent, behind the user's explicit choices: commit (direct or onto a new
 * branch), open a pull request, check CI once, start a workflow once. Plain deps (transport,
 * tree store, clock) so a JVM test drives it with a fake transport. It never decides anything:
 * it is handed a [PublishPlan] (built only from an explicit choice and a non-empty approved set)
 * or a confirmed [DispatchRequest]. Host behaviour is owner-verified.
 */
class AgentPublisher(
    private val transport: GitTransport,
    private val treeRepository: MessageTreeRepository? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGen: () -> String = { java.util.UUID.randomUUID().toString() },
    private val mirrors: GitMirrors? = null,
) {
    data class Outcome(
        val branch: String,
        val commitIds: List<String>,
        val pullRequest: GitPullRequestApi.PullRequest?,
        /** Set when the commit landed but the pull request could not be opened. */
        val pullRequestProblem: String?,
    ) {
        /** Every file read as it should on [branch] before anything was sent, so nothing was. */
        val allThere: Boolean get() = commitIds.isEmpty()
        /** The commit to check CI for: the last commit made. */
        val headSha: String? get() = commitIds.lastOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * Publishing broke off partway. [arrived] is on [branch] already, as [commitIds], and only [left] still waits.
     * [made] says that [branch] is a new one that is there now, so that the next try goes on with it.
     */
    class HalfSent(
        val branch: String, val arrived: ChangeSet, val left: ChangeSet, val commitIds: List<String>,
        val why: String, cause: Throwable?, val made: Boolean = false, message: String = parted(arrived, left, branch, why),
    ) : IllegalStateException(message, cause) {
        private companion object {
            fun parted(arrived: ChangeSet, left: ChangeSet, branch: String, why: String): String {
                fun of(c: ChangeSet, one: String, more: String) = c.effective.map { it.path }.let { p ->
                    if (p.size == 1) "The change to ${p[0]} $one" else "The changes to ${p.dropLast(1).joinToString(", ")} and ${p.last()} $more"
                }
                return "${of(arrived, "is", "are")} on $branch now. ${of(left, "isn't", "aren't")}. $why Publish again to send only what is missing."
            }
        }
    }

    /** One squashed commit (per-file fallback) on [host]'s branch, then the tree anchors. Empty when the files read that way already. */
    suspend fun commitTo(host: GitHost, token: String, changeSet: ChangeSet, message: String): List<String> {
        if (host.kind.usesGitForFiles) return commitByGit(host, token, changeSet, message, host.branch)
        suspend fun note(ids: List<String>) = AgentRepoRunner.recordCommitAnchors(treeRepository, host, ids, message, clock, idGen)
        return AgentRepoRunner.squashedCommit(transport, host, token, changeSet, message).getOrElse { e ->
            // Sent by itself it would be written over just the same.
            if (e is GitTreeApi.NotAFile || e is kotlinx.coroutines.CancellationException) throw e
            try {
                AgentRepoRunner.perFileCommit(transport, host, token, changeSet, message).getOrThrow()
            } catch (half: HalfSent) {
                note(half.commitIds); throw half
            }
        }.also { note(it) }
    }

    /**
     * One commit made and pushed with Git, on top of the branch as [publish] has just found it. [onto] may be a branch that
     * isn't there yet: it appears with this commit on it. Someone else's newer push is never written
     * over; it is said, and nothing changes on the host.
     */
    private suspend fun commitByGit(host: GitHost, token: String, changeSet: ChangeSet, message: String, onto: String): List<String> {
        val mirror = (mirrors ?: error("Git isn't set up here.")).of(host, token)
        mirror.ready()
        val files = changeSet.effective.associate { it.path to if (it.op == dev.fonebrew.domain.diff.ChangeOp.DELETE) null else it.newText.toByteArray() }
        require(files.isNotEmpty()) { "There is nothing to commit." }
        val id = mirror.commit(files, message, onto) ?: return emptyList()
        return listOf(id).also { AgentRepoRunner.recordCommitAnchors(treeRepository, host.copy(branch = onto), it, message, clock, idGen) }
    }

    /**
     * Direct = one commit on the host's branch. BranchAndPr = create the branch from the base head,
     * commit onto it, open the pull request. A failure midway states exactly what already exists on
     * the host; nothing is rolled back or deleted automatically.
     *
     * The changes may have waited a while for their yes, so each file is looked at once more first, and
     * nothing at all is sent when one of them has changed. Those that read as they should already are left out, so
     * publishing again after an answer got lost never makes a commit with nothing in it.
     *
     * [madeBefore] is the branch that an earlier try made before it broke off ([HalfSent]). This one goes on with it.
     */
    suspend fun publish(host: GitHost, token: String, plan: PublishPlan, message: String, engine: EngineBadge, summary: String?, madeBefore: String? = null): Outcome {
        suspend fun look(at: GitHost) = dev.fonebrew.domain.agent.StillAsRead.look(agentRepoFor(transport, mirrors, at, token), plan.approved)
        val now = look(host)
        now.problem?.let { error(it) }
        // What an earlier try sent is on the branch that it made, and not where that began.
        val goesOn = plan.choice is PublishChoice.BranchAndPr && plan.targetBranch == madeBefore
        val left = if (goesOn) look(host.copy(branch = plan.targetBranch)).left else now.left
        if (left.isEmpty && !goesOn) return Outcome(host.branch, emptyList(), null, null)
        return when (plan.choice) {
            is PublishChoice.Direct -> Outcome(host.branch, commitTo(host, token, left, message), null, null)
            is PublishChoice.BranchAndPr -> {
                val name = plan.targetBranch
                if (host.kind.usesGitForFiles) {
                    val ids = commitByGit(host, token, left, message, name).ifEmpty { return Outcome(host.branch, emptyList(), null, null) }
                    val (pr, problem) = if (host.kind.mergeRequestName == null) null to null else openPullRequest(host, token, plan, name, message, engine, summary)
                    return Outcome(name, ids, pr, problem?.let { "The branch $name and its commit are there, but the ${host.kind.mergeRequestName} wasn't opened. $it" })
                }
                if (name != madeBefore) {
                    val head = AgentRepoRunner.parseRefSha(exec(host, GitTreeApi.getRef(host, token)))
                    val created = send(GitBranchApi.createBranch(host, name, head, token))
                    when (val r = GitBranchApi.parseCreated(host, created.code, created.body)) {
                        is GitApiResult.Err -> error("The branch $name couldn't be made. " + said(host, r.error))
                        is GitApiResult.Ok -> Unit
                    }
                }
                val ids = try {
                    if (left.isEmpty) emptyList() else commitTo(host.copy(branch = name), token, left, message)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: HalfSent) {
                    throw HalfSent(name, e.arrived, e.left, e.commitIds, e.why, e, made = true)
                } catch (e: Exception) {
                    val why = Trouble.of(e, "Try again.")
                    val stands = if (name == madeBefore) "Nothing more was added to the branch $name." else "The branch $name was made on ${host.displayName}, but the commit didn't go through, so the branch is there with nothing new on it."
                    throw HalfSent(name, ChangeSet(emptyList()), left, emptyList(), why, e, made = true, message = "$stands $why")
                }
                val (pr, problem) = openPullRequest(host, token, plan, name, message, engine, summary)
                Outcome(name, ids, pr, problem?.let { "The branch $name and its commit are there, but the pull request wasn't opened. $it" })
            }
        }
    }

    /** The request, or why it could not be opened. The commit is already there either way. */
    private suspend fun openPullRequest(
        host: GitHost, token: String, plan: PublishPlan, head: String, message: String, engine: EngineBadge, summary: String?,
    ): Pair<GitPullRequestApi.PullRequest?, String?> = try {
        val body = GitPullRequestApi.body(engine.name, engine.cloud, summary)
        val resp = send(GitPullRequestApi.create(host, message.take(200), body, head, plan.baseBranch, token, draft = plan.draft))
        when (val r = GitPullRequestApi.parseCreated(resp.code, resp.body)) {
            is GitApiResult.Ok -> r.value to null
            is GitApiResult.Err -> null to said(host, r.error)
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null to Trouble.of(e, "It didn't go through. Try again.")
    }

    /**
     * ONE explicit CI check (the user tapped Check CI): never polls. GitHub: check runs and the
     * combined commit status (two read-only GETs, folded by [GitActionsApi.ciState]); Gitea/Forgejo:
     * combined status only (no check-runs API).
     */
    suspend fun checkCi(host: GitHost, token: String, sha: String): CiState {
        val checks = if (host.kind == GitHostKind.GITHUB) {
            val resp = send(GitActionsApi.checkRuns(host, sha, token))
            (GitActionsApi.parseCheckRuns(resp.code, resp.body) as? GitApiResult.Ok)?.value
                ?: error(Trouble.answered(host.displayName, resp.code, Trouble.reasonIn(resp.body)))
        } else null
        val resp = send(GitActionsApi.combinedStatus(host, sha, token))
        val statuses = (GitActionsApi.parseCombinedStatus(resp.code, resp.body) as? GitApiResult.Ok)?.value
            ?: error(Trouble.answered(host.displayName, resp.code, Trouble.reasonIn(resp.body)))
        return GitActionsApi.ciState(checks, statuses)
    }

    suspend fun runWorkflow(request: DispatchRequest, token: String, confirmed: Boolean) {
        check(confirmed) { "workflow run not confirmed" }
        val resp = send(GitActionsApi.dispatch(request.host, request.workflow, request.ref, token))
        when (val r = GitActionsApi.parseDispatch(resp.code, resp.body)) {
            is GitApiResult.Ok -> Unit
            is GitApiResult.Err -> error(said(request.host, r.error))
        }
    }

    private fun said(host: GitHost, e: dev.fonebrew.domain.git.GitApiError) = Trouble.answered(host.displayName, e.status, e.message)

    private suspend fun send(b: GitBuild): GitTransport.Resp = when (b) {
        is GitBuild.Ready -> transport.execute(b.request)
        is GitBuild.Invalid -> error(b.reason)
        is GitBuild.Unsupported -> error(b.message)
    }

    private suspend fun exec(host: GitHost, req: GitRequest): String {
        val r = transport.execute(req)
        if (r.code !in 200..299) error(Trouble.answered(host.displayName, r.code, Trouble.reasonIn(r.body)))
        return r.body
    }
}
