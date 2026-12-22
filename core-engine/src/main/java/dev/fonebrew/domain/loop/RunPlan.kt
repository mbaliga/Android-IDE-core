package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnGraph

/** One tool node as the run would execute it, with `${param}`s already substituted. */
data class ToolUse(
    val nodeId: String,
    val nodeName: String,
    val toolId: String,
    val sideEffect: ToolSideEffect,
    val hosts: List<String>,
    val argsSummary: String,
    /** [LoopTool.detail]: the whole command, where it runs one. */
    val detail: String? = null,
)

/**
 * What a run WOULD do beyond calling models: every tool node, every host contacted. Computed from
 * the graph + params before any step runs; this is what the confirmation sheet lists and what
 * [GraphRunner] checks against [RunConfirmation] (docs/design/loop-tools.md, "Run-time gate").
 */
data class RunPlan(
    val toolUses: List<ToolUse>,
    /** `(nodeId, toolId)` for tool ids this build does not know. */
    val unsupported: List<Pair<String, String>>,
    /** `(nodeId, message)` for tool nodes whose arguments are invalid. */
    val invalid: List<Pair<String, String>>,
    /** What the steps are called, by id. */
    val names: Map<String, String> = emptyMap(),
) {
    val toolIds: Set<String> get() = toolUses.map { it.toolId }.toCollection(LinkedHashSet())
    val hosts: Set<String> get() = toolUses.flatMap { it.hosts }.toCollection(LinkedHashSet())
    val details: Set<String> get() = toolUses.mapNotNull { it.detail }.toCollection(LinkedHashSet())
    val usesNetwork: Boolean get() = toolUses.any { it.sideEffect == ToolSideEffect.NETWORK }
    val isEmpty: Boolean get() = toolUses.isEmpty() && unsupported.isEmpty() && invalid.isEmpty()

    /** Human reasons the plan is NOT covered by [confirmation]; empty = covered. */
    fun uncovered(confirmation: RunConfirmation?): List<String> {
        val have = confirmation ?: RunConfirmation.NONE
        val out = ArrayList<String>()
        toolIds.filterNot { it in have.toolIds }.forEach { out += "tool $it" }
        hosts.filterNot { it in have.hosts }.forEach { out += "host $it" }
        if (toolIds.all { it in have.toolIds }) details.filterNot { it in have.details }.forEach { out += "command ${it.take(80)}" }
        return out
    }

    companion object {
        fun of(graph: BpmnGraph, registry: LoopToolRegistry, params: Map<String, String>): RunPlan {
            val uses = ArrayList<ToolUse>()
            val unsupported = ArrayList<Pair<String, String>>()
            val invalid = ArrayList<Pair<String, String>>()
            for (n in graph.nodes) {
                if (!ToolNodes.isToolNode(n)) continue
                val id = ToolNodes.toolId(n)!!
                val tool = registry.find(id)
                if (tool == null) { unsupported += n.id to id; continue }
                val args = ToolNodes.args(n, params)
                val err = tool.validate(args)
                if (err != null) { invalid += n.id to err; continue }
                uses += ToolUse(n.id, n.name.ifBlank { n.id }, id, tool.sideEffect, tool.hosts(args), tool.summarize(args), tool.detail(args))
            }
            return RunPlan(uses, unsupported, invalid, graph.nodes.associate { it.id to it.name.ifBlank { it.id } })
        }
    }
}

/** What the user explicitly confirmed on the run-start sheet. [NONE] is the default everywhere. */
data class RunConfirmation(val toolIds: Set<String>, val hosts: Set<String>, val details: Set<String> = emptySet()) {
    companion object {
        val NONE = RunConfirmation(emptySet(), emptySet())

        /** The confirmation the sheet produces when the user accepts exactly [plan]. */
        fun accepting(plan: RunPlan) = RunConfirmation(plan.toolIds, plan.hosts, plan.details)
    }
}

/** The run-start confirmation sheet's content as pure data (glyph + label; never colour alone). */
data class RunConfirmationSheet(
    val needed: Boolean,
    val headline: String,
    val toolLines: List<String>,
    val hostLines: List<String>,
    val warnings: List<String>,
    /** Each command it runs, whole. */
    val commands: List<String> = emptyList(),
    /** True while the plan is unrunnable (unsupported/invalid); the sheet must not offer Run. */
    val blocked: Boolean,
)

