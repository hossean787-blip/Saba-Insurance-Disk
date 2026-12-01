package ir.saba.insurancedisk

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class JalaliDateTest {
    @Test fun convertsKnownGregorianDates() {
        assertEquals(JalaliDate.Date(1405, 9, 10), JalaliDate.fromGregorian(LocalDate.of(2026, 12, 1)))
        assertEquals(JalaliDate.Date(1406, 1, 1), JalaliDate.fromGregorian(LocalDate.of(2027, 3, 21)))
    }

    @Test fun periodIsZeroPadded() {
        assertEquals("1405/09", JalaliDate.Date(1405, 9, 10).period)
    }
}
