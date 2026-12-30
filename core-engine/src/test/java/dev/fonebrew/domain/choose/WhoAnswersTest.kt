// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.choose

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhoAnswersTest {
    private val small = Seat("s", "Small", cloud = false, goodAt = "Short questions", reads = 4_000)
    private val big = Seat("b", "Big", cloud = false, goodAt = "Longer writing", reads = 8_000)
    private val far = Seat("c", "Far", cloud = true, goodAt = "Hard questions.", seesPictures = true, searches = true, reads = 200_000)
    private val all = listOf(small, big, far)
    private fun says(index: Int, sure: Double? = 0.9) = SeatPicker { _, _ -> Picked(index, sure, "Small") }
    private val never = SeatPicker { _, _ -> error("a rule should have settled this") }

    @Test fun `the model on the phone picks, and the answer says who, for what and how sure`() = runTest {
        val v = WhoAnswers.choose(ToAnswer("prove this"), all, says(2, 0.873))
        assertEquals(far, v.seat)
        assertEquals("Small on this phone chose Far, 87% sure. Yours for hard questions.", v.line)
        val c = v.toChoice("the model")
        assertEquals("Far", c.chosen); assertEquals("Small", c.by); assertEquals(listOf("Small", "Big", "Far"), c.options)
    }

    @Test fun `being unsure never sends anything away, but may still pick here`() = runTest {
        val v = WhoAnswers.choose(ToAnswer("hm"), all, says(2, 0.4))
        assertEquals(small, v.seat)
        assertTrue(v.line.contains("wasn't sure"))
        assertEquals(big, WhoAnswers.choose(ToAnswer("hm"), all, says(1, 0.4)).seat)
        assertEquals(far, WhoAnswers.choose(ToAnswer("hm"), all, says(2, null)).seat)
    }

    @Test fun `what a model can't do is never a matter of opinion`() = runTest {
        assertEquals(far, WhoAnswers.choose(ToAnswer("look", pictures = true), all, never).seat)
        assertEquals(far, WhoAnswers.choose(ToAnswer("news", search = true), all, never).seat)
        assertEquals(far, WhoAnswers.choose(ToAnswer("long", tokens = 50_000), all, never).seat)
        val asked = ArrayList<Int>()
        WhoAnswers.choose(ToAnswer("longish", tokens = 5_000), all) { _, n -> asked += n; Picked(0, 0.9, "Small") }
        assertEquals(listOf(2), asked) // only Big and Far were left to choose from
    }

    @Test fun `a key, a password or a reached limit keeps it here`() = runTest {
        for (w in listOf("my password is hunter2222", "why does sk-abcdefghijklmnopqrstu fail", "-----BEGIN RSA PRIVATE KEY-----", "API_KEY=abc123def456")) {
            assertTrue(w, WhoAnswers.holdsSecret(w))
            assertFalse(WhoAnswers.choose(ToAnswer(w), all, says(1)).seat!!.cloud)
        }
        for (w in listOf("how do I reset a password?", "what is a token in a language model", "the secret: is it safe", "why does skip_serializing_if not work", "center .sk-loading-dots-animation")) assertFalse(w, WhoAnswers.holdsSecret(w))
        val v = WhoAnswers.choose(ToAnswer("x", stayHere = "the limit is used"), listOf(small, far), never)
        assertEquals(small, v.seat)
        assertTrue(v.line, v.line.contains("Far, the limit is used"))
    }

    @Test fun `with nobody able to answer it says why, and with nobody to choose it stays here`() = runTest {
        val none = WhoAnswers.choose(ToAnswer("look", pictures = true), listOf(small, big), never)
        assertNull(none.seat)
        assertTrue(none.why.contains("Small, it can't see pictures"))
        assertNull(WhoAnswers.choose(ToAnswer("x"), emptyList(), never).seat)
        assertEquals(small, WhoAnswers.choose(ToAnswer("x"), all, null).seat)
        assertEquals(small, WhoAnswers.choose(ToAnswer("x"), all) { _, _ -> null }.seat)
        assertEquals(small, WhoAnswers.choose(ToAnswer("x"), all, says(7)).seat)
    }

    @Test fun `the question holds both ends of a long message, and only a number counts as an answer`() {
        val q = WhoAnswers.question("start " + "x".repeat(9_000) + " end", all)
        assertTrue(q.contains("start ") && q.contains(" end\n") && q.length < 4_000)
        assertTrue(q.contains("3. Hard questions"))
        assertFalse("a small model picks whatever is called large", q.contains("cloud"))
        assertTrue(WhoAnswers.grammar(2).startsWith("root ::= thought? (\"1\" | \"2\")\n"))
        assertEquals(1, WhoAnswers.read(" 2", 3)); assertNull(WhoAnswers.read("4", 3)); assertNull(WhoAnswers.read("two", 3))
    }

    @Test fun `the smallest model that sorts well is asked, or else the biggest there is`() {
        assertEquals(2, WhoAnswers.whichSorts(listOf(1_100_000_000, 4_700_000_000, 2_490_000_000)))
        assertEquals(1, WhoAnswers.whichSorts(listOf(1_100_000_000, 2_100_000_000)))
        assertNull(WhoAnswers.whichSorts(emptyList()))
    }

    @Test fun `a first guess at what a model is for`() {
        assertEquals("Writing and fixing code", WhoAnswers.usualWork("qwen2.5-coder-3b", false, 2_000_000_000))
        assertTrue(WhoAnswers.usualWork("qwen2.5-7b", false, 4_700_000_000).startsWith("Explaining"))
    }

    @Test fun `a password said earlier keeps the whole chat here`() = runTest {
        val v = WhoAnswers.choose(ToAnswer("explain that in depth", secretAlong = true), listOf(small, far), never)
        assertEquals(small, v.seat)
        assertTrue(v.why, v.why.contains("key or a password"))
        assertNull(WhoAnswers.choose(ToAnswer("explain", secretAlong = true), listOf(far), null).seat)
    }
}
