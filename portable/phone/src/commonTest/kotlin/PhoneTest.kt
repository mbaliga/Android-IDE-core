// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds

private val MAIN = Dispatchers.Default.limitedParallelism(1)

/** The app as the iPhone's screens see it, with the model that repeats what it is told. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhoneTest {
    private fun app(): Fonebrew {
        Fonebrew.withStandInModel(true)
        val root = File.createTempFile("fonebrew", "test").let { it.delete(); it.mkdirs(); it }
        dev.fonebrew.phone.Phone.device = { dev.fonebrew.phone.DeviceFacts(8_000_000_000, 5_000_000_000, "arm64") }
        return Fonebrew(File(root, "files").also { it.mkdirs() }.absolutePath, File(root, "cache").also { it.mkdirs() }.absolutePath, ASSETS, "0.0-test").also { mine = it }
    }
    /** On an iPhone the tests hold the main thread, so what the app does there gets one thread of its own instead. */
    private fun real(body: suspend () -> Unit): TestResult {
        Dispatchers.setMain(MAIN)
        return runTest(timeout = 90.seconds) { withContext(Dispatchers.Main) { body() } }
    }
    private suspend fun <S : Any> Feed<S>.until(what: String, ok: (S) -> Boolean): S {
        val end = System.currentTimeMillis() + 25_000
        while (System.currentTimeMillis() < end) { if (ok(now)) return now; delay(10) }
        val run = mine?.loops?.state?.now?.run
        error("never: $what; ${said()}; run: ${run?.let { r -> "${r.running} ${r.header} ended=${r.ended} error=${r.error} note=${r.note} asks=${r.question?.title} " + r.steps.joinToString { it.name + "=" + it.state } }}")
    }
    private var mine: Fonebrew? = null
    private fun said() = mine?.notice?.now?.line

    @Test fun aNewChatOffersTheSizesAndAnswersOnceThereIsAModel() = real {
        val f = app()
        val s = f.models.state.until("sizes") { it.sizes.isNotEmpty() }
        assertTrue(s.sizes.any { it.chosen }, "one is picked for this phone")
        f.models.choose(f.models.state.until("models") { it.choices.isNotEmpty() }.choices.first().id)
        f.chat.state.until("ready") { it.canSend }
        f.chat.send("Hello **there**")
        val done = f.chat.state.until("answered") { it.turns.size == 2 && !it.busy }
        assertTrue(done.turns[0].mine); assertFalse(done.turns[1].cloud); assertTrue(done.turns[1].blocks.isNotEmpty())
        assertEquals("on this phone", done.place)
        f.chat.star(done.turns[1].id); f.chat.state.until("starred") { it.turns[1].starred }
        f.chat.tryAgain(done.turns[1].id)
        val two = f.chat.state.until("two ways") { !it.busy && it.turns.size == 2 && it.turns[1].ways == 2 }
        f.chat.otherWay(two.turns[1].id, false); f.chat.state.until("the first again") { it.turns[1].id == done.turns[1].id }
        val list = f.chats.state.until("in the list") { it.groups.isNotEmpty() }
        assertEquals("Today", list.groups[0].name)
        f.chats.rename(list.groups[0].chats[0].id, "Greetings"); f.chat.state.until("named") { it.title == "Greetings" }
        assertTrue(f.tree.state.until("tree") { it.rows.size == 3 }.rows.any { it.branches == 2 })
        f.chat.startNewChat(); f.chat.state.until("empty") { it.turns.isEmpty() }
    }

    @Test fun aLoopFromATemplateRunsToItsEnd() = real {
        val f = app(); var id: String? = null
        f.loops.fromTemplate("weigh-options.floop.json") { id = it }
        f.loops.state.until("there") { it.loops.any { l -> l.id == id } }
        val sheet = assertNotNull(f.loops.sheet(id!!, emptyMap()))
        assertNotNull(f.loops.start(id!!, emptyMap(), false, "", "", "", false, false).takeIf { sheet.blanks.isNotEmpty() } ?: "nothing to fill in")
        val filled = sheet.blanks.associate { it.id to "tea or coffee" }
        var trial: UiTrial? = null; f.loops.tryOut(id!!, filled) { trial = it }
        repeat(1_500) { if (trial == null) delay(10) }; assertTrue(trial!!.steps.isNotEmpty())
        assertNull(f.loops.start(id!!, filled, true, "6", "", "", false, false))
        val run = f.loops.state.until("ended") { it.run?.running == false && it.run?.ended != null }.run!!
        assertTrue(run.steps.isNotEmpty(), "its steps show")
        delay(800); f.runs.refresh(); assertTrue(f.runs.state.until("kept") { it.runs.isNotEmpty() }.runs[0].mark == "loop")
        f.loops.edit(id!!); val e = f.loops.edit.until("open") { it.steps.size > 2 }
        assertEquals("start", e.steps.first().kind); assertEquals("end", e.steps.last().kind)
        val new = f.loops.addAfter(e.steps[1].id); f.loops.setStep(new, "Sleep on it", "Wait a day.", null)
        assertEquals("Sleep on it", f.loops.edit.until("added") { it.steps.any { s -> s.id == new && s.name == "Sleep on it" } }.steps.first { it.id == new }.name)
        f.loops.removeStep(new); f.loops.edit.until("gone") { it.steps.none { s -> s.id == new } }
        assertEquals(id, f.loops.save())
    }

    @Test fun aDocumentsOwnProcedureBecomesALoop() = real {
        val f = app(); var id: String? = null
        f.documents.addText("Making tea\n\nProcedure\n1. Boil the water.\n2. Warm the pot.\n3. Add the leaves and pour.\n4. Wait four minutes.\n") { id = it }
        repeat(1_500) { if (id == null) delay(10) }; f.documents.open(id!!)
        val s = f.documents.state.until("found") { it.procedures.isNotEmpty() }
        f.documents.pick(s.procedures[0].id); var made = 0; f.documents.make { made = it }
        f.loops.state.until("made") { it.loops.size > 0 && made == 1 }
    }

    @Test fun toDoAndSearch() = real {
        val f = app(); f.start(); f.todo.add("Buy marmalade")
        val t = f.todo.state.until("there") { it.open.size == 1 }.open[0]; f.todo.due(t.id, 0); assertEquals("Due today", f.todo.state.until("due") { it.open[0].due != null }.open[0].due)
        delay(3_000); f.search.type("marmalade"); assertEquals("task", f.search.state.until("found") { it.hits.isNotEmpty() }.hits[0].kind)
        f.todo.toggle(t.id); f.todo.state.until("done") { it.done.size == 1 && it.open.isEmpty() }
    }

    @Test fun aProjectStartsHereAndTheAgentWorksOnIt() = real {
        val f = app(); f.settings.setIdentity("A Person", "person@example.org"); f.develop.start("Notes", f.develop.starters.first().id)
        val s = f.develop.state.until("open") { it.openId != null && it.files.isNotEmpty() && it.branch.isNotEmpty() }
        f.develop.openFile(s.files.first { !it.folder }.path); val o = assertNotNull(f.develop.file()); assertNull(o.refused)
        f.develop.type(o.text + "\nOne more line.\n"); assertNull(f.develop.saveFile(false)); f.develop.closeFile()
        val c = f.develop.state.until("changed") { it.changes.isNotEmpty() }.changes[0]
        var d: UiFileDiff? = null; f.develop.diff(c.path) { d = it }; repeat(1_500) { if (d == null) delay(10) }; assertTrue(d!!.added >= 1)
        f.develop.stageAll(); f.develop.state.until("staged") { it.busy == null && it.changes.all { x -> x.staged } }
        f.develop.commit("One more line"); f.develop.state.until("clean") { it.busy == null && it.changes.isEmpty() }
    }

    @Test fun aCopyComesBack() = real {
        val f = app(); f.todo.add("Keep me"); f.todo.state.until("there") { it.open.size == 1 }
        var path: String? = null; f.settings.saveCopy { path = it }; repeat(500) { if (path == null) delay(10) }
        val g = app(); g.settings.bringBack(path!!); g.todo.state.until("back") { it.open.any { t -> t.title == "Keep me" } }
    }

    @Test fun whatLeavesNamesNothingAndroid() = real { val f = app(); assertTrue(f.settings.uses.isNotEmpty()); assertTrue(f.settings.uses.none { "Android" in it.whenText + it.to + it.carries + it.title || "Termux" in it.to + it.whenText + it.title }, f.settings.uses.filter { "Android" in it.whenText + it.to + it.carries + it.title || "Termux" in it.to + it.whenText + it.title }.joinToString { it.id }) }
}

class BlocksTest {
    @Test fun splits() {
        val b = Blocks.of("# Title\nSome *words*\nmore\n\n- one\n  still one\n- two\n1. first\n\n> said\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n```diff\n--- a\n+++ b\n@@ -1 +1 @@\n-old\n+new\n```\n---\n```kotlin\nval x")
        assertEquals("HEADING PARAGRAPH BULLET BULLET BULLET QUOTE TABLE DIFF RULE CODE", b.joinToString(" ") { it.kind.name })
        assertEquals("one\nstill one", b[2].text); assertEquals("1.", b[4].marker); assertEquals(listOf("1", "2"), b[6].cells[1])
        assertEquals("@-+", b[7].lines.joinToString("") { it.sign }); assertEquals("val x", b[9].text)
    }
    @Test fun money() { assertEquals(150, MoneyText.toMinor("1.5")); assertNull(MoneyText.toMinor("a")); assertEquals("1.5", MoneyText.of(150)); assertEquals("2", MoneyText.of(200)) }
}
