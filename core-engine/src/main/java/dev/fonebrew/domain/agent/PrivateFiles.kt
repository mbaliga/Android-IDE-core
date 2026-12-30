package dev.fonebrew.domain.agent

/**
 * Files that hold a key or a password. A model on this phone may read them like any other; one in the cloud
 * gets one only after the person has said so, for that file. A file can say what it is by its name, or by
 * what stands in it.
 */
object PrivateFiles {
    private val NAMES = setOf(
        ".npmrc", ".netrc", "_netrc", ".pypirc", ".htpasswd", ".pgpass", ".git-credentials", ".dockercfg", "credentials", "local.properties", "keystore.properties", "key.properties",
        "id_rsa", "id_dsa", "id_ecdsa", "id_ed25519", "google-services.json", "googleservice-info.plist",
    )
    private val ENDS = listOf(".pem", ".key", ".p12", ".pfx", ".jks", ".keystore", ".p8", ".ppk", ".tfvars", ".kdbx", ".asc", ".gpg")
    private val SHOWN = listOf("example", "sample", "template", "dist")
    private val SPEAKING = Regex("(^|[._-])(secrets?|credentials?|service[._-]?account)([._-]|$)")

    fun byName(path: String): Boolean {
        val name = path.substringAfterLast('/').lowercase()
        // An example of such a file is there to be read.
        if (name.split('.', '-', '_').any { it in SHOWN }) return false
        val data = name.substringAfterLast('.', "") in setOf("", "json", "yml", "yaml", "toml", "ini", "cfg", "conf", "properties", "txt", "xml", "env")
        return name == ".env" || name.startsWith(".env.") || name.endsWith(".env") || name in NAMES || ENDS.any(name::endsWith) || (data && SPEAKING.containsMatchIn(name))
    }

    private val KEYS = listOf(
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY"),
        Regex("\\b(sk|pk|rk|ghp|gho|ghs|github_pat|glpat|xox[abpr]|AKIA|AIza)[-_A-Za-z0-9]{16,}"),
    )
    private val WRITTEN_OUT = Regex("(?i)(password|passwd|api[ _-]?key|secret|token)[\"']?\\s*[:=]\\s*[\"']([^\"'\\s$<{]{12,})[\"']")

    /** Code speaks of tokens and passwords all the time; only one that is written out in it counts. */
    fun byText(text: String): Boolean = KEYS.any { it.containsMatchIn(text) } ||
        WRITTEN_OUT.findAll(text).any { m -> m.groupValues[2].let { v -> v.any(Char::isDigit) && v.any(Char::isLetter) && SHOWN.none { it in v.lowercase() } } }

    /** [repo] as a model in the cloud may see it. [ask] is put once for a file; [chosen] are the ones the person picked for this run by hand. */
    fun guard(repo: AgentRepo, chosen: Set<String>, ask: suspend (path: String, why: String) -> Boolean): AgentRepo = object : AgentRepo {
        private val said = HashMap<String, Boolean>()
        override suspend fun list(path: String) = repo.list(path)
        override suspend fun read(path: String): RepoOutcome<String> {
            val r = repo.read(path)
            if (r !is RepoOutcome.Ok || path in chosen) return r
            val why = when {
                byName(path) -> "Files with this name usually hold keys or passwords."
                byText(r.value) -> "Something in it looks like a key or a password."
                else -> return r
            }
            return if (said.getOrPut(path) { ask(path, why) }) r else RepoOutcome.Failed("the user keeps this file on the phone, because it may hold a key or a password")
        }
    }
}
