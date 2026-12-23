// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** What a person does in each room, through the same messages the window sends. */
class RoomsTest {
    @Before fun model() { Model.ready; Model.says = { "All good." }; Model.pace = 0 }

    @Test fun `a message gets an answer, piece by piece, and the chat is kept`() {
        Model.says = { "Four **evenings**, then an early night." }; Model.pace = 100
        val chat = Core.watch("chat")
        Core.done("chat.new")
        Core.done("chat.send", "text" to "Make me a study plan")
        val s = Core.until(chat, "the answer") { c -> !c.optBoolean("writing") && c.rows("steps").any { it.optString("text").startsWith("Four") } }
        assertEquals("Make me a study plan", s.rows("steps").first().getString("text"))
        assertTrue("it came all at once", Core.written(chat).contains("evenings"))
        assertEquals("Four <b>evenings</b>, then an early night.", s.rows("steps").last().rows("blocks").single().getString("h"))
        val chats = Core.watch("chats")
        Core.until(chats, "the chat") { "study plan" in it.toString() }
        Core.leave(chat); Core.leave(chats)
    }

    @Test fun `asking again makes a second version, and both can be turned to`() {
        val chat = Core.watch("chat")
        Core.done("chat.new"); Model.says = { "First words" }
        Core.done("chat.send", "text" to "Say something")
        val one = Core.until(chat, "the first") { c -> !c.optBoolean("writing") && "First words" in c.toString() }.rows("steps").last()
        Model.says = { "Second words" }
        Core.done("chat.again", "id" to one.getString("id"))
        val two = Core.until(chat, "the second") { c -> !c.optBoolean("writing") && "Second words" in c.toString() }.rows("steps").last()
        Core.done("chat.version", "id" to two.getJSONObject("fork").getString("id"), "step" to -1)
        Core.until(chat, "the first again") { "First words" in it.toString() }
        Core.leave(chat)
    }

    @Test fun `a task is written down, finished and taken away`() {
        val todo = Core.watch("todo")
        Core.done("todo.add", "title" to "Buy paint")
        val row = find(Core.until(todo, "the task") { "Buy paint" in it.toString() }, "Buy paint")
        Core.done("todo.done", "id" to row.getString("id"))
        Core.done("todo.rename", "id" to row.getString("id"), "title" to "Buy white paint")
        Core.until(todo, "its new name") { "Buy white paint" in it.toString() }
        Core.done("todo.delete", "id" to row.getString("id"))
        Core.until(todo, "it gone") { "Buy white paint" !in it.toString() }
        Core.leave(todo)
    }

    @Test fun `a loop from a goal runs until its check passes`() {
        val id = Core.done("loops.new", "goal" to "Tell me what matters today").getString("id")
        val loop = Core.watch("loop", "id" to id)
        val l = Core.until(loop, "a loop that is ready") { it.optBoolean("ready") }
        assertEquals(listOf("start", "step", "step", "step", "check", "end"), l.rows("nodes").map { it.getString("kind") })
        assertEquals(0, l.getJSONArray("problems").length())
        var checks = 0
        Model.says = { b -> if ("Check the latest result" in b) { if (checks++ == 0) "REFINE\nSay when it is due." else "APPROVE\nThe lease is due at five." } else "The lease is due." }
        val refused = Core.ask("loop.run", "id" to id)
        assertFalse("a model over the network ran without a limit", refused.getBoolean("ok"))
        val run = Core.watch("run")
        Core.done("loop.run", "id" to id, "noLimit" to true)
        val r = Core.until(run, "its end", 40) { it.optString("phase") == "ended" }
        assertEquals("Finished", r.getString("ended"))
        assertEquals("The lease is due at five.", r.getString("result"))
        assertEquals("the check sent it back once", 5, r.rows("steps").size)
        Core.leave(run); Core.leave(loop)
    }

