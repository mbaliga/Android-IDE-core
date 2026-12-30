// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.inference.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

class ProviderSaidTest {
    @Test fun aRefusalSaysWhoAndWhyAndWhatToDo() = assertEquals(
        "Groq didn't accept the key or token (401). Check it in Settings. It said: Invalid API Key.",
        ProviderSaid.failed("Groq", 401, """{"error":{"message":"Invalid API Key"}}""", null).message,
    )

    @Test fun aLostConnectionIsStillALostConnection() {
        val e = ProviderSaid.failed("Groq", null, null, UnknownHostException("Unable to resolve host"))
        assertTrue(e is IOException)
        assertEquals("Groq didn't answer. It couldn't be reached. Check the connection and the address.", e.message)
        assertTrue(ProviderSaid.failed("Groq", 200, null, null).message!!.endsWith("Try again."))
    }

    @Test fun anErrorInTheMiddleOfAnAnswerKeepsItsKind() {
        assertEquals("Gemini stopped before the end (UNAVAILABLE). It said: The model is overloaded.", ProviderSaid.midway("Gemini", "UNAVAILABLE: The model is overloaded."))
        assertEquals("X stopped before the end. It said: Overloaded.", ProviderSaid.midway("X", "error: Overloaded"))
        assertEquals("X stopped before the end. Try again.", ProviderSaid.midway("X", "error: "))
    }
}
