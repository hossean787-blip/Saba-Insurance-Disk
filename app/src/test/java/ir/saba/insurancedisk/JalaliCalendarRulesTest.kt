package ir.saba.insurancedisk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JalaliCalendarRulesTest {
    @Test fun calculatesEsfandLengthForModernJalaliYears() {
        assertEquals(30, WorkDetailRules.maxDays(12, 1403))
        assertEquals(29, WorkDetailRules.maxDays(12, 1404))
        assertEquals(29, WorkDetailRules.maxDays(12, 1405))
        assertEquals(29, WorkDetailRules.maxDays(12, 1406))
        assertEquals(29, WorkDetailRules.maxDays(12, 1407))
        assertEquals(30, WorkDetailRules.maxDays(12, 1408))
        assertEquals(30, WorkDetailRules.maxDays(12, 1412))
    }

    @Test fun rejectsDayThirtyInCommonEsfandAndAllowsItInLeapEsfand() {
        assertNull(WorkDetailRules.calculate("30", "1", "0", 12, 1406))
        assertEquals(30, WorkDetailRules.calculate("30", "1", "0", 12, 1408)?.days)
    }

    @Test fun proratesEsfandAllowanceUsingItsActualLength() {
        assertEquals(26_000_000L,
            WorkDetailRules.prorateMonthlyAmount(52_000_000L, 15, 12, 1403))
        assertEquals(26_896_552L,
            WorkDetailRules.prorateMonthlyAmount(52_000_000L, 15, 12, 1404))
    }
}
