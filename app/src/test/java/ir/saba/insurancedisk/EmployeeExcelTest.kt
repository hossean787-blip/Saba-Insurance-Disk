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
class EmployeeExcelTest {
    private lateinit var store: MainActivity.Store
    private lateinit var db: android.database.sqlite.SQLiteDatabase
    private var workshopId = 0L

    @Before fun setUp() {
        store = MainActivity.Store(RuntimeEnvironment.getApplication())
        db = store.writableDatabase
        workshopId = db.insertOrThrow("workshops", null, ContentValues().apply {
            put("name", "کارگاه نمونه")
            put("code", "0012345")
        })
    }

    @After fun tearDown() {
        store.close()
        RuntimeEnvironment.getApplication().deleteDatabase("insurance.db")
    }

    private fun workbookRow(
        nationalId: String = "0499370899",
        insuranceNo: String = "1234567",
        firstName: String = "زهرا"
    ): List<XlsxWriter.Cell> = listOf(
        "کد کارگاه" to "0012345", "نام کارگاه" to "کارگاه نمونه",
        "شماره پرسنلی" to "", "شماره بیمه" to insuranceNo,
        "نام" to firstName, "نام خانوادگی" to "محمدی", "نام پدر" to "حسن",
        "شماره شناسنامه" to "123", "کد ملی" to nationalId,
        "تاریخ تولد" to "1370/05/12", "شهر محل صدور" to "شیراز",
        "جنسیت" to "زن", "ملیت" to "ایرانی", "عنوان شغل" to "کارشناس",
        "کد شغل" to "123456", "تاریخ استخدام" to "1400/01/01",
        "تاریخ خاتمه" to "", "شماره حساب یا شبا" to "IR000000000000",
        "وضعیت" to "فعال"
    ).map { XlsxWriter.Cell.Text(it.second) }

    private fun sheet(vararg rows: List<XlsxWriter.Cell>): List<List<String>> =
        Xlsx.read(XlsxWriter.write(listOf(XlsxWriter.Sheet("کارکنان", rows.toList()))))

    private fun countEmployees() = db.rawQuery(
        "SELECT COUNT(*) FROM employees", null
    ).use { it.moveToFirst(); it.getInt(0) }

    @Test fun importsEmployeeAndExportCanBeReadBack() {
        val headers = listOf(
            "کد کارگاه","نام کارگاه","شماره پرسنلی","شماره بیمه","نام","نام خانوادگی",
            "نام پدر","شماره شناسنامه","کد ملی","تاریخ تولد","شهر محل صدور","جنسیت",
            "ملیت","عنوان شغل","کد شغل","تاریخ استخدام","تاریخ خاتمه","شماره حساب یا شبا","وضعیت"
        ).map { XlsxWriter.Cell.Text(it) }
        val report = EmployeeExcel.import(db, sheet(
            listOf(XlsxWriter.Cell.Text("فهرست کارکنان سورا")),
            headers,
            workbookRow()
        ))
        assertEquals(1, report.inserted)
        assertEquals(0, report.skipped)
        assertEquals(1, countEmployees())

        val exported = Xlsx.read(EmployeeExcel.export(db))
        assertEquals("کد کارگاه", exported[1][0])
        assertEquals("0012345", exported[2][0])
        assertEquals("0499370899", exported[2][8])
        assertEquals("فعال", exported[2][18])
    }

    @Test fun skipsDuplicatesWithoutOverwritingExistingEmployee() {
        val headers = listOf(
            "کد کارگاه","نام کارگاه","شماره پرسنلی","شماره بیمه","نام","نام خانوادگی",
            "نام پدر","شماره شناسنامه","کد ملی","تاریخ تولد","شهر محل صدور","جنسیت",
            "ملیت","عنوان شغل","کد شغل","تاریخ استخدام","تاریخ خاتمه","شماره حساب یا شبا","وضعیت"
        ).map { XlsxWriter.Cell.Text(it) }
        val rows = sheet(listOf(XlsxWriter.Cell.Text("فهرست")), headers, workbookRow())
        EmployeeExcel.import(db, rows)
        val duplicate = sheet(
            listOf(XlsxWriter.Cell.Text("فهرست")),
            listOf(
                "کد کارگاه","نام کارگاه","شماره پرسنلی","شماره بیمه","نام","نام خانوادگی",
                "نام پدر","شماره شناسنامه","کد ملی","تاریخ تولد","شهر محل صدور","جنسیت",
                "ملیت","عنوان شغل","کد شغل","تاریخ استخدام","تاریخ خاتمه","شماره حساب یا شبا","وضعیت"
            ).map { XlsxWriter.Cell.Text(it) },
            workbookRow(firstName = "نام جدید")
        )
        val report = EmployeeExcel.import(db, duplicate)
        assertEquals(0, report.inserted)
        assertEquals(1, report.skipped)
        val savedName = db.rawQuery(
            "SELECT first_name FROM employees WHERE national_id='0499370899'", null
        ).use { it.moveToFirst(); it.getString(0) }
        assertEquals("زهرا", savedName)
        assertEquals(1, countEmployees())
    }

    @Test fun rollsBackAllRowsWhenAnyRowIsInvalid() {
        val headers = listOf(
            "کد کارگاه","نام کارگاه","شماره پرسنلی","شماره بیمه","نام","نام خانوادگی",
            "نام پدر","شماره شناسنامه","کد ملی","تاریخ تولد","شهر محل صدور","جنسیت",
            "ملیت","عنوان شغل","کد شغل","تاریخ استخدام","تاریخ خاتمه","شماره حساب یا شبا","وضعیت"
        ).map { XlsxWriter.Cell.Text(it) }
        val invalid = workbookRow(nationalId = "1111111111", insuranceNo = "7654321")
        try {
            EmployeeExcel.import(db, sheet(headers, workbookRow(), invalid))
            fail("Invalid national ID must reject the entire import")
        } catch (_: IllegalArgumentException) {
            assertEquals(0, countEmployees())
        }
    }
}
