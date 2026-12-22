package dev.fonebrew.domain.cost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class MonthlyUseTest {
    private val dec = YearMonth.of(2026, 12)
    private val jan = YearMonth.of(2027, 1)

    @Test fun `use adds up inside a month and starts again in the next`() {
        val u = CloudUse().record("a", UsageReport(10, 5), dec).record("a", UsageReport(1, 1), dec).record("b", UsageReport(3, 0), dec)
        assertEquals(17, u.of("a", dec).total); assertEquals(0, u.of("a", jan).total)
        assertEquals(4, u.record("a", UsageReport(4, 0), jan).of("a", jan).total)
        assertEquals(u, u.record("a", UsageReport.ZERO, jan))
    }

    @Test fun `a provider stops at its own limit, says why, and is free again next month`() {
        val u = CloudUse().limit("a", 1_000).record("a", UsageReport(900, 99), dec)
        assertNull(u.refusal("a", "Groq", dec))
        val over = u.record("a", UsageReport(1, 0), dec)
        assertTrue(over.refusal("a", "Groq", dec)!!.startsWith("You set Groq to stop at 1,000 tokens a month, and it has used 1,000."))
        assertNull(over.refusal("a", "Groq", jan)); assertNull(over.refusal("b", "Other", dec))
        assertNull(over.limit("a", null).refusal("a", "Groq", dec))
    }

    @Test fun `it is kept as it was, and a damaged file is an empty one`() {
        val u = CloudUse().limit("a", 1_000).record("a", UsageReport(900, 99), dec)
        assertEquals(u, CloudUse.fromJson(u.toJson())); assertEquals(CloudUse(), CloudUse.fromJson("nonsense"))
    }
}
