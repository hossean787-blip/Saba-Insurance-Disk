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

/** The pre-flight screen must report every blocking problem of a list at once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ListCheckTest {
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
            put("employer", "شرکت نمونه")
            put("address", "تهران")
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

    private fun employee(
        firstName: String,
        lastName: String,
        nationalId: String,
        insuranceNo: String,
        gender: String = "زن"
    ): Long = db.insertOrThrow("employees", null, ContentValues().apply {
        put("workshop_id", workshopId)
        put("name", "$firstName $lastName")
        put("first_name", firstName)
        put("last_name", lastName)
        put("national_id", nationalId)
        put("insurance_no", insuranceNo)
        put("personnel_no", "00000${insuranceNo.takeLast(2)}")
        put("gender", gender)
    })

    private fun item(employeeId: Long, days: Int = 30, wage: Long = 5_541_850L) {
        db.insertOrThrow("insurance_list_items", null, ContentValues().apply {
            put("list_id", listId)
            put("employee_id", employeeId)
            put("days", days)
            put("daily_wage", wage)
            put("benefits", 0L)
            put("seniority_daily", 0L)
            put("marital_allowance", 0L)
            put("non_subject_benefits", 0L)
            put("work_detail_completed", 1)
        })
    }

    @Test fun reportsEveryRowProblemInOneRun() {
        val first = employee("زهرا", "محمدی", "0499370899", "0001234567")
        val second = employee("علی", "رضایی", "1234567890", "0009876543", gender = "")
        val third = employee("سمیه", "کریمی", "0013542419", "0001234567")
        item(first, days = 30)
        item(second, days = 31)
        item(third, days = 31)

        val report = TaminDiskExport.inspect(db, listId)
        val messages = report.blockers.map { it.message }

        assertFalse(report.ready)
        assertEquals(3, report.people)
        assertEquals(3, report.lines.size)
        assertTrue(
            "کد ملی نامعتبر باید گزارش شود: $messages",
            messages.any { it.contains("کد ملی") && it.contains("علی") }
        )
        assertTrue(
            "جنسیت خالی باید گزارش شود: $messages",
            messages.any { it.contains("جنسیت") && it.contains("علی") }
        )
        assertTrue(
            "شماره بیمه تکراری باید گزارش شود: $messages",
            messages.any { it.contains("تکراری") && it.contains("شماره بیمه") }
        )
        // All problems are reported, not only the first one.
        assertTrue(messages.size >= 3)
        val secondLine = report.lines.first { it.name.contains("علی") }
        assertTrue("دو خطای مستقل همین ردیف باید ثبت شود", secondLine.blockers >= 2)
    }

    @Test fun reportsDuplicateNationalIdForBothRows() {
        val first = employee("زهرا", "محمدی", "0499370899", "0001234567")
        val second = employee("سمیه", "کریمی", "0499370899", "0009876543")
        item(first)
        item(second)

        val report = TaminDiskExport.inspect(db, listId)
        val duplicates = report.blockers.filter { it.message.contains("کد ملی") && it.message.contains("تکراری") }

        assertFalse(report.ready)
        assertEquals(2, duplicates.size)
    }

    @Test fun acceptsAValidListAndComputesTotals() {
        val first = employee("زهرا", "محمدی", "0499370899", "0001234567")
        val second = employee("علی", "رضایی", "0013542419", "0009876543", "مرد")
        item(first, days = 30)
        item(second, days = 31)

        val report = TaminDiskExport.inspect(db, listId)

        assertTrue("خطاهای ناخواسته: ${report.blockers.map { it.message }}", report.ready)
        assertEquals(2, report.people)
        assertEquals(61L, report.totalDays)
        assertTrue(report.totalSubject > 0L)
        assertTrue(report.totalInsured > 0L)
        assertTrue(report.totalPayable > 0L)
        assertTrue(report.lines.all { it.blockers == 0 })
        assertEquals("1404/05", report.period)
    }

    @Test fun blocksDaysAboveTheMonthLength() {
        val person = employee("زهرا", "محمدی", "0499370899", "0001234567")
        item(person, days = 31)
        db.execSQL("UPDATE insurance_lists SET month=7 WHERE id=$listId")

        val report = TaminDiskExport.inspect(db, listId)

        assertFalse(report.ready)
        assertTrue(report.blockers.any { it.message.contains("حداکثر 30 روز") })
    }

    @Test fun blocksAnUnknownYearRule() {
        db.execSQL("UPDATE insurance_lists SET year=1403 WHERE id=$listId")
        val person = employee("زهرا", "محمدی", "0499370899", "0001234567")
        item(person)

        val report = TaminDiskExport.inspect(db, listId)

        assertFalse(report.ready)
        assertTrue(report.blockers.any { it.message.contains("قواعد دستمزد سال 1403") })
    }
}
