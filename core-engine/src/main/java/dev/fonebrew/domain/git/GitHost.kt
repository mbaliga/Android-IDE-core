package dev.fonebrew.domain.git

/**
 * A connected Git host the user owns — the foundation shared by tree-sovereignty
 * and the coding assistant (docs/design/). Every host here is a **watched object**:
 * opt-in, visible, and the app talks only to it. The token is NOT stored here — it
 * lives encrypted in the Android Keystore (see data/GitHostStore).
 *
 * GitHub and Gitea/Forgejo share the `/contents/` REST API, and reading and writing
 * files there goes through it. GitLab, Bitbucket and a plain Git address have no such
 * shared API, so files there are read and written with Git itself ([usesGitForFiles],
 * domain/git/RepoMirror), which works on any server. Chats and loops always travel by Git.
 */
enum class GitHostKind(
    val label: String,
    val needsBaseUrl: Boolean,
    /** Where the kind lives when the person gives no address of their own. */
    val defaultBaseUrl: String = "",
    /** Files are read and written with Git, not with a REST call per file. */
    val usesGitForFiles: Boolean = false,
    /** What the host calls a request to merge a branch, or null when it has none. */
    val mergeRequestName: String? = "pull request",
    /** The host runs builds this app can list and start. */
    val hasBuilds: Boolean = true,
) {
    GITHUB("GitHub", false),
    GITEA("Gitea / Forgejo", true),
    GITLAB("GitLab", false, "https://gitlab.com", usesGitForFiles = true, mergeRequestName = "merge request"),
    BITBUCKET("Bitbucket", false, "https://bitbucket.org", usesGitForFiles = true),
    PLAIN("Any Git address", true, usesGitForFiles = true, mergeRequestName = null, hasBuilds = false);

    /** Gitea reads `token`, every other host here reads a bearer token. */
    fun authorization(token: String): String = if (this == GITEA) "token $token" else "Bearer $token"

    val accept: String get() = if (this == GITHUB) "application/vnd.github+json" else "application/json"
}

data class GitHost(
    val id: String,
    val displayName: String,
    val kind: GitHostKind,
    /** Instance URL for Gitea or your own GitLab (e.g. https://gitea.example.com); the whole address
     *  of the repository for [GitHostKind.PLAIN]; ignored for GitHub and Bitbucket. */
    val baseUrl: String,
    /** The account or group; may hold slashes on GitLab. The sign-in name for [GitHostKind.PLAIN]. */
    val owner: String,
    val repo: String,
    val branch: String,
    val authorName: String,
    val authorEmail: String,
)

/** The address Git itself uses for this repository. */
val GitHost.remoteUrl: String
    get() = when (kind) {
        GitHostKind.GITHUB -> "https://github.com/$owner/$repo.git"
        GitHostKind.GITEA -> "${baseUrl.trimEnd('/')}/$owner/$repo.git"
        GitHostKind.GITLAB -> "${baseUrl.ifBlank { kind.defaultBaseUrl }.trimEnd('/')}/$owner/$repo.git"
        GitHostKind.BITBUCKET -> "${kind.defaultBaseUrl}/$owner/$repo.git"
        GitHostKind.PLAIN -> baseUrl.trim()
    }

/** What a person sees for this repository: `owner/repo`, or the address when there is no such pair. */
val GitHost.title: String get() = if (kind == GitHostKind.PLAIN) displayName else "$owner/$repo"

/** What a person types to name one repository, read into its parts. */
object RepoAddress {
    data class Parts(val owner: String, val repo: String)

    /** `workspace/repo`, or its page or clone address on Bitbucket. Null when it is neither. */
    fun bitbucket(text: String): Parts? {
        val t = text.trim().removeSuffix("/").removeSuffix(".git")
        val path = when {
            t.startsWith("git@bitbucket.org:") -> t.substringAfter(':')
            "://" in t -> {
                val after = t.substringAfter("://").substringAfter('@')
                if (after.substringBefore('/').lowercase() != "bitbucket.org") return null
                after.substringAfter('/', "")
            }
            else -> t
        }
        val p = path.split('/').filter { it.isNotBlank() }
        // A page inside the repository (…/src/main) still names it.
        return if (p.size < 2 || p.any { ' ' in it }) null else if (p.size > 2 && "://" !in t) null else Parts(p[0], p[1].removeSuffix(".git"))
    }

    /** The name to show for a plain address: its last piece. Null when Git couldn't use it. */
    fun plainName(text: String): String? {
        val url = try { dev.fonebrew.domain.gitcore.transport.RemoteUrl.parse(text) } catch (_: Exception) { return null }
        val path = when (url) {
            is dev.fonebrew.domain.gitcore.transport.RemoteUrl.Http -> url.path
            is dev.fonebrew.domain.gitcore.transport.RemoteUrl.Ssh -> url.path
        }
        return path.trimEnd('/').substringAfterLast('/').removeSuffix(".git").takeIf { it.isNotBlank() }
    }
}
