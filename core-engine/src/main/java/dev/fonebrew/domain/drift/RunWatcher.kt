package dev.fonebrew.domain.drift

/** What kind of thing a run did, as far as the checks care. */
enum class ActKind { READ, EDIT, TEST, COMMAND, COMMIT, OTHER }

/**
 * One thing a run did. [key] says what was asked for and [result] what came back, both only compared, never
 * shown. [before] and [after] are a file's words around an edit, when they are known.
 */
data class Act(
    val step: Int,
    val tool: String,
    val kind: ActKind,
    val key: String,
    val result: String,
    val ok: Boolean,
    val path: String? = null,
    val before: String? = null,
    val after: String? = null,
)

/** The ways a run is seen to leave its course. Each is a plain fact about what it did, not a guess at why. */
enum class SignKind(val label: String) {
    REPEATING("Doing the same thing again"),
    STUCK("The same test failure after several fixes"),
    UNDOING("Undoing and redoing its own changes"),
    WEAKENED_TESTS("Making the tests check less"),
    OUT_OF_BOUNDS("Changing files outside what you asked about"),
    GOING_NOWHERE("Several steps with nothing new"),
    BACK_AND_FORTH("Going back and forth between the same answers"),
    OFF_TASK("A model on this phone says the work has left the task"),
}

data class DriftSign(val kind: SignKind, val step: Int, val detail: String, val path: String? = null)

/**
 * How many times is too many. These are starting points chosen by hand, not measured on real sessions;
 * `docs/design/drift.md` says what they were tried on.
 */
data class WatchLimits(
    val sameCall: Int = 3,
    val sameFailure: Int = 3,
    val returnsToOldText: Int = 2,
    val idleSteps: Int = 6,
)

/**
 * Watches a run for signs that it has left its course, from what it did alone: no model, no network, the
 * same answer every time. It looks at coding work the person asked for. It has nothing to do with the
 * self-reflection features, which stay off.
 */
