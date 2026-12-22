package dev.fonebrew.domain.organise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganiseTest {
    private val now = 1_000L * 24 * 60 * 60 * 1000
    private fun chat(id: String, vararg said: String, group: String? = null, tags: List<String> = emptyList(), at: Long = now) = ChatFacts(id, said.toList(), said.joinToString("\n"), at, group = group, tags = tags)

    @Test fun `a name leaves out the pleasantries and stops at a word`() {
        assertEquals("Plan a weekend in Hampi", Organise.titleOf("Hi! Can you please plan a weekend in Hampi? We like ruins."))
        assertEquals("Turn these notes into a checklist", Organise.titleOf("turn these notes into a checklist\n- hall\n- caterer"))
        val long = Organise.titleOf("Compare the total cost of ownership of three electric scooters sold in Hyderabad this year")!!
        assertTrue(long, long.length <= Organise.TITLE_CHARS && !long.endsWith(" "))
        assertNull(Organise.titleOf("123 456")); assertNull(Organise.titleOf(""))
        assertEquals("Hi", Organise.titleOf("hi"))
    }

    @Test fun `tags are the words that keep coming back`() {
        assertEquals(listOf("scaffold", "inspection"), Organise.tagsOf(listOf("How often is a scaffold inspection due?", "Who signs the scaffold tag after an inspection?")))
        assertEquals("code", Organise.tagsOf(listOf("```kotlin\nfun a() = 1\n```")).first())
        assertTrue(Organise.tagsOf(listOf("what would you do with this one")).isEmpty())
    }

    @Test fun `a group is one that already exists, never a new one`() {
        val others = listOf(chat("a", "x", group = "Site safety", tags = listOf("scaffold", "inspection")), chat("b", "x", group = "Kitchen", tags = listOf("bread")))
        assertEquals("Site safety", Organise.groupFor(chat("n", "q"), listOf("inspection", "scaffold"), others))
        assertEquals("Kitchen", Organise.groupFor(chat("n", "New tiles for the kitchen, tiles"), listOf("tiles"), others))
        assertNull(Organise.groupFor(chat("n", "q"), listOf("scaffold"), others))
    }

    @Test fun `what a person named or starred is left alone, and only old chats are put forward for the archive`() {
        val old = chat("o", "Fix the fix the boat", at = now - Organise.OLD_AFTER_MS - 1)
        val t = Organise.byRules(old.copy(named = true), emptyList(), now)
        assertNull(t.title); assertTrue(t.archive)
        assertFalse(Organise.byRules(old.copy(starred = true), emptyList(), now).archive)
        assertFalse(Organise.byRules(old.copy(lastActiveAt = now), emptyList(), now).archive)
    }

    @Test fun `a model's answer is used where it is usable`() {
        val c = chat("n", "Plan plan a trip"); val rules = Tidying("n", "Plan a trip", listOf("plan"))
        val good = Organise.read("Title: Weekend in Hampi.\nTags: travel, Hampi, the, two words\nGroup: trips", c, listOf("Trips"), rules, "Qwen")
        assertEquals(Tidying("n", "Weekend in Hampi", listOf("travel", "hampi"), "Trips", by = "Qwen"), good)
        assertNull("a group nobody has is not made up", Organise.read("Title: A\nTags: travel\nGroup: Voyages", c, listOf("Trips"), rules, "Q").group)
        assertEquals("nonsense falls back to the rules", rules, Organise.read("Sure! Here is a chat about trips.", c, emptyList(), rules, "Q"))
        assertNull(Organise.read("Title: Mine now\nTags: travel", c.copy(named = true), emptyList(), rules.copy(title = null), "Q").title)
    }

    @Test fun `a name that only repeats the first words is not suggested`() {
        fun of(first: String) = Organise.byRules(ChatFacts("a", listOf(first)), emptyList(), 0)
        assertNull(of("How often is a scaffold inspected?").title)
        assertTrue(of("Plan a weekend in Hampi").isEmpty)
        assertEquals("Plan a weekend in Hampi", of("Hi, please plan a weekend in Hampi").title)
        val chat = ChatFacts("a", listOf("Plan a weekend in Hampi"))
        assertNull(Organise.read("Title: plan a weekend in Hampi.\nTags: travel", chat, emptyList(), of("Plan a weekend in Hampi"), "Q").title)
    }
}
