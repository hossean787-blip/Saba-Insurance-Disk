package ir.saba.insurancedisk

import org.junit.Assert.*
import org.junit.Test

class MonthlyCopyTest {
    private val source = listOf(
        MonthlyCopy.SourceRow(1, 10, "زهرا محمدی", 30, 5_541_850L, 2_000_000L,
            seniorityDaily = 100_000L, maritalAllowance = 500_000L,
            nonSubjectBenefits = 1_000_000L, hardship = true),
        MonthlyCopy.SourceRow(2, 20, "علی رضایی", 31, 6_000_000L, 0L),
        MonthlyCopy.SourceRow(3, null, "حسن قدیمی", 30, 5_000_000L, 0L)
    )

    @Test fun copiesEverythingByDefaultAndKeepsValuesEditable() {
        val plan = MonthlyCopy.plan(
            source, workshopId = 10,
            workshopEmployees = mapOf(1L to "زهرا محمدی", 4L to "کارمند جدید"),
            options = MonthlyCopy.Options()
        )
        assertEquals(1, plan.copied)
        assertEquals(1, plan.added)
        assertEquals(2, plan.skipped.size)
        assertEquals(listOf("علی رضایی", "حسن قدیمی"), plan.skipped)
        val first = plan.rows.first { it.employeeId == 1L }
        assertEquals(30, first.days)
        assertEquals(5_541_850L, first.dailyWage)
        assertEquals(100_000L, first.seniorityDaily)
        assertEquals(500_000L, first.maritalAllowance)
        assertEquals(1_000_000L, first.nonSubjectBenefits)
        assertTrue(first.hardship)
        assertTrue(first.completed)
        val newHire = plan.rows.first { it.employeeId == 4L }
        assertEquals(0, newHire.days)
        assertEquals(0L, newHire.dailyWage)
        assertFalse(newHire.completed)
    }

    @Test fun unselectedGroupsAreNotTransferred() {
        val plan = MonthlyCopy.plan(
            source, workshopId = 10,
            workshopEmployees = mapOf(1L to "زهرا محمدی"),
            options = MonthlyCopy.Options(days = false, wages = false, allowances = false,
                addNewEmployees = false)
        )
        assertEquals(1, plan.copied)
        assertEquals(0, plan.added)
        val row = plan.rows.first()
        assertEquals(0, row.days)
        assertEquals(0L, row.dailyWage)
        assertEquals(0L, row.benefits)
        assertEquals(0L, row.seniorityDaily)
        assertEquals(0L, row.maritalAllowance)
        assertEquals(0L, row.nonSubjectBenefits)
        assertFalse(row.hardship)
        assertFalse(row.completed)
    }

    @Test fun keepsOnlyDaysWhenWagesAreNotSelected() {
        val plan = MonthlyCopy.plan(
            source, workshopId = 10,
            workshopEmployees = mapOf(1L to "زهرا محمدی"),
            options = MonthlyCopy.Options(days = true, wages = false, allowances = false,
                addNewEmployees = false)
        )
        val row = plan.rows.first()
        assertEquals(30, row.days)
        assertEquals(0L, row.dailyWage)
        assertEquals(0L, row.benefits)
        assertTrue(row.completed)
    }

    @Test fun nextPeriodRollsOverTheYear() {
        assertEquals(1404 to 6, MonthlyCopy.nextPeriod(1404, 5))
        assertEquals(1405 to 1, MonthlyCopy.nextPeriod(1404, 12))
        assertThrows(IllegalArgumentException::class.java) { MonthlyCopy.nextPeriod(1404, 13) }
    }
}
