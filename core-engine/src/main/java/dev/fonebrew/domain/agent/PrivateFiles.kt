package dev.fonebrew.domain.agent

import dev.fonebrew.domain.drift.ActKind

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

    /** A name that ends in one of these holds the thing itself; `tokenLimit` and `secretName` don't. */
    private const val NAMED = "(password|passwd|passphrase|secret|token|api[_-]?key|access[_-]?key|secret[_-]?key|private[_-]?key|auth[_-]?key)"
    private val WRITTEN_OUT = Regex("(?i)$NAMED[\"']?\\s*[:=]\\s*[\"']([^\"'\\s$<{]{8,})[\"']")
    private val SETTING = Regex("(?im)^\\s*(?:export\\s+|-\\s+)?[\\w.-]*$NAMED\\s*[:=]\\s*([^\\s\"'#$<>{}()]{8,})\\s*(?:#.*)?$")
    /** Here the word after "password =" is a name in the program, not the password. */
    private val PROGRAMS = setOf("kt", "kts", "java", "scala", "py", "js", "mjs", "cjs", "ts", "tsx", "jsx", "vue", "svelte", "go", "rs", "c", "h", "cc", "cpp", "hpp", "cs", "swift", "m", "mm", "dart", "rb", "php", "lua", "r", "jl", "ex", "exs", "erl", "hs", "ml", "clj", "zig", "css", "scss", "less", "html", "md")

    /** Code speaks of tokens and passwords all the time; only one that is written out counts. */
    fun byText(text: String, path: String = ""): Boolean = KeyShapes.any(text) || writtenOut(WRITTEN_OUT, text) ||
        (path.substringAfterLast('.', "").lowercase() !in PROGRAMS && writtenOut(SETTING, text))

    private fun writtenOut(how: Regex, text: String) = how.findAll(text).any { m ->
        val v = m.groupValues[2]
        v.any(Char::isDigit) && v.any(Char::isLetter) && SHOWN.none { it in v.lowercase() } && "your" !in v.lowercase()
    }

    /**
     * What [tools] that run commands print, as a model in the cloud may see it. [ask] is put for each print that looks like it holds a key; a file's guard can't see one that comes out this way.
     * Without a yes the tool forgets it too, or it would come back in its next answer.
     */
    fun guardPrinted(tools: ToolRegistry, refusal: String, ask: suspend (tool: String, printed: String) -> Boolean): ToolRegistry = ToolRegistry().also { out ->
        tools.all.forEach { t ->
            out.register(if (t.kind != ActKind.COMMAND && t.kind != ActKind.TEST) t else ToolSpec(t.name, t.effect, t.doc, t.params, t.takesBody, t.terminal, t.kind, t.sample, t.bodySplit, t.askAgain, t.asking, t.forget) { a ->
                val r = t.execute(a)
                if (!byText(r.data) && !byText(r.summary)) return@ToolSpec r
                var yes = false
                try { yes = ask(t.name, r.data) } finally { if (!yes) t.forget() }
                // A summary may quote what was printed as well.
                val quotes = byText(r.summary) || r.data.lineSequence().any { it.trim().length >= 8 && it.trim() in r.summary }
                if (yes) r else r.copy(summary = if (quotes) "it ran" else r.summary, data = refusal)
            })
        }
    }

    /** [repo] as a model in the cloud may see it. [ask] is put once for a file; [chosen] are the ones the person picked for this run by hand. */
    fun guard(
        repo: AgentRepo, chosen: Set<String>,
        /** What the model is told about a file it doesn't get. */
        refusal: String = "the user keeps this file on the phone, because it may hold a key or a password",
        ask: suspend (path: String, why: String) -> Boolean,
    ): AgentRepo = object : AgentRepo {
        private val said = HashMap<String, Boolean>()
        override suspend fun list(path: String) = repo.list(path)
        override suspend fun read(path: String): RepoOutcome<String> {
            val r = repo.read(path)
            if (r !is RepoOutcome.Ok || path in chosen) return r
            val why = when {
                byName(path) -> "Files with this name usually hold keys or passwords."
                byText(r.value, path) -> "Something in it looks like a key or a password."
                else -> return r
            }
            return if (said.getOrPut(path) { ask(path, why) }) r else RepoOutcome.Failed(refusal)
        }
    }
}
