package dev.fonebrew.domain.runtime.termux

import java.util.Base64

/**
 * One RUN_COMMAND invocation, as the transport sees it. [executable] is an absolute path and
 * [args] are argv — never a shell line the caller assembled by concatenation.
 */
data class TermuxRun(
    val executable: String,
    val args: List<String>,
    val stdin: String? = null,
    val workDir: String? = null,
    val timeoutMs: Long = 30_000,
)

/**
 * What came back. [pluginOk] and [exitCode] are the two separate channels (see [TermuxPluginResult]);
 * [unreachable] means no result arrived at all (Termux missing, permission denied, timeout) — which says
 * nothing about whether the command ran.
 */
data class TermuxRunResult(
    val pluginOk: Boolean,
    val exitCode: Int?,
    val stdout: String,
    val stderr: String,
    val pluginMessage: String? = null,
    val unreachable: String? = null,
) {
    val ok: Boolean get() = unreachable == null && pluginOk && exitCode == 0

    companion object {
        fun unreachable(why: String) = TermuxRunResult(false, null, "", "", null, why)
    }
}

/** The port the Android RUN_COMMAND bridge implements (and tests implement with a real shell). */
interface TermuxTransport {
    suspend fun run(run: TermuxRun): TermuxRunResult
}

/** What to run as one background job inside Termux. [argv] is the program and its arguments, never a shell line. */
data class TermuxJobSpec(
    val argv: List<String>,
    val workDir: String?,
    val env: Map<String, String> = emptyMap(),
    /** True when [argv] is already a single shell command line the USER typed (`ls | head`); it then runs under `sh -c`. */
    val shellLine: Boolean = false,
) {
    init {
        require(argv.isNotEmpty() && argv.first().isNotEmpty()) { "empty command" }
        require(argv.all { it.none { c -> c == '\u0000' } }) { "NUL in argument" }
        require(!shellLine || argv.size == 1) { "a shell line is exactly one string" }
    }
}

enum class JobState { STARTING, RUNNING, EXITED, LOST, MISSING }

data class JobPoll(
    val state: JobState,
    val exitCode: Int?,
    val outSize: Long,
    val errSize: Long,
    val outChunk: ByteArray,
    val errChunk: ByteArray,
)

sealed interface PollOutcome {
    data class Polled(val poll: JobPoll) : PollOutcome
    /** Termux could not be asked (not that the job failed). The job's own state is UNKNOWN. */
    data class Unreachable(val why: String) : PollOutcome
}

enum class CancelOutcome { CONFIRMED, ALREADY_EXITED, UNCONFIRMED, UNREACHABLE }

/**
 * The job protocol that runs a command in Termux and lets us watch it from outside:
 * a job directory `<jobsRoot>/<id>` holds `job.sh`, live `out`/`err` files, `pid`/`child`, and — only
 * when the command is finished — an atomically-renamed `exit`. Everything we ever need to know about
 * a job (is it running, what did it print so far, how did it end) is therefore *readable from the
 * files*, which is what lets a killed-and-relaunched app reattach to the true state.
 *
 * The scripts are plain POSIX sh with the user's argv embedded through [ShellQuote] and the
 * job directory passed as an argument (validated as 32 hex chars, so it can never be `.`, `..` or a
 * traversal). The pure parts here are executed against a REAL shell in the unit tests.
 */
