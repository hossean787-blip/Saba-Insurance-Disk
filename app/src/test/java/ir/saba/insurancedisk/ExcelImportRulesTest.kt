package ir.saba.insurancedisk

import org.junit.Assert.*
import org.junit.Test

class ExcelImportRulesTest {
    private val headers = listOf(
        "کد ملی", "شماره بیمه", "نام", "نام خانوادگی", "روزهای کارکرد", "دستمزد روزانه"
    )

    private val sheet = listOf(
        listOf("گزارش کارکرد ماهانه کارگاه نمونه"),
        headers,
        listOf("0499370899", "123456", "زهرا", "محمدی", "30", "5541850"),
        listOf("0013542419", "654321", "علی", "رضایی", "30", "6000000"),
        listOf("", "", "", "", "", "")
    )

    @Test fun detectsHeaderRowAndMapsColumnsAutomatically() {
        assertEquals(1, ExcelImportRules.headerRow(sheet))
        val mapping = ExcelImportRules.autoMap(headers)
        assertEquals(0, mapping[ImportField.NATIONAL_ID])
        assertEquals(1, mapping[ImportField.INSURANCE_NO])
        assertEquals(2, mapping[ImportField.FIRST_NAME])
        assertEquals(3, mapping[ImportField.LAST_NAME])
        assertEquals(4, mapping[ImportField.DAYS])
        assertEquals(5, mapping[ImportField.DAILY_WAGE])
        assertTrue(ExcelImportRules.missingRequired(mapping).isEmpty())
    }

    @Test fun normalizesPersianAndArabicFormsOfNames() {
        assertEquals("کدملی", ExcelImportRules.normalize("کد  ملی"))
        assertEquals(ExcelImportRules.normalize("پایه سنوات"), ExcelImportRules.normalize("پايه سنوات"))
        assertEquals("روزهایکارکرد", ExcelImportRules.normalize("روزهای  کارکرد "))
        assertEquals("1234", ExcelImportRules.normalize("۱۲۳۴"))
    }

    @Test fun refusesMappingWithoutRequiredColumns() {
        val mapping = ExcelImportRules.autoMap(listOf("نام", "نام خانوادگی", "مزایا"))
        val missing = ExcelImportRules.missingRequired(mapping).map { it.label }
        assertTrue(missing.contains("کد ملی"))
        assertTrue(missing.contains("روزهای کارکرد"))
        assertTrue(missing.contains("دستمزد روزانه"))
    }

    @Test fun parsesValidRowsAndReportsInvalidOnes() {
        val mapping = ExcelImportRules.autoMap(headers)
        val result = ExcelImportRules.parse(sheet, 1, mapping, year = 1404, month = 7)
        assertEquals(2, result.rows.size)
        assertTrue(result.issues.isEmpty())
        assertEquals(1, result.emptyRows)
        val first = result.rows.first()
        assertEquals("0499370899", first.nationalId)
        assertEquals("0000123456", first.insuranceNo)
        assertEquals(30, first.days)
        assertEquals(5_541_850L, first.dailyWage)
        assertEquals("زهرا محمدی", first.fullName)
        assertEquals(3, first.rowNumber)
    }

    @Test fun flagsInvalidIdentityDaysAndWages() {
        val bad = listOf(
            headers,
            listOf("123", "abc", "", "محمدی", "40", "0")
        )
        val result = ExcelImportRules.parse(bad, 0, ExcelImportRules.autoMap(headers), 1404, 7)
        assertTrue(result.rows.isEmpty())
        val titles = result.issues.map { it.title }
        assertTrue(titles.contains("کد ملی نامعتبر"))
        assertTrue(titles.contains("شماره بیمه نامعتبر"))
        assertTrue(titles.contains("اطلاعات ناقص"))
        assertTrue(titles.contains("روزهای کارکرد نامعتبر"))
        assertTrue(titles.contains("دستمزد صفر"))
        assertTrue(result.issues.all { it.fix.isNotBlank() })
    }

    @Test fun detectsDuplicateNationalIdsInsideTheFile() {
        val duplicated = listOf(
            headers,
            listOf("0499370899", "111111", "زهرا", "محمدی", "30", "5541850"),
            listOf("0499370899", "222222", "زهرا", "محمدی", "30", "5541850")
        )
        val result = ExcelImportRules.parse(duplicated, 0, ExcelImportRules.autoMap(headers), 1404, 7)
        assertEquals(1, result.rows.size)
        assertTrue(result.issues.any { it.title == "کد ملی تکراری" && it.rowNumber == 3 })
    }

    @Test fun acceptsEmptyOptionalMoneyColumns() {
        val mapping = ExcelImportRules.autoMap(headers)
        val result = ExcelImportRules.parse(sheet, 1, mapping, 1404, 7)
        assertTrue(result.rows.all { it.benefits == 0L && it.seniority == 0L && it.nonSubject == 0L })
    }
}