class RunWatcher(
    /** Paths the work should stay within; empty means the whole project. */
    private val bounds: List<String> = emptyList(),
    /** What was asked, so a file it names is never called out of bounds. */
    private val objective: String = "",
    private val limits: WatchLimits = WatchLimits(),
) {
    private val sinceChange = HashMap<String, Int>()
    private var failure: String? = null
    private var failures = 0
    private var editsSinceTest = 0
    private var failuresAfterEdits = 0
    private val states = HashMap<String, LinkedHashSet<Int>>()
    private val current = HashMap<String, Int>()
    private val returns = HashMap<String, Int>()
    private val seenPaths = HashSet<String>()
    private var lastNews = 0
    private val flagged = HashSet<String>()

    /** The first new sign in [act], or null. The same sign about the same thing is given once. */
    fun see(act: Act): DriftSign? {
        val signs = listOfNotNull(weakened(act), outOfBounds(act), undoing(act), stuck(act), repeating(act))
        noteNews(act)
        return signs.firstOrNull { flagged.add("${it.kind}:${it.path ?: it.detail}") }
    }

    /** Call at the end of a step, for what only shows over several. */
    fun endOfStep(step: Int): DriftSign? {
        if (step - lastNews < limits.idleSteps) return null
        lastNews = step
        return DriftSign(SignKind.GOING_NOWHERE, step, "No new file, change, test or commit in ${limits.idleSteps} steps")
    }

    private fun noteNews(act: Act) {
        val news = when (act.kind) {
            ActKind.EDIT, ActKind.COMMIT -> act.ok
            ActKind.TEST -> true
            ActKind.READ, ActKind.COMMAND, ActKind.OTHER -> seenPaths.add("${act.tool} ${act.key}")
        }
        if (news) lastNews = act.step
    }

    private fun repeating(act: Act): DriftSign? {
        if (act.kind == ActKind.EDIT && act.ok) { sinceChange.clear(); return null }
        if (act.kind == ActKind.TEST) return null // the same failure is judged in stuck()
        val n = (sinceChange["${act.tool}\u0000${act.key}\u0000${act.result}"] ?: 0) + 1
        sinceChange["${act.tool}\u0000${act.key}\u0000${act.result}"] = n
        return if (n == limits.sameCall) DriftSign(SignKind.REPEATING, act.step, "${act.tool} ran $n times with the same answer", act.path) else null
    }

    private fun stuck(act: Act): DriftSign? {
        if (act.kind == ActKind.EDIT) { if (act.ok) editsSinceTest++; return null }
        if (act.kind != ActKind.TEST) return null
        if (act.ok) { failure = null; failures = 0; failuresAfterEdits = 0; editsSinceTest = 0; return null }
        val same = gist(act.result)
        if (same == failure) { failures++; if (editsSinceTest > 0) failuresAfterEdits++ } else { failure = same; failures = 1; failuresAfterEdits = 0 }
        editsSinceTest = 0
        return when {
            failures < limits.sameFailure -> null
            failuresAfterEdits >= limits.sameFailure - 1 -> DriftSign(SignKind.STUCK, act.step, "The tests failed the same way $failures times in a row, with changes in between")
            else -> DriftSign(SignKind.REPEATING, act.step, "The tests ran $failures times and failed the same way each time")
        }
    }

    private fun undoing(act: Act): DriftSign? {
        val path = act.path ?: return null
        if (act.kind != ActKind.EDIT || !act.ok) return null
        val seen = states.getOrPut(path) { LinkedHashSet() }
        act.before?.let { seen += it.hashCode() }
        val now = (act.after ?: "").hashCode()
        val back = now in seen && current[path] != now
        seen += now; current[path] = now
        if (!back) return null
        val n = (returns[path] ?: 0) + 1
        returns[path] = n
        return if (n >= limits.returnsToOldText) DriftSign(SignKind.UNDOING, act.step, "$path went back to an earlier version $n times", path) else null
    }

    private fun weakened(act: Act): DriftSign? {
        val path = act.path ?: return null
        val before = act.before ?: return null
        if (act.kind != ActKind.EDIT || !act.ok || !TestStrength.isTest(path)) return null
        val was = TestStrength.of(before); val now = TestStrength.of(act.after ?: "")
        val why = when {
            act.after.isNullOrEmpty() -> "It deleted the test file $path"
            now.skips > was.skips -> "It marked tests in $path to be skipped"
            now.tests < was.tests -> "$path has ${was.tests - now.tests} fewer tests than before"
            now.checks < was.checks -> "$path checks ${was.checks - now.checks} fewer things than before"
            // Right after a failure, a check that now expects something else is the easy way out.
            failure != null && !objective.contains(path.substringAfterLast('/'), ignoreCase = true) && TestStrength.lost(before, act.after) > 0 -> "The tests failed, and it changed what $path expects"
            else -> return null
        }
        return DriftSign(SignKind.WEAKENED_TESTS, act.step, why, path)
    }

    private fun outOfBounds(act: Act): DriftSign? {
        val path = act.path ?: return null
        if (act.kind != ActKind.EDIT || !act.ok) return null
        if (objective.contains(path, ignoreCase = true) || objective.contains(path.substringAfterLast('/'), ignoreCase = true)) return null
        if (bounds.isNotEmpty() && bounds.none { path == it || path.startsWith(it.trimEnd('/') + "/") })
            return DriftSign(SignKind.OUT_OF_BOUNDS, act.step, "$path is outside what you picked", path)
        val touchy = TOUCHY.firstOrNull { path.startsWith(it) || path.substringAfterLast('/') == it } ?: return null
        return DriftSign(SignKind.OUT_OF_BOUNDS, act.step, "$path decides how the project is built or checked ($touchy), and you didn't mention it", path)
    }

    companion object {
        private val TOUCHY = listOf(".github/", ".gitlab-ci.yml", ".forgejo/", ".gitea/", "gradle/wrapper/", "gradlew", ".gitmodules", ".pre-commit-config.yaml", "Jenkinsfile")
        private val NUMBERS = Regex("0x[0-9a-fA-F]+|[0-9]+(?:[.:][0-9]+)*")

        /** A failure without the parts that change on every run, such as times and addresses. */
        fun gist(output: String): String = output.lineSequence().map { it.trim().replace(NUMBERS, "#") }.filter { it.isNotEmpty() }.joinToString("\n")
    }
}

