package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.execution.ExecutionExitState

/** How a command run on behalf of the agent or a Loop turned out, in words a model (or a log) can use. */
data class CommandOutcome(val kind: Kind, val text: String) {
    enum class Kind { SUCCEEDED, FAILED, CANCELLED, UNKNOWN, STILL_RUNNING, REFUSED, UNAVAILABLE }
    val ok: Boolean get() = kind == Kind.SUCCEEDED
}

/**
 * What the agent's `run_command` tool and the Loop `run_command` node call. One implementation
 * ([dev.fonebrew.data.execution.ProjectCommandService]) sends every request through the guarded
 * launcher under the caller's own principal (agent / loop — never the user's).
 */
fun interface CommandPort {
    /** [target]: `phone` or `termux`. [project]: a project name, or null for the first one. Waits at most [waitSeconds] for the result. */
    suspend fun run(source: LaunchSource, command: String, target: String, project: String?, waitSeconds: Int): CommandOutcome

    companion object {
        /** For describe-only registries and tests: refuses everything, reaches nothing. */
        val NONE = CommandPort { _, _, _, _, _ -> CommandOutcome(CommandOutcome.Kind.UNAVAILABLE, "no command runner is available here") }

        fun describe(state: ExecutionExitState): CommandOutcome.Kind = when (state) {
            ExecutionExitState.SUCCEEDED, ExecutionExitState.SUCCEEDED_UNVERIFIED -> CommandOutcome.Kind.SUCCEEDED
            ExecutionExitState.CANCELLED -> CommandOutcome.Kind.CANCELLED
            ExecutionExitState.TARGET_STATE_UNKNOWN -> CommandOutcome.Kind.UNKNOWN
            else -> CommandOutcome.Kind.FAILED
        }
    }
}
