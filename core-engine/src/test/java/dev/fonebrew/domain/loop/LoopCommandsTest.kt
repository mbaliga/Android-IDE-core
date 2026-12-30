// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopCommandsTest {
    private val projects = mutableListOf(CommandHome("p1", "app"), CommandHome("p2", "site"))
    private fun home(name: String?) = if (name == null) projects.firstOrNull() else projects.firstOrNull { it.name == name }

    private fun graph(vararg args: Map<String, String>) = BpmnGraph(
        "l", "Nightly",
        listOf(BpmnNode("s", BpmnNodeKind.START_EVENT, "Start")) +
            args.mapIndexed { i, a -> BpmnNode("c$i", BpmnNodeKind.SERVICE_TASK, "Run $i", ext = ToolNodes.toExt(RunCommandTool.ID, a)) } +
            BpmnNode("e", BpmnNodeKind.END_EVENT, "Done"),
        (listOf("s") + args.indices.map { "c$it" } + "e").zipWithNext().mapIndexed { i, (a, b) -> BpmnEdge("e$i", a, b) },
    )
    private fun of(vararg args: Map<String, String>, params: Map<String, String> = emptyMap()) = LoopCommands.of(graph(*args), params, ::home)

    @Test fun `a command is read whole, with what was filled in and the project it runs in now`() {
        val c = of(mapOf("command" to "make \${what}", "target" to "termux", "project" to "site"), params = mapOf("what" to "all && ls")).single()
        assertEquals("make all && ls", c.command)
        assertEquals("p2", c.projectId)
        assertEquals("In Termux, in site", c.where())
        assertEquals("On this phone, in app", of(mapOf("command" to "ls")).single().where())
        assertTrue(of(mapOf("command" to " ")).isEmpty())
    }

    @Test fun `a yes is for one command in one project in one place`() {
        val yes = of(mapOf("command" to "make")).map { it.key }.toSet()
        fun asks(vararg a: Map<String, String>) = LoopCommands.refusal(of(*a), yes, termuxReady = true)
        assertNull(asks(mapOf("command" to "make")))
        assertNull(asks(mapOf("command" to "make", "target" to "phone", "project" to "app")))
        assertTrue(asks(mapOf("command" to "make all"))!!.contains("needs your yes"))
        assertTrue(asks(mapOf("command" to "make", "target" to "termux")) != null)
        assertTrue(asks(mapOf("command" to "make", "project" to "site")) != null)
        assertTrue(asks(mapOf("command" to "make"), mapOf("command" to "rm -rf .")) != null)
        // The usual project is another one now.
        projects.add(0, CommandHome("p0", "aaa"))
        assertTrue(asks(mapOf("command" to "make")) != null)
    }

    @Test fun `what isn't here is said before anything else`() {
        val gone = of(mapOf("command" to "make", "project" to "old"))
        assertTrue(LoopCommands.refusal(gone, gone.map { it.key }.toSet(), true)!!.contains("no project of that name"))
        val t = of(mapOf("command" to "make", "target" to "termux"))
        assertTrue(LoopCommands.refusal(t, t.map { it.key }.toSet(), termuxReady = false)!!.contains("isn't set up"))
        projects.clear()
        assertTrue(LoopCommands.missing(of(mapOf("command" to "make")), true)!!.contains("there is none"))
    }

    @Test fun `it says what a command can reach where it runs`() {
        assertEquals(listOf(dev.fonebrew.domain.project.ProjectWork.REACH), LoopCommands.reach(of(mapOf("command" to "ls"))))
        assertEquals(2, LoopCommands.reach(of(mapOf("command" to "ls"), mapOf("command" to "ls", "target" to "termux"))).size)
    }

    @Test fun `commands with a yes run without a question, and an address is still asked about`() = runBlocking {
        val g = graph(mapOf("command" to "make")).let { g ->
            g.copy(nodes = g.nodes + BpmnNode("w", BpmnNodeKind.SERVICE_TASK, "Look", ext = ToolNodes.toExt("search_workspace", mapOf("query" to "x"))), edges = listOf(BpmnEdge("1", "s", "c0"), BpmnEdge("2", "c0", "w"), BpmnEdge("3", "w", "e")))
        }
        val ran = ArrayList<String>(); val asked = ArrayList<String>()
        val r = GraphRunner(
            generatorFor = { error("no model step") },
            tools = LoopTools.registry({ _, _, _ -> error("no") }, { _, _ -> emptyList() }, { _, c, _, _, _ -> ran += c; dev.fonebrew.domain.execution.CommandOutcome(dev.fonebrew.domain.execution.CommandOutcome.Kind.SUCCEEDED, "ok") }),
            mayUse = { asked += it.toolId; true },
        ).run(g, "o", confirmation = LoopCommands.confirming(g, emptyMap(), RunConfirmation.NONE))
        assertTrue(r.stoppedBecause, r.reachedEnd)
        assertEquals(listOf("make"), ran)
        assertEquals(listOf("search_workspace"), asked)
    }

    @Test fun `with nobody watching, only a model named for the step may be in the cloud`() {
        fun step(model: String?) = BpmnGraph("l", "L", listOf(BpmnNode("t", BpmnNodeKind.TASK, "Write", ext = model?.let { mapOf("model" to it) }.orEmpty())), emptyList())
        val cloud = "gpt" to true
        assertNull(LoopSpending.unnamedCloud(step("gpt"), askFirst = true) { cloud })
        assertTrue(LoopSpending.unnamedCloud(step(null), askFirst = true) { cloud }!!.contains("names no model"))
        assertNull(LoopSpending.unnamedCloud(step(null), askFirst = false) { cloud })
        assertTrue(LoopSpending.unnamedCloud(step("gone"), askFirst = false) { cloud }!!.contains("isn't here any more"))
        assertNull(LoopSpending.unnamedCloud(step("gone"), askFirst = true) { "qwen" to false })
        assertNull(LoopSpending.unnamedCloud(step(null), askFirst = true) { null })
    }
}
