package ir.saba.insurancedisk

import android.content.ContentValues
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PersistenceTest {
    private lateinit var store: MainActivity.Store
    private lateinit var db: android.database.sqlite.SQLiteDatabase
    private var workshopId = 0L
    private var employeeId = 0L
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
        employeeId = db.insertOrThrow("employees", null, ContentValues().apply {
            put("workshop_id", workshopId)
            put("name", "زهرا محمدی")
            put("first_name", "زهرا")
            put("last_name", "محمدی")
            put("national_id", "0499370899")
            put("insurance_no", "0001234567")
            put("personnel_no", "000001")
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
        db.insertOrThrow("insurance_list_items", null, ContentValues().apply {
            put("list_id", listId)
            put("employee_id", employeeId)
            put("days", 30)
            put("daily_wage", 5_541_850L)
            put("benefits", 1_000_000L)
            put("seniority_daily", 100_000L)
            put("marital_allowance", 500_000L)
            put("non_subject_benefits", 2_000_000L)
            put("work_detail_completed", 1)
        })
    }

    @After fun tearDown() {
        store.close()
        RuntimeEnvironment.getApplication().deleteDatabase("insurance.db")
    }

    private fun count(table: String): Int =
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { it.moveToFirst(); it.getInt(0) }

    @Test fun copiesListIntoNextMonthWithoutTouchingTheSource() {
        val report = MonthlyCopy.copy(db, listId, MonthlyCopy.Options())
        assertEquals(1404, report.year)
        assertEquals(6, report.month)
        assertEquals(1, report.plan.copied)
        assertEquals(2, count("insurance_lists"))

        val source = db.rawQuery(
            "SELECT days,daily_wage,benefits FROM insurance_list_items WHERE list_id=?",
            arrayOf(listId.toString())
        ).use { it.moveToFirst(); Triple(it.getInt(0), it.getLong(1), it.getLong(2)) }
        assertEquals(Triple(30, 5_541_850L, 1_000_000L), source)

        db.rawQuery(
            """SELECT days,daily_wage,benefits,seniority_daily,marital_allowance,
                      non_subject_benefits,work_detail_completed
               FROM insurance_list_items WHERE list_id=?""",
            arrayOf(report.newListId.toString())
        ).use {
            assertTrue(it.moveToFirst())
            assertEquals(30, it.getInt(0))
            assertEquals(5_541_850L, it.getLong(1))
            assertEquals(1_000_000L, it.getLong(2))
            assertEquals(100_000L, it.getLong(3))
            // حق تأهل ماهانه در ماه مقصد (۳۱ روزه) نسبت به ۳۰ روز کارکرد بازمحاسبه می‌شود.
            assertEquals(4_838_710L, it.getLong(4))
            assertEquals(2_000_000L, it.getLong(5))
            assertEquals(1, it.getInt(6))
        }

        db.rawQuery(
            "SELECT year,month,workshop_id,insured_rate_bps FROM insurance_lists WHERE id=?",
            arrayOf(report.newListId.toString())
        ).use {
            assertTrue(it.moveToFirst())
            assertEquals(1404, it.getInt(0))
            assertEquals(6, it.getInt(1))
            assertEquals(workshopId, it.getLong(2))
            assertEquals(700, it.getInt(3))
        }
    }

    @Test fun refusesToCreateADuplicatePeriod() {
        MonthlyCopy.copy(db, listId, MonthlyCopy.Options())
        val error = assertThrows(IllegalArgumentException::class.java) {
            MonthlyCopy.copy(db, listId, MonthlyCopy.Options())
        }
        assertTrue(error.message.orEmpty().contains("از قبل لیست وجود دارد"))
        assertEquals(2, count("insurance_lists"))
    }

    @Test fun copiesOnlySelectedGroups() {
        val report = MonthlyCopy.copy(
            db, listId,
            MonthlyCopy.Options(days = true, wages = false, allowances = false)
        )
        db.rawQuery(
            "SELECT days,daily_wage,benefits,seniority_daily FROM insurance_list_items WHERE list_id=?",
            arrayOf(report.newListId.toString())
        ).use {
            assertTrue(it.moveToFirst())
            assertEquals(30, it.getInt(0))
            assertEquals(0L, it.getLong(1))
            assertEquals(0L, it.getLong(2))
            assertEquals(0L, it.getLong(3))
        }
    }

    @Test fun importsExcelRowsAndThenUpdatesTheSameEmployee() {
        val row = ImportRow(
            rowNumber = 2, nationalId = "0499370899", insuranceNo = "0001234567",
            firstName = "زهرا", lastName = "محمدی", fatherName = "حسن",
            personnelNo = "", birthDate = "1370/05/12", gender = "زن",
            jobTitle = "کارشناس", jobCode = "123456",
            days = 31, dailyWage = 6_000_000L, benefits = 500_000L,
            seniority = 0L, marital = 0L, nonSubject = 0L
        )
        val first = ExcelImporter.apply(db, listId, listOf(row))
        assertEquals(0, first.created)
        assertEquals(1, first.updated)
        assertEquals(1, first.items)
        assertEquals(1, count("employees"))
        assertEquals(500_000L, db.rawQuery(
            "SELECT benefits FROM insurance_list_items WHERE list_id=? AND employee_id=?",
            arrayOf(listId.toString(), employeeId.toString())
        ).use { it.moveToFirst(); it.getLong(0) })

        val second = ExcelImporter.apply(db, listId, listOf(row.copy(days = 30)))
        assertEquals(0, second.created)
        assertEquals(1, count("employees"))
        assertEquals(1, db.rawQuery(
            "SELECT COUNT(*) FROM insurance_list_items WHERE list_id=?",
            arrayOf(listId.toString())
        ).use { it.moveToFirst(); it.getInt(0) })
        assertEquals(30, db.rawQuery(
            "SELECT days FROM insurance_list_items WHERE list_id=? AND employee_id=?",
            arrayOf(listId.toString(), employeeId.toString())
        ).use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun importCreatesMissingEmployeesAndFillsEmptyFieldsOnly() {
        db.execSQL("UPDATE employees SET father_name='', gender=''")
        val row = ImportRow(
            rowNumber = 2, nationalId = "0499370899", insuranceNo = "0001234567",
            firstName = "زهرا", lastName = "محمدی", fatherName = "حسن",
            personnelNo = "", birthDate = "", gender = "زن",
            jobTitle = "", jobCode = "",
            days = 30, dailyWage = 5_541_850L, benefits = 0L,
            seniority = 0L, marital = 0L, nonSubject = 0L
        )
        val report = ExcelImporter.apply(
            db, listId,
            listOf(row, row.copy(nationalId = "0013542419", lastName = "رضایی"))
        )
        assertEquals(1, report.created)
        assertEquals(1, report.updated)
        assertEquals(2, count("employees"))
        db.rawQuery(
            "SELECT first_name,last_name,father_name,gender FROM employees WHERE national_id='0499370899'",
            null
        ).use {
            assertTrue(it.moveToFirst())
            assertEquals("زهرا", it.getString(0))
            assertEquals("محمدی", it.getString(1))
            assertEquals("حسن", it.getString(2))
            assertEquals("زن", it.getString(3))
        }
    }

    @Test fun importRollsBackWhenAListDoesNotExist() {
        val row = ImportRow(
            rowNumber = 2, nationalId = "0013542419", insuranceNo = "0009876543",
            firstName = "علی", lastName = "رضایی", fatherName = "",
            personnelNo = "", birthDate = "", gender = "مرد",
            jobTitle = "", jobCode = "",
            days = 30, dailyWage = 5_541_850L, benefits = 0L,
            seniority = 0L, marital = 0L, nonSubject = 0L
        )
        val before = count("employees")
        assertThrows(IllegalArgumentException::class.java) {
            ExcelImporter.apply(db, 999_999L, listOf(row))
        }
        assertEquals(before, count("employees"))
    }
}