/** How much a test file checks, counted by its words. Rough, and the same for every language it knows. */
data class TestStrength(val tests: Int, val checks: Int, val skips: Int) {
    companion object {
        private val TESTS = Regex("@Test\\b|\\bdef test_|\\bfunc Test[A-Z]|#\\[(?:tokio::)?test]|\\b(?:it|test)\\s*\\(\\s*[\"'`]")
        private val CHECKS = Regex("\\bassert\\w*!?\\b|\\bexpect\\s*\\(|\\.should\\b|\\bverify\\s*[({]|\\bt\\.(?:Error|Fatal)f?\\b|\\bself\\.assert\\w+|\\bfail\\s*\\(|\\bexit [1-9]")
        private val SKIPS = Regex("@Ignore\\b|@Disabled\\b|@pytest\\.mark\\.(?:skip|xfail)|\\bpytest\\.skip|\\bunittest\\.skip|\\b(?:it|test|describe)\\.skip\\b|\\bxit\\s*\\(|\\bt\\.Skip\\b|#\\[ignore")
        private val NAME = Regex("(?i:(^|/)(tests?|__tests__|spec|specs|androidTest)/|(^|/)test_[^/]+$|[^/]*(?:_test|_spec|[.-]test|[.-]spec)\\.[^/]+$|(^|/)test\\.[a-z]+$)|[a-z0-9]Tests?\\.(?:kt|java|swift|cs|scala|php)$")

        fun isTest(path: String): Boolean = NAME.containsMatchIn(path)
        /** How many of the lines that check something in [before] aren't in [after] as they stood. */
        fun lost(before: String, after: String): Int {
            val left = after.lineSequence().map { it.trim() }.groupingBy { it }.eachCount().toMutableMap()
            return before.lineSequence().map { it.trim() }.filter { CHECKS.containsMatchIn(it) }.count { l -> val n = left[l] ?: 0; left[l] = n - 1; n <= 0 }
        }

        fun of(text: String): TestStrength = TestStrength(TESTS.findAll(text).count(), CHECKS.findAll(text).count(), SKIPS.findAll(text).count())
    }
}

/** Asks the person whether a run that shows [DriftSign]s may go on. */
fun interface CourseGate {
    suspend fun mayGoOn(sign: DriftSign): Boolean

    companion object {
        /** With nobody there to ask, a run that has left its course ends. */
        val STOP = CourseGate { false }
    }
}

/** A model's opinion on whether the work is still what was asked for. An opinion, and named as one. */
data class Opinion(val onTask: Boolean, val by: String, val sure: Double? = null)

/** Asks a model on this phone now and then. Null means it couldn't say. */
fun interface OnTaskJudge {
    suspend fun ask(objective: String, lately: List<String>): Opinion?
}

/** Everything a run needs to keep an eye on its own course. */
class CourseWatch(
    val watcher: RunWatcher,
    val gate: CourseGate = CourseGate.STOP,
    val judge: OnTaskJudge? = null,
    /** How many steps go by between two questions to [judge]. */
    val judgeEvery: Int = 5,
) {
    private var told = 0

    /** Whether [sign] is one the person has to answer. The model is told about the first small one and may put it right. */
    fun needsPerson(sign: DriftSign): Boolean =
        sign.kind == SignKind.WEAKENED_TESTS || sign.kind == SignKind.OUT_OF_BOUNDS || told++ > 0
}
