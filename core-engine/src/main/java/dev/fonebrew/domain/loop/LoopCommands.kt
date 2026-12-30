// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.project.ProjectWork

/** A project a command runs in, as this phone knows it now. */
data class CommandHome(val id: String, val name: String)

/**
 * One command of a loop exactly as it would run. A person's yes is for this and nothing near it: another
 * word in the command, another project or another place is asked about again.
 */
data class LoopCommand(
    /** The whole command, with what the person filled in already in it. */
    val command: String,
    /** `phone` or `termux`. */
    val place: String,
    /** Null when the project it names isn't on this phone. */
    val projectId: String?,
    /** What the project is called, or was called in the step. Only for showing: two projects can share a name. */
    val projectName: String,
) {
    val onPhone: Boolean get() = place != TERMUX

    /** What a yes is kept under. */
    val key: String get() = listOf(place, projectId.orEmpty(), command).joinToString("\u0000")

    /** "On this phone, in notes". */
    fun where(): String = (if (onPhone) "On this phone" else "In Termux") + (if (projectName.isBlank()) "" else ", in $projectName")

    companion object { const val PHONE = "phone"; const val TERMUX = "termux" }
}

/** Which commands a loop runs, whether it may, and what a person is told before they say so. */
object LoopCommands {
    /** What a command in Termux can reach. The one for this phone is [ProjectWork.REACH]. */
    const val TERMUX_REACH = "A command in Termux can reach your files there and the network."

    /** Every command [graph] runs with [params] filled in. [home] finds a project by its name, or the usual one for none. */
    fun of(graph: BpmnGraph, params: Map<String, String>, home: (String?) -> CommandHome?): List<LoopCommand> =
        graph.nodes.filter { ToolNodes.isToolNode(it) && ToolNodes.toolId(it) == RunCommandTool.ID }.mapNotNull { n ->
            val args = ToolNodes.args(n, params)
            if (LoopTools.describeOnly.find(RunCommandTool.ID)!!.validate(args) != null) return@mapNotNull null
            made(args["command"].orEmpty(), args["target"], args["project"], home)
        }.distinctBy { it.key }

    fun made(command: String, target: String?, project: String?, home: (String?) -> CommandHome?): LoopCommand {
        val asked = project?.takeIf { it.isNotBlank() }
        val h = home(asked)
        return LoopCommand(command, if (target?.trim()?.lowercase() == LoopCommand.TERMUX) LoopCommand.TERMUX else LoopCommand.PHONE, h?.id, h?.name ?: asked.orEmpty())
    }

    /** Why these can't run whatever anybody says, or null. */
    fun missing(commands: Collection<LoopCommand>, termuxReady: Boolean): String? {
        val lost = commands.firstOrNull { it.projectId == null }
        return when {
            lost != null && lost.projectName.isBlank() -> "It runs a command in a project, and there is none on this phone."
            lost != null -> "It runs a command in ${lost.projectName}, and there is no project of that name on this phone."
            !termuxReady && commands.any { !it.onPhone } -> "It runs a command in Termux, which isn't set up here. Set it up in Develop, Audit, under Run a command."
            else -> null
        }
    }

    /** Those the person hasn't said yes to. [allowed] are the [LoopCommand.key]s they have. */
    fun waiting(commands: Collection<LoopCommand>, allowed: Set<String>): List<LoopCommand> = commands.filter { it.key !in allowed }

    /** Why a run may not begin, or null. Looked at before the first step, so nothing is spent on a run that would stop at the command. */
    fun refusal(commands: Collection<LoopCommand>, allowed: Set<String>, termuxReady: Boolean): String? =
        missing(commands, termuxReady) ?: waiting(commands, allowed).firstOrNull()?.let {
            "It needs your yes to a command first: ${short(it.command)}. In Loops, hold the loop and choose Run by itself, or open it and press Run."
        }

    /** What a person should know before they say yes to [commands]. */
    fun reach(commands: Collection<LoopCommand>): List<String> = listOfNotNull(
        ProjectWork.REACH.takeIf { commands.any { it.onPhone } }, TERMUX_REACH.takeIf { commands.any { !it.onPhone } },
    )

    /** What the runner needs to hear for the commands of [graph], once each has a yes. */
    fun confirming(graph: BpmnGraph, params: Map<String, String>, also: RunConfirmation): RunConfirmation {
        val uses = RunPlan.of(graph, LoopTools.describeOnly, params).toolUses.filter { it.toolId == RunCommandTool.ID }
        return if (uses.isEmpty()) also else RunConfirmation(also.toolIds + RunCommandTool.ID, also.hosts, also.details + uses.mapNotNull { it.detail })
    }

    private fun short(command: String): String = command.lineSequence().first().let { if (it.length > 80 || it != command) it.take(79).trimEnd() + "…" else it }
}
