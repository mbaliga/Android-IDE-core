// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cost

import dev.fonebrew.domain.format.LocaleFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class MoneyTextTest {
    @Test fun `major units become the ledger's minor unit`() {
        assertEquals(250L, MoneyText.toMinor("2.50", "USD"))
        assertEquals(200L, MoneyText.toMinor("2", "USD"))
        assertEquals(250L, MoneyText.toMinor("2,5", "USD"))
        assertEquals(500L, MoneyText.toMinor("500", "JPY"))   // 0 fraction digits: minor == major
        assertEquals(5L, MoneyText.toMinor("0.05", "usd"))
        assertEquals(5L, MoneyText.toMinor(".05", "USD"))
        assertEquals(1_250L, MoneyText.toMinor("1.25", "KWD"))
    }

    @Test fun `bad input is null, never rounded or guessed`() {
        for (t in listOf("", " ", "abc", "1.2.3", "-1", "2.555", "1e3", "$5", ".")) assertNull("'$t'", MoneyText.toMinor(t, "USD"))
        assertNull(MoneyText.toMinor("2.5", "JPY"))            // JPY has no decimals
        assertNull(MoneyText.toMinor("99999999999999999999", "USD"))
    }

    @Test fun `what is typed is what is shown as the limit, in every kind of currency`() {
        for ((code, shown) in listOf("JPY" to "¥1,000", "USD" to "$1,000.00", "KWD" to "KWD1,000.000"))
            assertEquals(shown, LocaleFormat.currencyMinor(MoneyText.toMinor("1000", code)!!, code, Locale.US).replace("\u00a0", ""))
        for (code in listOf("JPY", "INR", "KWD")) assertEquals("1000", MoneyText.of(MoneyText.toMinor("1000", code), code))
        assertEquals("", MoneyText.of(null, "USD"))
        assertEquals("0.5", MoneyText.of(50, "USD"))
    }

    @Test fun `a comma for thousands is turned back and not taken for decimals`() {
        for (t in listOf("1,500", "12,500,000", "1,00,000")) for (code in listOf("USD", "JPY", "KWD")) {
            assertNull(MoneyText.toMinor(t, code))
            assertEquals("Leave out the comma: 1500, or 1.5.", MoneyText.problem(t, code))
        }
        assertEquals(375L, MoneyText.toMinor("0,375", "KWD"))
    }

    @Test fun `it says what is wrong`() {
        assertNull(MoneyText.problem("", "USD")); assertNull(MoneyText.problem("3.5", "USD"))
        assertEquals("Write a whole number.", MoneyText.problem("3.5", "JPY"))
        assertEquals("Write it with 2 decimals at most.", MoneyText.problem("3.555", "USD"))
        assertNotNull(MoneyText.problem("ten", "USD"))
    }

    @Test fun `a limit kept with two decimals becomes what was typed`() {
        assertEquals(1_000L, MoneyText.fromTwoDecimals(100_000, "JPY"))
        assertEquals(1_000_000L, MoneyText.fromTwoDecimals(100_000, "KWD"))
        assertEquals(100_000L, MoneyText.fromTwoDecimals(100_000, "INR"))
        assertEquals(1L, MoneyText.fromTwoDecimals(50, "JPY"))
        assertEquals(0L, MoneyText.fromTwoDecimals(0, "JPY"))
    }

    @Test fun `changing the currency says what goes`() {
        val all = CurrencyChange("USD", prices = true, limits = true, loops = 1).words("INR")
        assertEquals(
            "Fonebrew never looks up an exchange rate. So the prices you set and your spending limits in USD are taken off, and you type them again in INR. " +
                "One loop that runs by itself is switched off until it has a new limit. What you spent before isn't counted in INR.",
            all,
        )
        assertEquals("Fonebrew never looks up an exchange rate. What you spent before isn't counted in INR.", CurrencyChange("USD", false, false, 0).words("INR"))
    }
}