class TermuxJobRunner(
    private val transport: TermuxTransport,
    private val jobsRoot: String = TermuxPaths.JOBS_ROOT,
    private val sh: String = TermuxPaths.SH,
    /** Where `~` resolves. Termux's home on a phone; a temp directory in tests. */
    private val home: String = TermuxPaths.HOME,
) {
    fun jobDir(id: String): String { require(TermuxCorrelation.isValidId(id)) { "bad job id" }; return "$jobsRoot/$id" }

    /** Writes and starts the job. [LaunchOutcome.NotLaunched] means nothing ran; [Unknown] means we cannot tell (poll to find out). */
    suspend fun launch(id: String, spec: TermuxJobSpec): LaunchOutcome {
        val script = jobScript(jobDir(id), spec, home)
        require(script.length <= MAX_JOB_SCRIPT_CHARS) { "command too large for a Termux job" }
        val r = transport.run(TermuxRun(sh, listOf("-c", LAUNCH, "_", jobDir(id)), stdin = script, workDir = null, timeoutMs = 30_000))
        return when {
            r.unreachable != null -> LaunchOutcome.Unknown(r.unreachable)
            r.ok && r.stdout.lineSequence().any { it.startsWith("launched=") } -> LaunchOutcome.Launched
            !r.pluginOk -> LaunchOutcome.NotLaunched("Termux refused the command: ${r.pluginMessage ?: "plugin error"}")
            else -> LaunchOutcome.NotLaunched("the Termux launcher failed (exit ${r.exitCode}): ${r.stderr.take(200)}")
        }
    }

    suspend fun poll(id: String, outOffset: Long, errOffset: Long, maxChunk: Int = 24 * 1024): PollOutcome {
        require(outOffset >= 0 && errOffset >= 0 && maxChunk in 1..256 * 1024)
        val r = transport.run(TermuxRun(sh, listOf("-c", STATUS, "_", jobDir(id), outOffset.toString(), errOffset.toString(), maxChunk.toString()), timeoutMs = 30_000))
        if (r.unreachable != null) return PollOutcome.Unreachable(r.unreachable)
        if (!r.ok) return PollOutcome.Unreachable("status check failed (plugin ${if (r.pluginOk) "ok" else "error"}, exit ${r.exitCode})")
        return parseStatus(r.stdout)?.let { PollOutcome.Polled(it) } ?: PollOutcome.Unreachable("unreadable status reply")
    }

    suspend fun cancel(id: String, graceSeconds: Int = 5): CancelOutcome {
        require(graceSeconds in 0..60)
        val r = transport.run(TermuxRun(sh, listOf("-c", CANCEL, "_", jobDir(id), graceSeconds.toString()), timeoutMs = (graceSeconds + 10) * 1000L))
        if (r.unreachable != null || !r.ok) return CancelOutcome.UNREACHABLE
        return when (r.stdout.lineSequence().firstOrNull { it.startsWith("cancel=") }?.removePrefix("cancel=")?.trim()) {
            "confirmed", "confirmed_killed" -> CancelOutcome.CONFIRMED
            "already_exited" -> CancelOutcome.ALREADY_EXITED
            else -> CancelOutcome.UNCONFIRMED
        }
    }

    /** Removes the job directory. Only ever called for a validated id, and only after the run is over and drained. */
    suspend fun cleanup(id: String): Boolean =
        transport.run(TermuxRun(sh, listOf("-c", "rm -rf -- \"\$1\"", "_", jobDir(id)), timeoutMs = 30_000)).ok

    /** Deletes job directories that are finished (have an `exit`) or never started, older than [olderThanMinutes]. A running job is never touched. */
    suspend fun collectGarbage(olderThanMinutes: Int): Boolean {
        require(olderThanMinutes in 1..(60 * 24 * 30))
        return transport.run(TermuxRun(sh, listOf("-c", GC, "_", jobsRoot, olderThanMinutes.toString()), timeoutMs = 60_000)).ok
    }

    sealed interface LaunchOutcome {
        object Launched : LaunchOutcome
        data class NotLaunched(val why: String) : LaunchOutcome
        data class Unknown(val why: String) : LaunchOutcome
    }

    companion object {
        const val MAX_JOB_SCRIPT_CHARS = 100_000
        private fun s(text: String) = text.trimIndent().replace('§', '$')

        /** args: 1 = job dir. stdin = job.sh. Detaches the job from the launcher so the launcher can return at once. */
        val LAUNCH = s(
            """
            set -e
            umask 077
            mkdir -p "§1"
            cat > "§1/job.sh.tmp"
            mv "§1/job.sh.tmp" "§1/job.sh"
            : > "§1/out"; : > "§1/err"
            nohup sh "§1/job.sh" >/dev/null 2>&1 </dev/null &
            echo "launched=§!"
            """,
        )

        /** args: 1 = dir, 2 = stdout offset, 3 = stderr offset, 4 = max chunk bytes. */
        val STATUS = s(
            """
            d="§1"
            if [ ! -d "§d" ]; then echo "state=missing"; exit 0; fi
            pid="§(cat "§d/pid" 2>/dev/null)"; child="§(cat "§d/child" 2>/dev/null)"
            alive=0
            if [ -n "§pid" ] && kill -0 "§pid" 2>/dev/null; then alive=1; fi
            if [ -n "§child" ] && kill -0 "§child" 2>/dev/null; then alive=1; fi
            if [ -f "§d/exit" ]; then
              echo "state=exited"; echo "exit=§(cat "§d/exit" 2>/dev/null)"
            elif [ "§alive" = 1 ]; then echo "state=running"
            elif [ -z "§pid" ]; then echo "state=starting"
            else echo "state=lost"; fi
            osz=§(wc -c < "§d/out" 2>/dev/null | tr -d ' '); esz=§(wc -c < "§d/err" 2>/dev/null | tr -d ' ')
            echo "outsize=§{osz:-0}"; echo "errsize=§{esz:-0}"
            printf 'out_b64='; tail -c +§((§2 + 1)) "§d/out" 2>/dev/null | head -c "§4" | base64 | tr -d '\n'; echo
            printf 'err_b64='; tail -c +§((§3 + 1)) "§d/err" 2>/dev/null | head -c "§4" | base64 | tr -d '\n'; echo
            """,
        )

        /** args: 1 = dir, 2 = grace seconds. */
        val CANCEL = s(
            """
            d="§1"
            if { [ -f "§d/exit" ] || [ ! -d "§d" ]; }; then echo "cancel=already_exited"; exit 0; fi
            # leave a note the job honours even if it has not started its command yet
            : > "§d/cancel" 2>/dev/null
            child="§(cat "§d/child" 2>/dev/null)"
            if [ -z "§child" ]; then
              i=0
              while [ "§i" -lt "§2" ] && [ ! -f "§d/exit" ] && [ -d "§d" ]; do sleep 1; i=§((i + 1)); done
              if { [ -f "§d/exit" ] || [ ! -d "§d" ]; }; then echo "cancel=confirmed"; else echo "cancel=unconfirmed"; fi
              exit 0
            fi
            kill -TERM "-§child" 2>/dev/null || kill -TERM "§child" 2>/dev/null
            i=0
            while [ "§i" -lt "§2" ]; do
              if { [ -f "§d/exit" ] || [ ! -d "§d" ]; }; then echo "cancel=confirmed"; exit 0; fi
              sleep 1; i=§((i + 1))
            done
            if { [ -f "§d/exit" ] || [ ! -d "§d" ]; }; then echo "cancel=confirmed"; exit 0; fi
            kill -KILL "-§child" 2>/dev/null || kill -KILL "§child" 2>/dev/null
            i=0
            while [ "§i" -lt 3 ]; do
              if { [ -f "§d/exit" ] || [ ! -d "§d" ]; }; then echo "cancel=confirmed_killed"; exit 0; fi
              sleep 1; i=§((i + 1))
            done
            echo "cancel=unconfirmed"
            """,
        )

        /** args: 1 = jobs root, 2 = age in minutes. Only dirs that are finished or never started. */
        val GC = s(
            """
            [ -d "§1" ] || exit 0
            for d in "§1"/*; do
              [ -d "§d" ] || continue
              name=§(basename "§d")
              case "§name" in (*[!0-9a-f]*) continue;; esac
              [ "§{#name}" -eq 32 ] || continue
              if [ -z "§(find "§d" -maxdepth 0 -mmin +"§2" 2>/dev/null)" ]; then continue; fi
              if [ -f "§d/exit" ] || [ ! -f "§d/child" ]; then rm -rf -- "§d"; fi
            done
            exit 0
            """,
        )

        /**
         * The text of job.sh. The template's `§` is turned into `$` BEFORE any caller-supplied text is
         * inserted, and insertion is a single pass (nothing inserted is ever rescanned), so a `§`, a
         * `@ARGV@` or any shell syntax inside the user's argv or environment stays plain data inside
         * single quotes.
         */
        fun jobScript(dir: String, spec: TermuxJobSpec, home: String = TermuxPaths.HOME): String {
            val q = ShellQuote::one
            val env = spec.env.entries.sortedBy { it.key }.joinToString("\n") { (k, v) -> "export ${ShellQuote.requireEnvName(k)}=${q(v)}" }
            val argv = if (spec.shellLine) "sh -c ${q(spec.argv.single())}" else ShellQuote.join(spec.argv)
            val values = mapOf("@DIR@" to q(dir), "@CWD@" to q(TermuxPaths.normalizeWorkDir(spec.workDir, home)), "@ENV@" to env, "@ARGV@" to argv)
            val template = s(
                """
                #!/bin/sh
                d=@DIR@
                echo "§§" > "§d/pid.tmp"; mv "§d/pid.tmp" "§d/pid"
                if ! cd @CWD@ 2>/dev/null; then
                  echo "cannot enter working directory" > "§d/err"
                  echo 126 > "§d/exit.tmp"; mv "§d/exit.tmp" "§d/exit"; exit 0
                fi
                @ENV@
                # a run in a project uses that project's own Python environment, once somebody has made one
                if [ -n "§{FONEBREW_ENV:-}" ]; then
                  for v in "§PWD/.venv" "§PWD/venv" "§FONEBREW_ENV/venv"; do
                    if [ -x "§v/bin/python" ]; then VIRTUAL_ENV="§v"; PATH="§v/bin:§PATH"; export VIRTUAL_ENV PATH; break; fi
                  done
                fi
                if [ -f "§d/cancel" ]; then echo 143 > "§d/exit.tmp"; mv "§d/exit.tmp" "§d/exit"; exit 0; fi
                if command -v setsid >/dev/null 2>&1; then
                  setsid @ARGV@ >"§d/out" 2>"§d/err" </dev/null &
                else
                  @ARGV@ >"§d/out" 2>"§d/err" </dev/null &
                fi
                child=§!
                echo "§child" > "§d/child.tmp"; mv "§d/child.tmp" "§d/child"
                trap 'kill -TERM "-§child" 2>/dev/null || kill -TERM "§child" 2>/dev/null' TERM INT
                if [ -f "§d/cancel" ]; then kill -TERM "-§child" 2>/dev/null || kill -TERM "§child" 2>/dev/null; fi
                while :; do
                  wait "§child"; rc=§?
                  kill -0 "§child" 2>/dev/null || break
                done
                echo "§rc" > "§d/exit.tmp"; mv "§d/exit.tmp" "§d/exit"
                """,
            ) + "\n"
            return Regex("@(DIR|CWD|ENV|ARGV)@").replace(template) { values.getValue(it.value) }
        }

        fun parseStatus(stdout: String): JobPoll? {
            val kv = HashMap<String, String>()
            for (line in stdout.lineSequence()) {
                val i = line.indexOf('=')
                if (i > 0) kv.putIfAbsent(line.substring(0, i), line.substring(i + 1).trim())
            }
            val state = when (kv["state"]) {
                "starting" -> JobState.STARTING; "running" -> JobState.RUNNING; "exited" -> JobState.EXITED
                "lost" -> JobState.LOST; "missing" -> JobState.MISSING; else -> return null
            }
            fun dec(key: String): ByteArray? = try { Base64.getDecoder().decode(kv[key].orEmpty()) } catch (_: IllegalArgumentException) { null }
            if (state == JobState.MISSING) return JobPoll(state, null, 0, 0, ByteArray(0), ByteArray(0))
            val exit = if (state == JobState.EXITED) (kv["exit"]?.toIntOrNull() ?: return null) else null
            return JobPoll(
                state, exit,
                kv["outsize"]?.toLongOrNull() ?: return null, kv["errsize"]?.toLongOrNull() ?: return null,
                dec("out_b64") ?: return null, dec("err_b64") ?: return null,
            )
        }
    }
}
