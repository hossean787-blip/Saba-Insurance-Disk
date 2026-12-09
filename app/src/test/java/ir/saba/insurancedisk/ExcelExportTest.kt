package ir.saba.insurancedisk

import android.content.ContentValues
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExcelExportTest {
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
        val employeeId = db.insertOrThrow("employees", null, ContentValues().apply {
            put("workshop_id", workshopId)
            put("name", "زهرا محمدی")
            put("first_name", "زهرا")
            put("last_name", "محمدی")
            put("national_id", "0499370899")
            put("insurance_no", "0001234567")
            put("personnel_no", "000001")
            put("gender", "زن")
        })
        db.insertOrThrow("insurance_list_items", null, ContentValues().apply {
            put("list_id", listId)
            put("employee_id", employeeId)
            put("days", 30)
            put("daily_wage", 5_541_850L)
            put("benefits", 0L)
            put("seniority_daily", 0L)
            put("marital_allowance", 0L)
            put("non_subject_benefits", 0L)
            put("work_detail_completed", 1)
        })
    }

    @After fun tearDown() {
        store.close()
        RuntimeEnvironment.getApplication().deleteDatabase("insurance.db")
    }

    @Test fun writesAndReadsBackAWorkbookWithPersianTextAndNumbers() {
        val bytes = XlsxWriter.write(
            listOf(
                XlsxWriter.Sheet(
                    "لیست",
                    listOf(
                        listOf(
                            XlsxWriter.Cell.Text("نام کارگاه"),
                            XlsxWriter.Cell.Text("کارگاه «آفتاب» & شرکا")
                        ),
                        listOf(
                            XlsxWriter.Cell.Number(1_234_567L),
                            XlsxWriter.Cell.Empty,
                            XlsxWriter.Cell.Number(30L)
                        )
                    )
                )
            )
        )
        val rows = Xlsx.read(bytes)

        assertEquals("نام کارگاه", rows[0][0])
        assertEquals("کارگاه «آفتاب» & شرکا", rows[0][1])
        assertEquals("1234567", rows[1][0])
        assertEquals("", rows[1][1])
        assertEquals("30", rows[1][2])
        assertTrue(bytes.size > 500)
    }

    @Test fun exportsTheMonthlyListWithTotalsAndSummary() {
        val result = ExcelExport.monthlyList(db, listId)

        assertEquals("Sura-List-1404-05-01.xlsx", result.fileName)
        assertEquals(1, result.people)

        val rows = Xlsx.read(result.bytes)
        val headings = rows.firstOrNull { it.contains("جمع مشمول") }
        assertNotNull("ردیف عنوان ستون‌ها پیدا نشد", headings)
        assertEquals("شماره بیمه", headings!![1])
        assertEquals("مزایای مشمول غیرمستمر", headings[10])
        assertEquals("جمع مشمول", headings[12])

        val person = rows.firstOrNull { it.getOrNull(1) == "0001234567" }
        assertNotNull("ردیف بیمه‌شده پیدا نشد", person)
        assertEquals("30", person!![5])
        assertEquals("5541850", person[6])
        assertEquals("166255500", person[12])
        assertEquals("166255500", person[13])

        val totals = rows.firstOrNull { it.firstOrNull() == "جمع کل" }
        assertNotNull("ردیف جمع کل پیدا نشد", totals)
        assertEquals("1 نفر", totals!![1])
        assertEquals("166255500", totals[12])
    }

    @Test fun exportsAnEmptyListWithoutCrashing() {
        db.delete("insurance_list_items", "list_id=?", arrayOf(listId.toString()))

        val result = ExcelExport.monthlyList(db, listId)
        val rows = Xlsx.read(result.bytes)

        assertEquals(0, result.people)
        assertTrue(rows.any { it.firstOrNull() == "جمع کل" && it.getOrNull(1) == "0 نفر" })
        assertTrue(!TaminDiskExport.inspect(db, listId).ready)
    }
}
