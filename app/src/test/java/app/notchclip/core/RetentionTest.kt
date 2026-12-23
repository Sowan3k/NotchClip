package app.notchclip.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RetentionTest {
    @Test fun labelsReadNaturally() {
        assertEquals("Never", Retention.label(0))
        assertEquals("1 day", Retention.label(1))
        assertEquals("5 days", Retention.label(5))
        assertEquals("1 week", Retention.label(7))
        assertEquals("2 weeks", Retention.label(14))
        assertEquals("1 month", Retention.label(30))
        assertEquals("45 days", Retention.label(45))
        assertEquals("2 months", Retention.label(60))
        assertEquals("3 months", Retention.label(90))
    }

    @Test fun rangeIsOneDayToThreeMonths() {
        assertEquals(1, Retention.clamp(0))
        assertEquals(90, Retention.clamp(400))
        assertEquals(30, Retention.clamp(30))
    }
}