object RunConfirmationPresenter {

    fun present(
        plan: RunPlan,
        /** Hosts the user confirmed for this loop last time; hosts outside it are flagged NEW. */
        lastConfirmedHosts: Set<String>?,
        imported: Boolean,
        hasCloudSteps: Boolean,
    ): RunConfirmationSheet {
        if (plan.isEmpty) return RunConfirmationSheet(false, "", emptyList(), emptyList(), emptyList(), blocked = false)

        val toolLines = plan.toolUses.groupBy { it.toolId }.map { (id, uses) ->
            "${uses.first().sideEffect.glyph} ${ToolWords.label(id)}, in ${ToolWords.list(uses.map { it.nodeName }.distinct())}"
        }
        val hostLines = plan.hosts.map { h ->
            "${ToolSideEffect.NETWORK.glyph} $h" + when {
                lastConfirmedHosts == null -> ", for the first time"
                h !in lastConfirmedHosts -> ", new since last time"
                else -> ""
            }
        }
        val warnings = ArrayList<String>()
        if (imported && plan.usesNetwork) warnings += "⚠ This loop came from a file and reaches the web. Look at each address before you run it."
        if (imported && plan.details.isNotEmpty()) warnings += "⚠ This loop came from a file and runs commands. Read each one before you run it."
        if (plan.toolUses.isNotEmpty() && hasCloudSteps) warnings += "⚠ What these steps find goes on to the steps after them, and so to the cloud model."
        plan.unsupported.forEach { (n, t) -> warnings += "⚠ ${plan.names[n] ?: n} needs “$t”, which this version doesn't have. The loop can't run." }
        plan.invalid.forEach { (n, m) -> warnings += "⚠ ${plan.names[n] ?: n} isn't filled in right. ${ToolWords.problem(m)}" }
        val does = listOfNotNull(
            plan.hosts.size.takeIf { it > 0 }?.let { if (it == 1) "reaches 1 address" else "reaches $it addresses" },
            plan.details.size.takeIf { it > 0 }?.let { if (it == 1) "runs 1 command" else "runs $it commands" },
            "looks through what is on this phone".takeIf { plan.toolUses.any { u -> u.sideEffect == ToolSideEffect.READ_LOCAL } },
        )
        val headline = if (does.isEmpty()) "" else "This run ${ToolWords.list(does)}."
        return RunConfirmationSheet(
            needed = true, headline = headline, toolLines = toolLines, hostLines = hostLines,
            warnings = warnings, commands = plan.details.toList(), blocked = plan.unsupported.isNotEmpty() || plan.invalid.isNotEmpty(),
        )
    }
}

/** Egress notice for the import review (informational; the runner gate is what enforces). */
data class EgressNotice(val hosts: List<String>, val toolIds: List<String>) {
    val present: Boolean get() = toolIds.isNotEmpty()
    fun lines(): List<String> = buildList {
        if (!present) return@buildList
        if (hosts.isNotEmpty()) add("${ToolSideEffect.NETWORK.glyph} Reaches ${ToolWords.list(hosts)}. It won't run until you say yes to that.")
        add("Its steps can: ${toolIds.joinToString(", ") { ToolWords.label(it).replaceFirstChar(Char::lowercase) }}.")
    }

    companion object {
        val NONE = EgressNotice(emptyList(), emptyList())

        /** Registry-aware scan of the RAW (un-substituted) args, so tools this build does not know
         *  still show up by id. A network node whose host is not yet known (a `${param}` in the
         *  url) is listed as such rather than dropped. */
        fun of(graph: BpmnGraph, registry: LoopToolRegistry): EgressNotice {
            val toolNodes = graph.nodes.filter(ToolNodes::isToolNode)
            val ids = toolNodes.mapNotNull(ToolNodes::toolId).distinct()
            val hosts = LinkedHashSet<String>()
            for (n in toolNodes) {
                val t = registry.find(ToolNodes.toolId(n)!!)
                val raw = ToolNodes.rawArgs(n)
                if (t == null) {
                    if (raw.containsKey("url")) hosts += "an address in a step this version doesn't know"
                    continue
                }
                val h = t.hosts(raw)
                if (h.isNotEmpty()) hosts += h
                else if (t.sideEffect == ToolSideEffect.NETWORK) hosts += "an address you fill in"
            }
            return EgressNotice(hosts.toList(), ids)
        }
    }
}
