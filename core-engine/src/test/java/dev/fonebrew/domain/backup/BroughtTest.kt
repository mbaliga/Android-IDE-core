// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BroughtTest {
    @Test fun theClosingSentenceSaysWhatCameBack() {
        assertEquals("Everything in that copy is already here.", Brought(0, 0, 0, 0, 0, 0, 0).toString())
        assertEquals("Brought back 1 chat, 2 loops and 1 to-do.", Brought(1, 6, 2, 1, 0, 0, 0).toString())
        assertEquals("Brought back 3 messages.", Brought(0, 3, 0, 0, 0, 0, 0).toString())
        assertTrue(Brought(1, 1, 0, 0, 0, 0, 2).toString().endsWith("2 messages had no chat to belong to and stayed out."))
    }

    @Test fun aLoopThatStartedByItselfIsSaidToBeSwitchedOff() =
        assertEquals("Brought back 1 loop. 1 loop used to start by itself. That is switched off here until you switch it on.", Brought(0, 0, 1, 0, 0, 0, 0, schedules = 1).toString())

    @Test fun whatWasAddedAroundChatsAlreadyHereIsSaid() =
        assertEquals("Brought back 4 tags, ratings and marks.", Brought(0, 0, 0, 0, 0, 0, 0, aroundChats = 4).toString())

    @Test fun aCopyThatOnlyBroughtSettingsIsNotSaidToBringNothing() =
        assertEquals("Brought back what was missing of the settings, prices and spending.", Brought(0, 0, 0, 0, 0, 0, 0, besides = true).toString())

    @Test fun moneyThatStayedOutIsSaid() =
        assertTrue(Brought(1, 1, 0, 0, 0, 0, 0, otherMoney = "INR" to "USD").toString().endsWith("Its prices and spending were counted in INR and this phone counts in USD, so they stayed out."))

    @Test fun whatStayedOutIsSaid() {
        assertEquals("Nothing in that copy was missing here. The copy's look and settings stayed out, because this phone already has its own.", Brought(0, 0, 0, 0, 0, 0, 0, otherLook = true, otherSettings = true).toString())
        assertEquals("Brought back 1 loop and 2 personas. 1 persona is set up differently here and stayed as it is. The copy's look stayed out, because this phone already has its own.", Brought(0, 0, 1, 0, 0, 0, 0, personas = 2, otherPersonas = 1, otherLook = true).toString())
        assertTrue(Brought(0, 0, 0, 0, 0, 0, 0, otherPersonas = 2, otherSettings = true).toString().endsWith("2 personas are set up differently here and stayed as they are. The copy's settings stayed out, because this phone already has its own."))
    }
}
