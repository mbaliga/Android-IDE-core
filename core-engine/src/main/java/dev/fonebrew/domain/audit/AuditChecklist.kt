package dev.fonebrew.domain.audit

/**
 * Audit — a **to-do list of checks, not a scanner**. Fonebrew deliberately does *not* embed
 * heavy static analysers, linters, or crawlers; each item is a piece of honest advice the
 * owner can *act on*. For a project here its action hands the question to the agent, which can
 * run the real tool ([AuditChecklist.promptFor]). The result is recorded by hand (or, later, by an external
 * QA app) — the app never claims a check passed on its own.
 *
 * The whole surface is legible for the same reason the rest of Fonebrew is: the checklist is
 * a plain list of [AuditCheck]s, the status transitions are pure, and nothing here touches
 * Android or I/O. This file is the machine-verified part; the *running* of a check is
 * owner-verified (the build env has no device, and we don't ship the scanners).
 */

/** Where a single [AuditCheck] currently stands. Owner-recorded, never auto-asserted. */
enum class AuditStatus { PENDING, RUNNING, PASSED, FAILED, SKIPPED }

/** The axis a check belongs to — used only to group the list and pick the prompt template. */
enum class AuditCategory { TESTS, LINT, BUILD, ACCESSIBILITY, I18N, SECURITY, OFFLINE, PERFORMANCE, PROVENANCE }

/**
 * One line item on the audit to-do list. [description] is a single honest sentence about
 * *what good looks like*; the check is run out-of-band via [AuditChecklist.promptFor].
 */
data class AuditCheck(
    val id: String,
    val title: String,
    val description: String,
    val category: AuditCategory,
    val status: AuditStatus = AuditStatus.PENDING,
)

/**
 * The default checklist plus the pure operations over it. No Android, no I/O — the list and
 * its transitions are exhaustively unit-tested; the prompts are text, not execution.
 */
object AuditChecklist {

    /**
     * The starter checklist — one item per axis worth auditing before a release. Ids are
     * stable and unique (they key [withStatus]). Descriptions are one honest line each; none
     * claims the app runs the check itself.
     */
    fun default(): List<AuditCheck> = listOf(
        AuditCheck(
            id = "tests-green",
            title = "Tests pass",
            description = "Every test the project has passes.",
            category = AuditCategory.TESTS,
        ),
        AuditCheck(
            id = "lint-clean",
            title = "No new warnings",
            description = "The code checker finds nothing new, and old warnings have been looked at.",
            category = AuditCategory.LINT,
        ),
        AuditCheck(
            id = "release-build",
            title = "It builds for release",
            description = "The version people would get builds without an error.",
            category = AuditCategory.BUILD,
        ),
        AuditCheck(
            id = "a11y-sweep",
            title = "Works with a screen reader",
            description = "Everything can be reached and has a name, without gestures or color alone.",
            category = AuditCategory.ACCESSIBILITY,
        ),
        AuditCheck(
            id = "rtl-pseudoloc",
            title = "Works right to left and in longer languages",
            description = "Nothing is cut off or overlaps.",
            category = AuditCategory.I18N,
        ),
        AuditCheck(
            id = "no-hardcoded-strings",
            title = "Its words can be translated",
            description = "Text people see is kept apart from the code.",
            category = AuditCategory.I18N,
        ),
        AuditCheck(
            id = "secrets-safe",
            title = "Keys stay secret",
            description = "API keys are encrypted, and never show up in a log or an export.",
            category = AuditCategory.SECURITY,
        ),
        AuditCheck(
            id = "offline-state-grid",
            title = "Behaves without a network",
            description = "Each screen says when it is loading, empty, offline or failing.",
            category = AuditCategory.OFFLINE,
        ),
        AuditCheck(
            id = "perf-no-main-thread-inference",
            title = "Stays smooth",
            description = "Heavy work never holds up the screen.",
            category = AuditCategory.PERFORMANCE,
        ),
        AuditCheck(
            id = "provenance-watched",
            title = "Says when it goes online",
            description = "Anything that leaves the phone is marked where it happens.",
            category = AuditCategory.PROVENANCE,
        ),
    )

    fun promptFor(check: AuditCheck, projectName: String): String = "This is about my project $projectName. " + promptFor(check)

    /**
     * What the agent is asked to do for [check] on a project. It can read the files and, with a yes, run
     * commands, so the words ask for that and no more: what only shows on a screen is left to the person.
     */
    fun promptFor(check: AuditCheck): String = when (check.category) {
        AuditCategory.TESTS ->
            "Run the project's own tests. For each one that fails, say its name, the cause and the smallest fix."
        AuditCategory.LINT ->
            "Run the project's code checker. List each error and warning with its file, its line and a fix."
        AuditCategory.BUILD ->
            "Build the version that would be released, the way the project's own instructions say. If it fails, say at which step and why."
        AuditCategory.ACCESSIBILITY ->
            "Read the code of each screen. List every control that has no name for a screen reader, or that relies on color or a gesture alone, with its file, its line and a fix."
        AuditCategory.I18N ->
            "Read the code of each screen. List the words written into the code that should be kept apart so they can be translated, and any layout with a fixed width or a fixed left and right."
        AuditCategory.SECURITY ->
            "Read the code that handles keys and passwords. List every place where one could be stored unencrypted, written to a log or put into an export, with its file and line."
        AuditCategory.OFFLINE ->
            "Read the code of each screen that uses the network. List every one that doesn't say when it is loading, empty, offline or failing, with its file and a fix."
        AuditCategory.PERFORMANCE ->
            "Read the code for heavy work that holds up the screen: files, network, databases or long sums on the main thread. List each place with its file and line."
        AuditCategory.PROVENANCE ->
            "Read the code and list everything that sends something off the phone. For each, say where it goes and whether the person is told at that place."
    } + " Only report. Don't change any files."

    /**
     * For work that isn't a project here, where nothing can be run or read. A model in Chat can only explain,
     * so that is what it is asked for.
     */
    fun howTo(check: AuditCheck): String =
        "How do I check this in my app myself? ${check.title}: ${check.description} You can't see my code or run anything, so don't guess at a result. Tell me the steps, and what a good and a bad result look like."

    /** A tally of the checklist by [AuditStatus] — the header summary line reads from this. */
    data class Counts(
        val total: Int,
        val passed: Int,
        val failed: Int,
        val pending: Int,
        val running: Int,
        val skipped: Int,
    )

    /** Count [checks] by status. Pure; a straight fold over the list. */
    fun summary(checks: List<AuditCheck>): Counts = Counts(
        total = checks.size,
        passed = checks.count { it.status == AuditStatus.PASSED },
        failed = checks.count { it.status == AuditStatus.FAILED },
        pending = checks.count { it.status == AuditStatus.PENDING },
        running = checks.count { it.status == AuditStatus.RUNNING },
        skipped = checks.count { it.status == AuditStatus.SKIPPED },
    )

    /**
     * Return a copy of [checks] with the check whose id is [id] set to [status]; every other
     * item is left exactly as it was. Pure and immutable — the input list is never mutated,
     * and an unknown [id] is a no-op (returns an equivalent list).
     */
    fun withStatus(checks: List<AuditCheck>, id: String, status: AuditStatus): List<AuditCheck> =
        checks.map { if (it.id == id) it.copy(status = status) else it }
}
