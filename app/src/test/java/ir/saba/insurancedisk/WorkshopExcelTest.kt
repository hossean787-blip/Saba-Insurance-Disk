package ir.saba.insurancedisk

import android.database.sqlite.SQLiteDatabase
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
class WorkshopExcelTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private var store: MainActivity.Store? = null

    private val headers = listOf(
        "کد کارگاه", "ردیف پیمان", "نام کارگاه", "نام کارفرما", "آدرس کارگاه", "نرخ حق بیمه (%)"
    )

    @Before fun cleanBefore() {
        context.deleteDatabase("insurance.db")
    }

    @After fun cleanAfter() {
        store?.close()
        store = null
        context.deleteDatabase("insurance.db")
    }

    private fun workbook(rows: List<List<String>>): ByteArray =
        XlsxWriter.write(listOf(
            XlsxWriter.Sheet("کارگاه‌ها", rows.map { row ->
                row.map { XlsxWriter.Cell.Text(it) }
            })
        ))

    @Test fun templateContainsRequiredColumns() {
        val bytes = WorkshopExcel.template()
        assertEquals(headers, Xlsx.read(bytes).first())
        assertTrue(bytes.isNotEmpty())
    }


    @Test fun findsWorkshopHeadersWhenGuideSheetIsFirst() {
        val bytes = XlsxWriter.write(listOf(
            XlsxWriter.Sheet("راهنما", listOf(listOf(XlsxWriter.Cell.Text("راهنمای ورود")))),
            XlsxWriter.Sheet("کارگاه‌ها", listOf(
                headers.map { XlsxWriter.Cell.Text(it) },
                listOf("900429388", "057", "تراز پیمایش طرح", "علیرضا همتی هزاره", "اراک کوی رضوی", "")
                    .map { XlsxWriter.Cell.Text(it) }
            ))
        ))
        val report = WorkshopExcel.parse(bytes)
        assertEquals(1, report.rows.size)
        assertEquals("900429388", report.rows.single().code)
        assertEquals("057", report.rows.single().contractRow)
    }

    @Test fun parsesPersianDigitsAndOptionalFields() {
        val report = WorkshopExcel.parse(workbook(listOf(
            headers,
            listOf("۱۲۳۴۵۶", "", "کارگاه مرکزی", "شرکت نمونه", "اراک، خیابان اصلی", "")
        )))
        assertEquals(1, report.rows.size)
        assertTrue(report.issues.isEmpty())
        val row = report.rows.single()
        assertEquals("123456", row.code)
        assertEquals("000", row.contractRow)
        assertEquals(0.0, row.insuranceRate, 0.0)
    }

    @Test fun reportsInvalidRowsWithoutDiscardingValidRows() {
        val report = WorkshopExcel.parse(workbook(listOf(
            headers,
            listOf("123456", "1", "کارگاه معتبر", "شرکت نمونه", "اراک", "۲۵"),
            listOf("", "1", "", "", "", "101")
        )))
        assertEquals(1, report.rows.size)
        assertEquals(1, report.issues.size)
        assertTrue(report.issues.single().contains("ردیف 3"))
    }

    @Test fun rejectsMissingRequiredHeaders() {
        val error = runCatching {
            WorkshopExcel.parse(workbook(listOf(
                listOf("کد کارگاه", "نام کارگاه"),
                listOf("123", "نمونه")
            )))
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message!!.contains("ستون‌های الزامی"))
    }

    @Test fun importCreatesEmployerAutomaticallyAndSkipsDuplicates() {
        store = MainActivity.Store(context)
        val db = store!!.writableDatabase
        val rows = listOf(
            WorkshopExcel.WorkshopRow(2, "123456", "001", "کارگاه اول", "شرکت نمونه", "اراک", 25.0),
            WorkshopExcel.WorkshopRow(3, "123456", "1", "کارگاه تکراری", "شرکت نمونه", "اراک", 25.0)
        )
        val report = WorkshopExcel.apply(db, rows)

        assertEquals(1, report.inserted)
        assertEquals(1, report.duplicates)
        assertEquals(1, count(db, "workshops"))
        assertEquals(1, count(db, "employers"))
        val linked = db.rawQuery(
            """SELECT COUNT(*) FROM workshops w JOIN employers e ON e.id=w.employer_id
               WHERE e.name='شرکت نمونه' AND w.employer='شرکت نمونه'""", null
        ).use { it.moveToFirst(); it.getInt(0) }
        assertEquals(1, linked)
    }

    private fun count(db: SQLiteDatabase, table: String): Int =
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use {
            it.moveToFirst()
            it.getInt(0)
        }
}
