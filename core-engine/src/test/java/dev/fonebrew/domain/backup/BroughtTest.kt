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
}
