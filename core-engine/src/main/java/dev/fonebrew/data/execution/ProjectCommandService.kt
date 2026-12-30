package dev.fonebrew.data.execution

import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.data.project.ProjectRegistry
import dev.fonebrew.domain.execution.CommandOutcome
import dev.fonebrew.domain.execution.CommandPort
import dev.fonebrew.domain.execution.LaunchSource
import dev.fonebrew.domain.execution.Preflight
import dev.fonebrew.domain.execution.ProjectLaunch
import dev.fonebrew.domain.execution.ProjectRef
import dev.fonebrew.domain.execution.ProjectRunner
import dev.fonebrew.domain.execution.RunTarget
import dev.fonebrew.domain.loop.CommandHome
import dev.fonebrew.domain.loop.LoopCommand
import dev.fonebrew.domain.loop.LoopCommands
import dev.fonebrew.domain.project.ProjectWorkspace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs a command for a NON-human caller (the agent, a Loop): it picks the project and target by
 * name, goes through [ProjectRunner] → the guarded launcher under that caller's own principal (so a
 * refusal is the normal, expected answer until the user has allowed that caller on that target), and
 * turns the receipt into a short, bounded, honest text. It never prompts and never confirms
 * anything on a person's behalf: a target that needs a fresh confirmation is simply refused to a
 * caller that cannot show one.
 */
class ProjectCommandService(
    private val registry: ProjectRegistry,
    private val workspaceFor: (dev.fonebrew.data.project.ProjectRecord) -> ProjectWorkspace,
    private val runner: ProjectRunner,
    /** Lets a loop start one command there, and gives back what ends that again. */
    private val letLoop: (RunTarget) -> (() -> Unit) = { {} },
) : CommandPort {

    /** The project a command runs in: the one named, or the first there is. */
    private fun recordOf(project: String?) =
        if (project.isNullOrBlank()) registry.projects.value.firstOrNull() else registry.find(project) ?: registry.projects.value.firstOrNull { it.name.equals(project, true) }

    fun homeOf(project: String?): CommandHome? = recordOf(project)?.let { CommandHome(it.id, it.name) }

    /**
     * For one run of a loop: it can start the commands in [allowed], which are [LoopCommand.key]s, and nothing
     * else. The project is looked up again each time, so a yes for one never starts anything in another.
     */
    fun forLoop(allowed: Set<String>): CommandPort = CommandPort { source, command, target, project, waitSeconds ->
        require(source == LaunchSource.LOOP) { "this is for loops" }
        val wanted = LoopCommands.made(command, target, project, ::homeOf)
        when {
            wanted.projectId == null -> run(source, command, target, project, waitSeconds) // which says what is missing
            wanted.key !in allowed -> CommandOutcome(CommandOutcome.Kind.REFUSED, NO_YES)
            else -> {
                val end = letLoop(if (wanted.onPhone) RunTarget.Local else RunTarget.Termux)
                var ended = false
                fun done() { if (!ended) { ended = true; end() } }
                try { run(source, command, target, wanted.projectId, waitSeconds, ::done) } finally { done() }
            }
        }
    }

    override suspend fun run(source: LaunchSource, command: String, target: String, project: String?, waitSeconds: Int): CommandOutcome = run(source, command, target, project, waitSeconds) {}

    private suspend fun run(source: LaunchSource, command: String, target: String, project: String?, waitSeconds: Int, onStarted: () -> Unit): CommandOutcome {
        require(source == LaunchSource.AGENT || source == LaunchSource.LOOP) { "this service is for the agent and Loops; people go through the Run panel" }
        val t = when (target.trim().lowercase()) { "phone", "local", "this phone" -> RunTarget.Local; "termux" -> RunTarget.Termux
            else -> return CommandOutcome(CommandOutcome.Kind.UNAVAILABLE, "unknown target '$target' (use 'phone' or 'termux')") }
        val rec = recordOf(project)
            ?: return CommandOutcome(CommandOutcome.Kind.UNAVAILABLE, if (project.isNullOrBlank()) "there is no project on this phone to run in" else "no project named '$project'")
        val ref = ProjectRef(rec.name, registry.directoryOf(rec).absolutePath, workspaceFor(rec))
        return when (val r = runner.run(ref, source, t, command, wallClockSeconds = LONGEST)) {
            is ProjectLaunch.Refused -> CommandOutcome(CommandOutcome.Kind.REFUSED, when (val w = r.why) {
                is Preflight.NeedsGrant ->
                    if (source == LaunchSource.AGENT) "not allowed: the user has not allowed the agent to run commands on ${t.label}, or did so more than a day ago. They can allow it in Develop, Audit, under Run a command, Who else may run here."
                    else NO_YES
                is Preflight.NeedsConfirmation -> "not allowed here: ${t.label} needs the user to confirm each run themselves, and a ${if (source == LaunchSource.AGENT) "tool call" else "loop step"} cannot confirm for them."
                Preflight.Allowed -> "refused"
            })
            is ProjectLaunch.Unavailable -> CommandOutcome(CommandOutcome.Kind.UNAVAILABLE, r.reason)
            is ProjectLaunch.Started -> {
                onStarted()
                var receipt: ExecutionReceipt? = null
                val done = try {
                    withTimeoutOrNull(waitSeconds.coerceIn(1, 1800) * 1000L) {
                        r.started.events().takeWhile { ev -> if (ev is ExecutionEvent.ReceiptReady) receipt = ev.receipt; ev !is ExecutionEvent.ReceiptReady }.collect { }
                        true
                    }
                } catch (e: CancellationException) {
                    // Whoever wanted it was stopped, so nobody waits for it any more.
                    withContext(NonCancellable) { withTimeoutOrNull(10_000L) { runCatching { r.started.provider.cancel(r.started.handle, CancelMode.COOPERATIVE) } } }
                    throw e
                }
                val rc = receipt
                // Files a Termux run changed come back after it ends; whoever reads next must see them.
                if (rc != null) withTimeoutOrNull(60_000L) { r.writeBack.first { it !is dev.fonebrew.domain.execution.WriteBackState.Pending } }
                // Above what it printed, since a long log gets cut from below.
                fun head() = "${rc!!.exitState.name.lowercase().replace('_', ' ')} on ${t.label}\n" + listOfNotNull(r.leftOut, r.writeBack.value.said()).joinToString("") { "$it\n" }
                if (done == null || rc == null) CommandOutcome(CommandOutcome.Kind.STILL_RUNNING, "the command is still running after $waitSeconds seconds; it keeps running for up to half an hour in all, and its result is recorded when it ends. Do not start it again.")
                else if (CommandPort.describe(rc.exitState) == CommandOutcome.Kind.FAILED) {
                    val said = rc.logs.excerpt.orEmpty()
                    // Nothing about the code was learned, so it doesn't count as a failure of the code.
                    r.missing(said)?.let { CommandOutcome(CommandOutcome.Kind.UNAVAILABLE, "${it.words}\nThis is not a fault in the code, so don't change the code for it.\n$said") }
                        ?: CommandOutcome(CommandOutcome.Kind.FAILED, head() + said.ifEmpty { "(no output)" })
                } else CommandOutcome(CommandPort.describe(rc.exitState), head() + (rc.logs.excerpt ?: "(no output)"))
            }
        }
    }

    private companion object {
        const val LONGEST = 1800L
        const val NO_YES = "not allowed: there is no yes to this command for this loop. In Loops, hold the loop and choose Run by itself, or open it and press Run, to see the command and allow it."
    }
}