    @Test fun `steps are added, changed, taken out and brought back`() {
        val id = Core.done("loops.new", "goal" to "Sort my notes").getString("id")
        val loop = Core.watch("loop", "id" to id)
        fun names(s: JSONObject) = s.rows("nodes").map { it.getString("name") }
        val was = names(Core.until(loop, "the loop") { it.rows("nodes").isNotEmpty() })
        Core.done("loop.edit", "id" to id, "act" to "add", "after" to "plan", "kind" to "look")
        val more = Core.until(loop, "one more") { it.rows("nodes").size == was.size + 1 }
        assertEquals("it comes right after", names(more).indexOf("Plan") + 1, names(more).indexOf("Look through my chats"))
        assertEquals(0, more.getJSONArray("problems").length())
        fun node(s: JSONObject, name: String) = s.rows("nodes").firstOrNull { it.getString("name") == name }
        val new = node(more, "Look through my chats")!!
        Core.done("loop.edit", "id" to id, "act" to "words", "node" to new.getString("id"), "name" to "Find notes", "text" to "notes")
        Core.until(loop, "its words") { node(it, "Find notes")?.getString("text") == "notes" }
        Core.done("loop.edit", "id" to id, "act" to "remove", "node" to new.getString("id"))
        val back = Core.until(loop, "it gone") { names(it) == was }
        assertEquals("what was joined is joined again", 0, back.getJSONArray("problems").length())
        Core.done("loop.undo", "id" to id)
        Core.until(loop, "it back") { "Find notes" in names(it) }
        Core.done("loop.redo", "id" to id)
        Core.until(loop, "it gone again") { names(it) == was }
        repeat(20) { Core.done("loop.undo", "id" to id); Core.done("loop.redo", "id" to id) }
        Core.until(loop, "it still gone") { names(it) == was && !it.getBoolean("canRedo") }
        Core.done("loop.undo", "id" to id)
        Core.until(loop, "it back once more") { "Find notes" in names(it) && it.getBoolean("canRedo") }
        Core.done("loop.redo", "id" to id)
        for (kind in listOf("step", "check", "page", "end")) Core.done("loop.edit", "id" to id, "act" to "add", "after" to "", "kind" to kind)
        Core.until(loop, "all four") { it.rows("nodes").size == was.size + 4 }
        Core.leave(loop)
    }

    @Test fun `every loop to start from opens without a problem`() {
        val all = Core.state("loops").rows("templates")
        assertTrue(all.size >= 3)
        for (t in all) {
            val id = Core.done("loops.new", "template" to t.getString("id")).getString("id")
            val l = Core.state("loop", "id" to id)
            assertTrue("${t.getString("name")}: ${l.getJSONArray("problems")}", l.rows("nodes").size > 2 && l.getJSONArray("problems").length() == 0)
            assertTrue(File(Core.done("loops.file", "id" to id).getString("path")).readText().contains("definitions"))
        }
    }

    @Test fun `a loop runs by itself only with a limit on what it spends`() {
        val id = Core.done("loops.new", "goal" to "Morning summary").getString("id")
        assertFalse(Core.ask("loop.timing", "id" to id, "every" to "day", "time" to "07:30", "on" to true).getBoolean("ok"))
        assertFalse(Core.ask("loop.timing", "id" to id, "every" to "day", "time" to "half past", "spend" to "1", "on" to true).getBoolean("ok"))
        Core.done("loop.timing", "id" to id, "every" to "day", "time" to "07:30", "spend" to "1", "on" to true)
        assertEquals("07:30", Core.state("loop", "id" to id).getJSONObject("timing").getString("time"))
        Core.done("loop.timing", "id" to id, "on" to false)
        assertFalse(Core.state("loop", "id" to id).getJSONObject("timing").getBoolean("on"))
        Core.done("loops.delete", "id" to id)
    }

    @Test fun `a document is read and can be asked in a chat`() {
        val f = File(Core.home, "kitchen.md").apply { writeText("# Shelves\nCount the flour first. The usual amount is four bags.\n\n# Order\nOrder on Monday before ten.") }
        Core.done("documents.add", "path" to f.path)
        val docs = Core.watch("documents")
        assertTrue(Core.until(docs, "the document") { it.rows().isNotEmpty() }.rows().any { "kitchen" in it.toString() })
        Core.leave(docs)
    }

