package ir.saba.insurancedisk

import org.junit.Assert.*
import org.junit.Test

class TaminDiskTest {
    private val person = DiskPerson(
        insuranceNo = "0123456789",
        firstName = "زهرا",
        lastName = "محمدی",
        fatherName = "حسن",
        certNo = "1234",
        issuePlace = "تهران",
        birthDate = "1370/05/12",
        gender = "زن",
        nationality = "ایرانی",
        jobTitle = "کارشناس",
        jobCode = "123456",
        nationalId = "0499370899",
        startDate = "", endDate = "",
        days = 30, dailyWage = 5_541_850L, monthlyWage = 166_255_500L,
        monthlyBenefits = 2_000_000L, subjectTotal = 168_255_500L,
        totalPay = 170_000_000L, insuredShare = 11_777_885L,
        seniorityTotal = 0L, spouseAllowance = 0L
    )

    private val summary = DiskSummary(
        workshopCode = "1234567", workshopName = "کارگاه نمونه",
        employer = "شرکت <آزمون>", address = "تهران & کرج",
        year = 1404, month = 5, listNo = "03",
        description = "لیست ماهانه 1404/05", contractRow = "12",
        ratePercent = 30, hardshipRate = 0, people = 1,
        totalDays = 30, totalDailyWage = 5_541_850L,
        totalMonthlyWage = 166_255_500L, totalBenefits = 2_000_000L,
        totalSubject = 168_255_500L, totalAll = 170_000_000L,
        totalInsured = 11_777_885L, totalEmployer = 33_651_100L,
        totalUnemployment = 5_047_665L, totalSeniority = 0L, totalSpouse = 0L
    )

    @Test fun officialLayoutHasExpectedFieldCountAndNames() {
        assertEquals(25, TaminDisk.workshopFields.size)
        assertEquals(29, TaminDisk.insuredFields.size)
        assertEquals(
            listOf("DSK_ID", "DSK_NAME", "DSK_FARM", "DSK_ADRS", "DSK_KIND", "DSK_YY",
                "DSK_MM", "DSK_LISTNO", "DSK_DISC", "DSK_NUM", "DSK_TDD", "DSK_TROOZ",
                "DSK_TMAH", "DSK_TMAZ", "DSK_TMASH", "DSK_TTOTL", "DSK_TBIME",
                "DSK_TKOSO", "DSK_BIC", "DSK_RATE", "DSK_PRATE", "DSK_BIMH",
                "MON_PYM", "DSK_INC", "DSK_SPOUS"),
            TaminDisk.workshopFields.map { it.name }
        )
        assertEquals(
            listOf("DSW_ID", "DSW_YY", "DSW_MM", "DSW_LISTNO", "DSW_ID1", "DSW_FNAME",
                "DSW_LNAME", "DSW_DNAME", "DSW_IDNO", "DSW_IDPLC", "DSW_IDATE",
                "DSW_BDATE", "DSW_SEX", "DSW_NAT", "DSW_OCP", "DSW_SDATE", "DSW_EDATE",
                "DSW_DD", "DSW_ROOZ", "DSW_MAH", "DSW_MAZ", "DSW_MASH", "DSW_TOTL",
                "DSW_BIME", "DSW_PRATE", "DSW_JOB", "PER_NATCOD", "DSW_INC", "DSW_SPOUSE"),
            TaminDisk.insuredFields.map { it.name }
        )
        TaminDisk.workshopFields.forEach { assertTrue(it.name.length <= 10) }
        TaminDisk.insuredFields.forEach { assertTrue(it.name.length <= 10) }
    }

