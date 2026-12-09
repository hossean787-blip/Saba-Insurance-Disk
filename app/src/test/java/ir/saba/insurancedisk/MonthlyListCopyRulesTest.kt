package ir.saba.insurancedisk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MonthlyListCopyRulesTest {
    @Test fun capsDaysToDestinationMonthLength() {
        assertEquals(30, MonthlyListCopyRules.capDays(31, 30))
        assertEquals(20, MonthlyListCopyRules.capDays(20, 31))
        assertEquals(0, MonthlyListCopyRules.capDays(0, 29))
    }

    @Test fun proratesAllowancesAgainstDestinationCalendarMonth() {
        assertEquals(25_161_290L, MonthlyListCopyRules.prorate(52_000_000L, 15, 1, 1405))
        assertEquals(26_000_000L, MonthlyListCopyRules.prorate(52_000_000L, 15, 7, 1405))
        assertEquals(5_000_000L, MonthlyListCopyRules.prorate(5_000_000L, 30, 7, 1405))
    }

    @Test fun rejectsInvalidDayCounts() {
        assertThrows(IllegalArgumentException::class.java) {
            MonthlyListCopyRules.capDays(-1, 31)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MonthlyListCopyRules.capDays(10, 0)
        }
    }
}