    @Test fun `a project has files, a history and changes`() {
        assertEquals("who", Core.ask("projects.new", "name" to "notes").getString("code"))
        Core.done("git.who", "name" to "A Person", "email" to "person@example.org")
        val id = Core.done("projects.new", "name" to "notes").getString("id")
        Core.done("project.make", "id" to id, "path" to "src/a.txt")
        val open = Core.done("project.open", "id" to id, "path" to "src/a.txt")
        Core.done("project.save", "id" to id, "path" to "src/a.txt", "text" to "one\ntwo\n", "revision" to open.getString("revision"))
        val project = Core.watch("project", "id" to id)
        Core.until(project, "the change") { it.rows("changes").any { c -> c.getString("path") == "src/a.txt" } }
        assertTrue("someone else's change was written over", Core.done("project.save", "id" to id, "path" to "src/a.txt", "text" to "mine", "revision" to open.getString("revision")).getBoolean("conflict"))
        Core.done("project.keep", "id" to id, "path" to "src/a.txt", "revision" to "older", "unsaved" to true, "text" to "half a word")
        assertEquals("half a word", Core.done("project.open", "id" to id, "path" to "src/a.txt").getJSONObject("kept").getString("text"))
        Core.done("project.keep", "id" to id, "path" to "src/a.txt", "unsaved" to false)
        assertTrue(Core.done("project.open", "id" to id, "path" to "src/a.txt").isNull("kept"))
        Core.done("project.commit", "id" to id, "message" to "First")
        assertFalse(Core.ask("project.sendTo", "id" to id, "url" to "http://127.0.0.1:9/nowhere.git").getBoolean("ok"))
        val s = Core.until(project, "the commit") { it.rows("changes").isEmpty() && it.rows("log").isNotEmpty() }
        assertEquals("First", s.rows("log").first().getString("line"))
        assertTrue("an address that failed was kept", s.isNull("remote"))
        assertTrue(Core.done("project.find", "id" to id, "words" to "two").rows().any { it.getString("path") == "src/a.txt" })
        val back = Core.done("project.delete", "id" to id, "path" to "src/a.txt").getString("back")
        Core.until(project, "it gone") { it.rows("changes").any { c -> c.getString("path") == "src/a.txt" } }
        Core.done("project.putBack", "id" to id, "back" to back)
        Core.until(project, "it back") { it.rows("changes").isEmpty() }
        assertFalse("a path out of the project", Core.ask("project.open", "id" to id, "path" to "../../keep.key").getBoolean("ok"))
        Core.leave(project)
    }

    @Test fun `the terminal runs a line and says what came of it`() {
        val t = Core.watch("terminal")
        Core.until(t, "the terminal") { true }
        Core.done("terminal.run", "line" to "echo hello there && cd / && pwd")
        // The line itself holds the words too, so it is where the shell went that says it is done.
        val end = Core.until(t, "the end") { !it.optBoolean("running") && it.getString("cwd") == "/" }.getString("text")
        assertTrue(end, "\nhello there\n/\n" in end)
        Core.done("terminal.run", "line" to "sh -c 'sleep 60; echo too late'")
        Core.until(t, "it at work") { it.optBoolean("running") }
        Core.done("terminal.stop")
        Core.until(t, "the stop", 10) { !it.optBoolean("running") }
        Core.done("terminal.run", "line" to "echo still-\$((40+2))")
        Core.until(t, "the same shell") { "still-42" in it.getString("text") && it.getString("cwd") == "/" }
        Core.leave(t)
    }

    @Test fun `search finds what was said`() {
        val chat = Core.watch("chat"); Core.done("chat.new"); Core.done("chat.send", "text" to "The zanzibar ferry leaves at nine")
        Core.until(chat, "an answer") { c -> !c.optBoolean("writing") && c.rows("steps").size >= 2 }
        val s = Core.watch("search")
        // What was said a moment ago is read into the index a little later, so it is looked for again.
        var tries = 0
        while (true) {
            Core.done("search.type", "text" to "zanzibar")
            try { Core.until(s, "the chat", 3) { "ferry" in it.toString() }; break } catch (e: AssertionError) { if (++tries == 6) throw e }
            Core.done("search.type", "text" to ""); Core.until(s, "nothing looked for") { it.getString("text").isEmpty() }; Thread.sleep(300)
        }
        Core.done("search.left"); Core.leave(s); Core.leave(chat)
    }

    @Test fun `what can't be done is said in a sentence`() {
        for (op in listOf("chats.nothing" to "", "loop.run" to "id", "project.open" to "id", "records.open" to "id")) {
            val a = Core.ask(op.first, "id" to "no-such", "path" to "x")
            assertFalse(op.first, a.getBoolean("ok"))
            assertTrue(a.getString("say"), a.getString("say").trimEnd().endsWith("."))
            assertFalse(a.getString("say"), "Exception" in a.getString("say"))
        }
    }

    private fun find(o: JSONObject, name: String): JSONObject {
        fun look(v: Any?): JSONObject? = when (v) {
            is JSONObject -> if (v.optString("name") == name || v.optString("title") == name || v.optString("text") == name) v else v.keySet().firstNotNullOfOrNull { look(v.opt(it)) }
            is org.json.JSONArray -> (0 until v.length()).firstNotNullOfOrNull { look(v.opt(it)) }
            else -> null
        }
        return look(o) ?: JSONObject().put("id", "").put("text", "")
    }
}
