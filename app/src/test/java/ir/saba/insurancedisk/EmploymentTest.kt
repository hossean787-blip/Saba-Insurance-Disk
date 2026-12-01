package ir.saba.insurancedisk

import android.content.ContentValues
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EmploymentTest {
    @Test fun employmentDatesAreOptionalButOrdered() {
        assertTrue(EmployeeRules.validEmploymentRange("", ""))
        assertTrue(EmployeeRules.validEmploymentRange("1400/01/01", ""))
        assertTrue(EmployeeRules.validEmploymentRange("1400/01/01", "1403/12/29"))
        assertTrue(EmployeeRules.validEmploymentRange("۱۴۰۰/۰۱/۰۱", "۱۴۰۳/۱۲/۲۹"))
        assertFalse(EmployeeRules.validEmploymentRange("1403/01/01", "1400/01/01"))
        assertFalse(EmployeeRules.validEmploymentRange("1400/13/01", ""))
        assertFalse(EmployeeRules.validEmploymentRange("", "1400/01/32"))
    }

    private lateinit var store: MainActivity.Store
    private lateinit var db: android.database.sqlite.SQLiteDatabase
    private var workshopId = 0L
    private var listId = 0L

    @Before fun setUp() {
        store = MainActivity.Store(RuntimeEnvironment.getApplication())
        db = store.writableDatabase
        workshopId = db.insertOrThrow("workshops", null, ContentValues().apply {
            put("name", "کارگاه نمونه")
            put("code", "1234567")
        })
        listId = db.insertOrThrow("insurance_lists", null, ContentValues().apply {
            put("workshop_id", workshopId)
            put("year", 1404)
            put("month", 5)
            put("list_number", 1)
            put("insured_rate_bps", 700)
            put("employer_rate_bps", 2000)
            put("unemployment_rate_bps", 300)
        })
    }

    @After fun tearDown() {
        store.close()
        RuntimeEnvironment.getApplication().deleteDatabase("insurance.db")
    }

    private fun employee(name: String, insuranceNo: String, active: Int): Long =
        db.insertOrThrow("employees", null, ContentValues().apply {
            put("workshop_id", workshopId)
            put("name", name)
            put("first_name", name.substringBefore(' '))
            put("last_name", name.substringAfter(' ', ""))
            put("national_id", "0499370899")
            put("insurance_no", insuranceNo)
            put("personnel_no", insuranceNo.takeLast(3))
            put("gender", "زن")
            put("hire_date", "1400/01/01")
            put("end_date", if (active == 1) "" else "1404/04/31")
            put("active", active)
        })

    private fun item(employeeId: Long) {
        db.insertOrThrow("insurance_list_items", null, ContentValues().apply {
            put("list_id", listId)
            put("employee_id", employeeId)
            put("days", 30)
            put("daily_wage", 5_541_850L)
            put("work_detail_completed", 1)
        })
    }

    @Test fun schemaVersionTwelveHasEmploymentColumns() {
        val columns = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info(employees)", null).use { c ->
            val name = c.getColumnIndex("name")
            while (c.moveToNext()) columns.add(c.getString(name))
        }
        assertTrue(columns.containsAll(
            listOf("hire_date", "end_date", "bank_account", "active")
        ))
        assertEquals(12, MainActivity.Store.VERSION)
    }

    @Test fun copyLeavesInactiveEmployeesOutAndKeepsTheirHistory() {
        val active = employee("زهرا محمدی", "0001234567", 1)
        val inactive = employee("علی رضایی", "0009876543", 0)
        item(active)
        item(inactive)

        val report = MonthlyCopy.copy(db, listId, MonthlyCopy.Options())

        assertEquals(1, report.plan.copied)
        assertEquals(0, report.plan.added)
        assertEquals(listOf("علی رضایی"), report.plan.skipped)
        assertEquals(1, db.rawQuery(
            "SELECT COUNT(*) FROM insurance_list_items WHERE list_id=?",
            arrayOf(report.newListId.toString())
        ).use { it.moveToFirst(); it.getInt(0) })
        // The previous month keeps both employees untouched.
        assertEquals(2, db.rawQuery(
            "SELECT COUNT(*) FROM insurance_list_items WHERE list_id=?",
            arrayOf(listId.toString())
        ).use { it.moveToFirst(); it.getInt(0) })
        assertTrue(report.notes.any { it.contains("غیرفعال") })
    }

    @Test fun copyOfAListWithOnlyInactiveEmployeesCreatesAnEmptyList() {
        val inactive = employee("علی رضایی", "0009876543", 0)
        item(inactive)

        val report = MonthlyCopy.copy(db, listId, MonthlyCopy.Options())

        assertEquals(0, report.plan.copied)
        assertEquals(0, db.rawQuery(
            "SELECT COUNT(*) FROM insurance_list_items WHERE list_id=?",
            arrayOf(report.newListId.toString())
        ).use { it.moveToFirst(); it.getInt(0) })
        assertTrue(report.notes.any { it.contains("لیست جدید خالی") })
    }
}
