// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The window, its examples and this core speak of the same things. */
class ProtocolTest {
    private val here = File("..").canonicalFile
    private val qml = File(here, "app/qml").walk().filter { it.extension == "qml" }.associate { it.name to it.readText() }

    @Test fun `everything the window asks for is answered here`() {
        val asked = qml.values.flatMap { t -> Regex("Core\\.call\\(([^;]*?)[,)]\\s*[{\\[]|Core\\.call\\((\"[a-zA-Z.]+\")").findAll(t).flatMap { Regex("\"([a-z]+\\.[a-zA-Z]+)\"").findAll(it.value) }.map { it.groupValues[1] } }.toSet()
        assertTrue("found only $asked", asked.size > 80)
        assertEquals("ops nobody answers", emptySet<String>(), asked - Core.wire.opNames - "voice.read")
        val watched = qml.values.flatMap { t -> Regex("Topic \\{[^}]*?name: \"([a-z]+)\"").findAll(t).map { it.groupValues[1] } }.toSet()
        assertTrue("found only $watched", watched.size > 15)
        assertEquals("topics nobody keeps", emptySet<String>(), watched - Core.wire.topicNames)
    }

    @Test fun `the examples have the shapes that come from here`() {
        val examples = JSONObject(File(here, "protocol/examples/everything.json").readText()).getJSONObject("topics")
        val wrong = ArrayList<String>()
        for (name in examples.keySet().sorted()) {
            val example = examples.optJSONObject(name) ?: continue
            if (name !in Core.wire.topicNames) { wrong += "$name isn't a topic"; continue }
            compare(name, example, Core.state(name, *made(name)), wrong)
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    /** One loop and one project to look at, since those topics are about one of them. */
    private fun made(topic: String): Array<Pair<String, Any?>> = when (topic) {
        "loop" -> arrayOf("id" to Core.done("loops.new", "goal" to "Say what matters today").getString("id"))
        "project" -> arrayOf("id" to Core.done("projects.new", "practice" to true).getString("id"))
        "agent" -> arrayOf("project" to Core.done("projects.new", "practice" to true).getString("id"))
        else -> emptyArray()
    }

    /** What both sides show has the same kind; what only the example shows must be something that may be left out. */
    private fun compare(at: String, example: JSONObject, real: JSONObject, wrong: MutableList<String>) {
        for (k in example.keySet()) {
            val e = example.opt(k); val r = real.opt(k)
            if (e == null || e == JSONObject.NULL || r == null || r == JSONObject.NULL) continue
            when {
                e is JSONObject && r is JSONObject -> compare("$at.$k", e, r, wrong)
                e is JSONArray && r is JSONArray -> if (e.length() > 0 && r.length() > 0) { val a = e.opt(0); val b = r.opt(0); if (a is JSONObject && b is JSONObject) compare("$at.$k[]", a, b, wrong) else if (kind(a) != kind(b)) wrong += "$at.$k[] is ${kind(b)}, the example says ${kind(a)}" }
                kind(e) != kind(r) -> wrong += "$at.$k is ${kind(r)}, the example says ${kind(e)}"
            }
        }
        if (real.length() > 0) example.keySet().filter { !real.has(it) && example.opt(it) != JSONObject.NULL && "$at.$it" !in MAY_BE_LEFT_OUT }.forEach { wrong += "$at.$it only stands in the example" }
    }
    private fun kind(v: Any?) = when (v) { is Number -> "a number"; is String -> "text"; is Boolean -> "yes or no"; is JSONArray -> "a list"; is JSONObject -> "an object"; else -> "nothing" }

    private companion object { val MAY_BE_LEFT_OUT = setOf(
        // Nobody has worked yet, nothing was run, and no private chat is open.
        "agent.model", "agent.status", "agent.outcome", "incognito.cloud", "incognito.problem", "chat.room", "loop.timing", "project.remote",
        "run.loop", "run.name", "run.line", "run.cloud", "run.ended", "run.result",
    ) }
}
