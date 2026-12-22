package dev.fonebrew.domain.runtime.termux

/**
 * Capability probing for Termux that tests what WORKS, one capability at a time. The old probe
 * reported a capability if `command -v tool` succeeded and let its LAST optional check (a Selenium
 * import) decide the whole script's exit status, so one missing optional library failed every
 * capability and a half-installed toolchain looked healthy. Here each check is its own subshell, a
 * compiler is proven by compiling and running a program, the script always exits 0, and the result
 * is per-capability: `ok` (usable), `fail` (installed but broken) or `absent`.
 *
 * Architecture and free space come from the device (`uname -m`, `df`) — never hard-coded.
 */
object TermuxProbe {
    enum class Status { OK, FAIL, ABSENT }

    data class Result(
        val capabilities: Map<String, Status>,
        val versions: Map<String, String>,
        val architecture: String?,
        val runtimeVersion: String?,
        val freeBytes: Long?,
    ) {
        fun ok(cap: String) = capabilities[cap] == Status.OK
    }

    val CAPABILITIES = listOf("shell", "git", "python", "pip", "venv", "node", "npm", "clang", "rust", "jvm", "gradle", "cmake", "ninja", "browser", "webdriver", "selenium")

    private fun s(text: String) = text.trimIndent().replace('§', '$')

    /** One check = `check <name> <tool> <command...>`: absent if the tool is not on PATH, else ok/fail by the command's status. */
    val SCRIPT: String = s(
        """
        t="§{TMPDIR:-/tmp}/fb-probe-§§"; mkdir -p "§t" 2>/dev/null
        check() { name="§1"; tool="§2"; shift 2
          if ! command -v "§tool" >/dev/null 2>&1; then echo "cap.§name=absent"; return; fi
          if ( "§@" ) >/dev/null 2>&1; then echo "cap.§name=ok"; else echo "cap.§name=fail"; fi; }
        ver() { name="§1"; shift; v="§( "§@" 2>&1 | head -n 1 | tr '\n\r=' '   ' )"; [ -n "§v" ] && echo "ver.§name=§v"; }
        echo "arch=§(uname -m 2>/dev/null)"
        echo "runtime=§(uname -sr 2>/dev/null)"
        echo "free=§(df -Pk "§{HOME:-.}" 2>/dev/null | awk 'NR==2 { print §4 * 1024 }')"
        echo "cap.shell=ok"
        check git git git --version;                   ver git git --version
        py=python3; command -v python3 >/dev/null 2>&1 || py=python
        check python "§py" "§py" -c 'import sys; sys.exit(0 if sys.version_info[0] >= 3 else 1)'; ver python "§py" --version
        check pip "§py" "§py" -m pip --version
        check venv "§py" "§py" -m venv --help
        check node node node -e 0;                     ver node node --version
        check npm npm npm --version
        printf 'int main(void){return 0;}\n' > "§t/a.c"
        check clang clang sh -c 'clang "§0" -o "§1" && "§1"' "§t/a.c" "§t/a.out"; ver clang clang --version
        printf 'fn main(){}\n' > "§t/a.rs"
        check rust rustc sh -c 'rustc "§0" -o "§1" && "§1"' "§t/a.rs" "§t/a.rs.out"; ver rust rustc --version
        check jvm java java -version;                  ver jvm java -version
        check gradle gradle gradle --version
        check cmake cmake cmake --version
        check ninja ninja ninja --version
        b=chromium; command -v chromium >/dev/null 2>&1 || b=chromium-browser
        check browser "§b" "§b" --version
        w=chromedriver; command -v chromedriver >/dev/null 2>&1 || w=geckodriver
        check webdriver "§w" "§w" --version
        # optional and LAST: its failure changes only its own line, never the exit status
        check selenium "§py" "§py" -c 'import selenium'
        rm -rf "§t" 2>/dev/null
        exit 0
        """,
    )

    fun parse(stdout: String): Result {
        val caps = LinkedHashMap<String, Status>(); val vers = LinkedHashMap<String, String>()
        var arch: String? = null; var rt: String? = null; var free: Long? = null
        for (raw in stdout.lineSequence()) {
            val i = raw.indexOf('='); if (i <= 0) continue
            val k = raw.substring(0, i).trim(); val v = raw.substring(i + 1).trim()
            when {
                k.startsWith("cap.") -> when (v) { "ok" -> Status.OK; "fail" -> Status.FAIL; "absent" -> Status.ABSENT; else -> null }?.let { caps[k.removePrefix("cap.")] = it }
                k.startsWith("ver.") -> if (v.isNotEmpty()) vers[k.removePrefix("ver.")] = v.take(200)
                k == "arch" -> arch = v.takeIf { it.isNotEmpty() }
                k == "runtime" -> rt = v.takeIf { it.isNotEmpty() }
                k == "free" -> free = v.toLongOrNull()
            }
        }
        return Result(caps, vers, arch, rt, free)
    }
}
