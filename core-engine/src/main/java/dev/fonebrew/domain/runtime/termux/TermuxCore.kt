package dev.fonebrew.domain.runtime.termux

import java.security.SecureRandom

/**
 * Termux's own filesystem layout and the rules for building a command line for it. Pure; no
 * Android. Termux's RUN_COMMAND takes an executable PATH and an ARGV — nothing expands `$PREFIX`
 * or `~` for us, and nothing we do may reach `eval`. So paths are normalised here against the
 * known Termux prefix, and everything else travels as argv ([ShellQuote] is only for the places a
 * script text is unavoidable, and it is tested against a real shell).
 */
object TermuxPaths {
    const val PREFIX = "/data/data/com.termux/files/usr"
    const val HOME = "/data/data/com.termux/files/home"
    const val SH = "$PREFIX/bin/sh"
    const val JOBS_ROOT = "$HOME/.fonebrew/jobs"

    fun bin(name: String): String {
        require(Regex("[A-Za-z0-9._+-]{1,64}").matches(name) && name != "." && name != "..") { "bad executable name" }
        return "$PREFIX/bin/$name"
    }

    /**
     * `$PREFIX/bin/x`, `${PREFIX}/bin/x`, `$HOME/x` and `~/x` expand to their absolute form; an
     * absolute path under the Termux prefix, Termux home or `/system/bin` passes; anything else (another
     * variable, a backtick, a `..` segment, a relative path, NUL) is refused rather than guessed at.
     */
    fun normalizeExecutable(raw: String): String {
        val expanded = expandRoots(raw.trim())
        validateAbsolute(expanded, allowedRoots = listOf(PREFIX, HOME, "/system/bin"))
        return expanded
    }

    /** Working directory: same expansion; `~` alone is the home. Must end up under the Termux home or prefix. */
    fun normalizeWorkDir(raw: String?, home: String = HOME): String {
        val r = raw?.trim().orEmpty().ifEmpty { "~" }
        val expanded = if (r == "~") home else if (r.startsWith("~/")) home + r.removePrefix("~") else expandRoots(r)
        validateAbsolute(expanded, allowedRoots = listOf(home, HOME, PREFIX, "/sdcard", "/storage"))
        return expanded
    }

    private fun expandRoots(s: String): String = when {
        s.startsWith("\$PREFIX/") -> PREFIX + s.removePrefix("\$PREFIX")
        s.startsWith("\${PREFIX}/") -> PREFIX + s.removePrefix("\${PREFIX}")
        s.startsWith("\$HOME/") -> HOME + s.removePrefix("\$HOME")
        s.startsWith("\${HOME}/") -> HOME + s.removePrefix("\${HOME}")
        s.startsWith("~/") -> HOME + s.removePrefix("~")
        else -> s
    }

    private fun validateAbsolute(p: String, allowedRoots: List<String>) {
        require(p.startsWith("/")) { "path must be absolute (or start with \$PREFIX/, \$HOME/ or ~/): '${p.take(60)}'" }
        require(p.none { it == '\u0000' || it == '$' || it == '`' || it == '\n' || it == '\r' }) { "path contains a shell metacharacter" }
        require(p.split('/').none { it == ".." }) { "path must not contain '..'" }
        require(allowedRoots.any { p == it || p.startsWith("$it/") }) { "path is outside the allowed Termux roots: '${p.take(60)}'" }
    }
}

/** POSIX single-quote quoting: the one transformation that is safe for every byte except NUL. */
object ShellQuote {
    fun one(s: String): String {
        require(s.none { it == '\u0000' }) { "NUL cannot appear in a shell word" }
        return "'" + s.replace("'", "'\\''") + "'"
    }

    fun join(args: List<String>): String = args.joinToString(" ") { one(it) }

    /** Environment variable names are the one thing that cannot be quoted: they must be plain. */
    fun requireEnvName(name: String): String {
        require(Regex("[A-Za-z_][A-Za-z0-9_]{0,63}").matches(name)) { "invalid environment variable name '${name.take(40)}'" }
        return name
    }
}

/**
 * Request correlation that cannot alias. Ids are 128 random bits (never a hash of anything), the
 * PendingIntent identity is made unique by BOTH a per-request data URI and a monotonically
 * increasing request code (PendingIntent identity ignores extras, so a hash-derived code could hand
 * two requests the same PendingIntent), and a result is accepted only with the nonce issued for
 * that very request.
 */
object TermuxCorrelation {
    const val SCHEME = "fonebrew-termux"
    private val random = SecureRandom()
    private val counter = java.util.concurrent.atomic.AtomicInteger(1)

    fun newId(): String = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun newNonce(): String = newId()

    fun nextRequestCode(): Int = counter.getAndUpdate { if (it == Int.MAX_VALUE) 1 else it + 1 }

    /** The data URI that makes this request's PendingIntent distinct from every other. */
    fun resultUri(id: String): String { require(isValidId(id)); return "$SCHEME://result/$id" }

    fun idFromUri(uri: String?): String? =
        uri?.takeIf { it.startsWith("$SCHEME://result/") }?.removePrefix("$SCHEME://result/")?.takeIf(::isValidId)

    fun isValidId(id: String): Boolean = Regex("[0-9a-f]{32}").matches(id)
}

/**
 * What Termux's RUN_COMMAND plugin reports, kept as TWO separate channels exactly as upstream
 * documents them: `err` is the PLUGIN's own status (it equals `Activity.RESULT_OK`, which is -1,
 * when the plugin ran the command — it is not a process exit code and must not be "fixed" to 0) and
 * `exitCode` is the command's. Success needs both: plugin ok AND exit 0.
 */
object TermuxPluginResult {
    const val PLUGIN_OK = -1  // android.app.Activity.RESULT_OK

    data class Parsed(val pluginOk: Boolean, val pluginMessage: String?, val exitCode: Int?)

    fun parse(err: Int?, errmsg: String?, exitCode: Int?): Parsed {
        val ok = err == PLUGIN_OK
        return Parsed(ok, errmsg?.takeIf { it.isNotBlank() && !ok }, exitCode)
    }

    fun succeeded(p: Parsed): Boolean = p.pluginOk && p.exitCode == 0
}
