// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import dev.fonebrew.domain.choose.Seat
import dev.fonebrew.domain.choose.ToAnswer
import dev.fonebrew.domain.choose.WhoAnswers
import dev.fonebrew.inference.LlamaCppEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * How often a model of the size a phone holds sorts a message the way a person would. The messages and the
 * answers were made up for this, so it says how it does on plain cases and no more. Runs only where
 * `FONEBREW_MODEL_FILE` names a model, and never fails the build over what a model picks.
 */
class RealModelChoiceTest {
    private val seats = listOf(
        Seat("s", "Small", false, "Short questions, small talk, quick rewording"),
        Seat("k", "Coder", false, "Writing and fixing code"),
        Seat("c", "Cloud", true, "Hard questions, long reasoning, long documents"),
    )
    private val cases = listOf(
        "hi, how are you?" to 0, "Make this sound friendlier: send me the file" to 0, "What's the capital of Peru?" to 0, "Thanks, that worked!" to 0,
        "Shorten this to one line: we would like to inform you that the office is closed on Monday" to 0, "What's 18% of 250?" to 0, "Give me a synonym for happy" to 0, "Say good morning in Hindi" to 0,
        "Write a Python function that removes duplicates from a list but keeps the order" to 1, "Why does this Kotlin code crash? val x: String = null!!" to 1,
        "Add error handling to this shell script: cp a b; rm a" to 1, "Convert this SQL query to use a join instead of a subquery" to 1, "Write a unit test for a date parser in Java" to 1,
        "My CSS grid overflows on small screens, here is the rule: grid-template-columns: 300px 1fr" to 1, "Explain what this regex matches and fix it: ^[a-z]+@$" to 1, "Refactor this loop into a map: for (i in list) out.add(i * 2)" to 1,
        "Compare three ways to structure a company for a founder who may move countries in two years, with the tax effects of each and which you'd choose" to 2,
        "Work through whether free will is compatible with determinism, taking the strongest objection to each side seriously" to 2,
        "Here is a 40 page contract. Find every clause that limits our liability and explain how they interact" to 2,
        "Prove that there are infinitely many primes of the form 4k+3" to 2, "Plan a two year research programme on urban heat, with methods, risks and what would change your mind" to 2,
        "Analyse why the Vijayanagara empire fell, weighing the main historians against one another" to 2, "Design an experiment to tell whether a new teaching method works, and list everything that could mislead us" to 2,
        "Derive the optimal strategy for this three player auction and check it for each edge case" to 2,
    )

    @Test fun `how often a real model sorts a message as a person would`() {
        val model = System.getenv("FONEBREW_MODEL_FILE")
        assumeTrue("no model to ask", !model.isNullOrBlank())
        val engine = LlamaCppEngine()
        val talk = StringBuilder()
        val heard = StringBuilder()
        var right = 0; var away = 0; var ms = 0L
        runBlocking {
            engine.loadModel(model!!, 8192)
            val picker = OnPhonePicker(engine, "it") { t -> if (heard.length < 600) heard.append("${t.text.replace("\n", "\\n")}(${t.logprob}) ") }
            for ((words, want) in cases) {
                val at = System.nanoTime()
                val v = WhoAnswers.choose(ToAnswer(words), seats, picker)
                ms += (System.nanoTime() - at) / 1_000_000
                val got = seats.indexOf(v.seat)
                if (got == want) right++ else if (got == 2) away++
                talk.append("${if (got == want) "ok " else "NOT"} wanted ${seats[want].name}, got ${v.seat?.name} (${v.sure?.let { "%.2f".format(it) }}): ${words.take(70)}\n")
            }
        }
        val line = "Choosing who answers: $right of ${cases.size} as a person would; $away sent to the cloud that needn't have been; ${ms / cases.size} ms each here.\n"
        talk.append("Its first words, with how likely each was: $heard\n")
        println(line); println(talk)
        System.getenv("FONEBREW_MODEL_REPORT")?.let { File("$it.choice").writeText(line); File("$it.choice.talk").writeText("$talk") }
    }
}
