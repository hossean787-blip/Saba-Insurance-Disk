package ir.saba.insurancedisk

import org.junit.Assert.*
import org.junit.Test

class WorkshopExcelTest {
    private val headers = listOf(
        "کد کارگاه", "ردیف پیمان", "نام کارگاه", "نام کارفرما", "آدرس کارگاه", "نرخ حق بیمه (%)"
    )

    private fun workbook(rows: List<List<String>>): ByteArray =
        XlsxWriter.write(listOf(
            XlsxWriter.Sheet("کارگاه‌ها", rows.map { row ->
                row.map { XlsxWriter.Cell.Text(it) }
            })
        ))

    @Test fun templateContainsRequiredColumnsAndGuideSheet() {
        val bytes = WorkshopExcel.template()
        assertEquals(headers, Xlsx.read(bytes).first())
        assertTrue(bytes.isNotEmpty())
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
        assertTrue(report.issues.single().contains("ردیف ۳"))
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
}