    @Test fun workshopRecordCarriesTotalsInOfficialOrder() {
        val table = TaminDisk.workshopTable(summary)
        assertEquals(1, table.records.size)
        val row = table.records.first()
        assertEquals("1234567", row[0])
        assertEquals("0", row[4])
        assertEquals("04", row[5])
        assertEquals("05", row[6])
        assertEquals("03", row[7])
        assertEquals("1", row[9])
        assertEquals("30", row[10])
        assertEquals("5541850", row[11])
        assertEquals("166255500", row[12])
        assertEquals("2000000", row[13])
        assertEquals("168255500", row[14])
        assertEquals("170000000", row[15])
        assertEquals("11777885", row[16])
        assertEquals("33651100", row[17])
        assertEquals("5047665", row[18])
        assertEquals("30", row[19])
        assertEquals("12", row[22])
    }

    @Test fun insuredRecordUsesSummaryPeriodAndCompactDates() {
        val table = TaminDisk.insuredTable(summary, listOf(person))
        val row = table.records.first()
        assertEquals("1234567", row[0])
        assertEquals("04", row[1])
        assertEquals("05", row[2])
        assertEquals("03", row[3])
        assertEquals("0123456789", row[4])
        assertEquals("13700512", row[11])
        assertEquals("", row[15])
        assertEquals("30", row[17])
        assertEquals("5541850", row[18])
        assertEquals("166255500", row[19])
        assertEquals("2000000", row[20])
        assertEquals("168255500", row[21])
        assertEquals("170000000", row[22])
        assertEquals("11777885", row[23])
    }

    @Test fun legacyCodePageWritesArabicYehAndUtf8ModeKeepsPersianYeh() {
        val legacy = TaminDisk.insuredTable(summary, listOf(person)).records.first()
        assertEquals("محمدي", legacy[6])
        assertEquals("ايراني", legacy[13])
        val utf8 = TaminDisk.insuredTable(summary, listOf(person), legacyPersian = false).records.first()
        assertEquals("محمدی", utf8[6])
        assertEquals("ایرانی", utf8[13])
    }

    @Test fun sanitizesCharactersThePortalRejects() {
        assertEquals("شرکت آزمون", TaminDisk.sanitize("شرکت <آزمون>"))
        assertEquals("تهران کرج", TaminDisk.sanitize("  تهران & کرج "))
        assertEquals("O'Brien".replace("'", ""), TaminDisk.sanitize("O'Brien"))
        val table = TaminDisk.workshopTable(summary)
        assertEquals("تهران کرج", table.records.first()[3])
    }

    @Test fun compactDateAcceptsSlashDashAndPersianDigits() {
        assertEquals("13700512", TaminDisk.compactDate("1370/05/12"))
        assertEquals("13700512", TaminDisk.compactDate("1370-05-12"))
        assertEquals("13700512", TaminDisk.compactDate("۱۳۷۰/۰۵/۱۲"))
        assertEquals("", TaminDisk.compactDate("  "))
    }

    @Test fun blocksInvalidIdentitiesBeforeWriting() {
        val valid = TaminDisk.problems(listOf(person), summary)
        assertTrue(valid.isEmpty())

        val problems = TaminDisk.problems(
            listOf(
                person.copy(nationalId = "123", firstName = "", lastName = "",
                    gender = "نامشخص", days = 40, insuranceNo = "abc")
            ),
            summary.copy(people = 1)
        )
        assertTrue(problems.any { it.contains("کد ملی") })
        assertTrue(problems.any { it.contains("نام و نام خانوادگی") })
        assertTrue(problems.any { it.contains("جنسیت") })
        assertTrue(problems.any { it.contains("روزهای کارکرد") })
        assertTrue(problems.any { it.contains("شماره بیمه") })
    }

    @Test fun rejectsEmptyListAndBadWorkshopCode() {
        val empty = TaminDisk.problems(emptyList(), summary.copy(people = 0))
        assertTrue(empty.any { it.contains("هیچ بیمه‌شده") })
        val code = TaminDisk.problems(listOf(person), summary.copy(workshopCode = "کد"))
        assertTrue(code.any { it.contains("کد کارگاه") })
    }
}
