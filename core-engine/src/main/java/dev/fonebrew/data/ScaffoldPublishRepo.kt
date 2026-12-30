package dev.fonebrew.data

import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.ide.ProjectScaffold
import dev.fonebrew.domain.ide.ScaffoldPublishApi
import dev.fonebrew.domain.net.Trouble

/**
 * Data-layer orchestration for the IDE last mile: create a repo on the user's host and
 * push a [ProjectScaffold] into it. Same shape as [BuildsRepo]/[IssueBoardRepo] — token
 * provider + [GitTransport], talks only to the user's host.
 *
 * **This has a real, outward side effect** (it creates a repository on the account), so
 * callers MUST gate it behind explicit user confirmation; it is never auto-invoked.
 * Network is owner-verified — there is no host in CI.
 */
class ScaffoldPublishRepo(
    private val transport: GitTransport,
    private val tokenProvider: (hostId: String) -> String?,
) {
    constructor(transport: GitTransport, hostStore: GitHostStore) : this(transport, hostStore::token)

    data class Result(
        val ok: Boolean,
        /** True once the repo create returned 2xx (so partial pushes are diagnosable). */
        val createdRepo: Boolean,
        val pushed: Int,
        val total: Int,
        val error: String? = null,
    )

    /**
     * Create [repoName] on [host] and push the files generated from [spec]. Returns a
     * [Result] describing how far it got (no exceptions for the caller to catch).
     */
    suspend fun publish(
        host: GitHost,
        spec: ProjectScaffold.AppSpec,
        repoName: String,
        private: Boolean = true,
    ): Result {
        val token = tokenProvider(host.id) ?: return Result(false, false, 0, 0, "${host.displayName} needs a token. Add it in Settings, Dev.")

        val files = runCatching { ProjectScaffold.generate(spec) }.getOrElse {
            return Result(false, false, 0, 0, it.message ?: "invalid spec")
        }
        val total = files.size

        val create = runCatching { transport.execute(ScaffoldPublishApi.createRepo(host, repoName, private, token)) }
            .getOrNull() ?: return Result(false, false, 0, total, "The repository wasn't made. ${host.displayName} couldn't be reached. Check the connection.")
        if (create.code !in 200..299) {
            return Result(false, false, 0, total, "The repository wasn't made. " + Trouble.answered(host.displayName, create.code, Trouble.reasonIn(create.body)))
        }

        var pushed = 0
        for (req in ScaffoldPublishApi.publishRequests(host, repoName, files, token)) {
            val r = runCatching { transport.execute(req) }.getOrNull()
                ?: return Result(false, true, pushed, total, "$pushed of $total files went, and then ${host.displayName} couldn't be reached. Try again.")
            if (r.code !in 200..299) {
                return Result(false, true, pushed, total, "$pushed of $total files went. " + Trouble.answered(host.displayName, r.code, Trouble.reasonIn(r.body)))
            }
            pushed++
        }
        return Result(true, true, pushed, total, null)
    }
}
