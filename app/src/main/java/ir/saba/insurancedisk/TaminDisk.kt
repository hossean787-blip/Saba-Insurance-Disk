package ir.saba.insurancedisk

/**
 * Official monthly disk files of the Social Security Organization (list disk 6 / 1403+):
 *  - DSKKAR00.DBF: workshop header totals
 *  - DSKWOR00.DBF: one record per insured person
 *
 * Field names, types and widths follow the published list-disk 6 structure
 * (بخشنامه ۵۸۰۰/۱۴۰۳/۵۰۲۰ - پایه سنوات و حق تاهل). The last field name is the
 * official 9-character abbreviation (DSK_SPOUS) imposed by the 10-character DBF limit.
 *
 * All money fields are in RIALS. Dates are Jalali and written as 8 digits (YYYYMMDD).
 * This object is Android free so the whole layout is unit tested on the JVM.
 */
internal data class DiskPerson(
    val insuranceNo: String,
    val firstName: String,
    val lastName: String,
    val fatherName: String,
    val certNo: String,
    val issuePlace: String,
    val birthDate: String,
    val gender: String,
    val nationality: String,
    val jobTitle: String,
    val jobCode: String,
    val nationalId: String,
    val startDate: String,
    val endDate: String,
    val days: Int,
    val dailyWage: Long,
    val monthlyWage: Long,
    val monthlyBenefits: Long,
    val subjectTotal: Long,
    val totalPay: Long,
    val insuredShare: Long,
    val seniorityTotal: Long,
    val spouseAllowance: Long
)

internal data class DiskSummary(
    val workshopCode: String,
    val workshopName: String,
    val employer: String,
    val address: String,
    val year: Int,
    val month: Int,
    val listNo: String,
    val description: String,
    val contractRow: String,
    val ratePercent: Int,
    val hardshipRate: Int,
    val people: Int,
    val totalDays: Long,
    val totalDailyWage: Long,
    val totalMonthlyWage: Long,
    val totalBenefits: Long,
    val totalSubject: Long,
    val totalAll: Long,
    val totalInsured: Long,
    val totalEmployer: Long,
    val totalUnemployment: Long,
    val totalSeniority: Long,
    val totalSpouse: Long
)

internal data class DiskExport(
    val workshopFile: ByteArray,
    val insuredFile: ByteArray,
    val summary: DiskSummary,
    val warnings: List<String>
)

internal object TaminDisk {
    const val WORKSHOP_FILE = "DSKKAR00.DBF"
    const val INSURED_FILE = "DSKWOR00.DBF"

    val workshopFields = listOf(
        DbfField("DSK_ID", 'C', 10),
        DbfField("DSK_NAME", 'C', 100),
        DbfField("DSK_FARM", 'C', 100),
        DbfField("DSK_ADRS", 'C', 100),
        DbfField("DSK_KIND", 'N', 1),
        DbfField("DSK_YY", 'N', 2),
        DbfField("DSK_MM", 'N', 2),
        DbfField("DSK_LISTNO", 'C', 12),
        DbfField("DSK_DISC", 'C', 100),
        DbfField("DSK_NUM", 'N', 5),
        DbfField("DSK_TDD", 'N', 6),
        DbfField("DSK_TROOZ", 'N', 12),
        DbfField("DSK_TMAH", 'N', 12),
        DbfField("DSK_TMAZ", 'N', 12),
        DbfField("DSK_TMASH", 'N', 12),
        DbfField("DSK_TTOTL", 'N', 12),
        DbfField("DSK_TBIME", 'N', 12),
        DbfField("DSK_TKOSO", 'N', 12),
        DbfField("DSK_BIC", 'N', 12),
        DbfField("DSK_RATE", 'N', 5),
        DbfField("DSK_PRATE", 'N', 2),
        DbfField("DSK_BIMH", 'N', 12),
        DbfField("MON_PYM", 'C', 3),
        DbfField("DSK_INC", 'N', 12),
        DbfField("DSK_SPOUS", 'C', 12)
    )

    val insuredFields = listOf(
        DbfField("DSW_ID", 'C', 10),
        DbfField("DSW_YY", 'N', 2),
        DbfField("DSW_MM", 'N', 2),
        DbfField("DSW_LISTNO", 'C', 12),
        DbfField("DSW_ID1", 'C', 10),
        DbfField("DSW_FNAME", 'C', 100),
        DbfField("DSW_LNAME", 'C', 100),
        DbfField("DSW_DNAME", 'C', 100),
        DbfField("DSW_IDNO", 'C', 15),
        DbfField("DSW_IDPLC", 'C', 100),
        DbfField("DSW_IDATE", 'C', 8),
        DbfField("DSW_BDATE", 'C', 8),
        DbfField("DSW_SEX", 'C', 3),
        DbfField("DSW_NAT", 'C', 10),
        DbfField("DSW_OCP", 'C', 100),
        DbfField("DSW_SDATE", 'C', 8),
        DbfField("DSW_EDATE", 'C', 8),
        DbfField("DSW_DD", 'N', 2),
        DbfField("DSW_ROOZ", 'N', 12),
        DbfField("DSW_MAH", 'N', 12),
        DbfField("DSW_MAZ", 'N', 12),
        DbfField("DSW_MASH", 'N', 12),
        DbfField("DSW_TOTL", 'N', 12),
        DbfField("DSW_BIME", 'N', 12),
        DbfField("DSW_PRATE", 'N', 2),
        DbfField("DSW_JOB", 'C', 6),
        DbfField("PER_NATCOD", 'C', 10),
        DbfField("DSW_INC", 'N', 12),
        DbfField("DSW_SPOUSE", 'C', 12)
    )

    /**
     * The legacy disk files use Arabic (windows-1256) code page, which has no Persian
     * yeh (U+06CC). Text is therefore written with the visually identical Arabic yeh
     * (U+064A); every other Persian letter exists in that code page.
     */
    private fun text(raw: String, legacyPersian: Boolean): String {
        val clean = sanitize(raw)
        return if (!legacyPersian) clean else clean.map { if (it == '\u06CC') '\u064A' else it }
            .joinToString("")
    }

    /** Characters the receiving system rejects inside character fields. */
    fun sanitize(raw: String): String =
        raw.trim()
            .replace('\u200c', ' ')
            .replace("\n", " ").replace("\r", " ")
            .filterNot { it == '\'' || it == '‘' || it == '’' || it == '<' || it == '>' || it == '&' }
            .replace(Regex("\\s+"), " ")
            .trim()

    fun compactDate(raw: String): String {
        val value = EmployeeRules.normalizeDigits(raw.trim())
        if (value.isEmpty()) return ""
        return value.replace("/", "").replace("-", "")
    }

    private fun two(value: Int) = (value % 100).toString().padStart(2, '0')

    fun workshopTable(summary: DiskSummary, legacyPersian: Boolean = true): DbfTable {
        val values = listOf(
            summary.workshopCode,
            text(summary.workshopName, legacyPersian),
            text(summary.employer, legacyPersian),
            text(summary.address, legacyPersian),
            "0",
            two(summary.year),
            summary.month.toString().padStart(2, '0'),
            summary.listNo,
            text(summary.description, legacyPersian),
            summary.people.toString(),
            summary.totalDays.toString(),
            summary.totalDailyWage.toString(),
            summary.totalMonthlyWage.toString(),
            summary.totalBenefits.toString(),
            summary.totalSubject.toString(),
            summary.totalAll.toString(),
            summary.totalInsured.toString(),
            summary.totalEmployer.toString(),
            summary.totalUnemployment.toString(),
            summary.ratePercent.toString(),
            "0",
            summary.hardshipRate.toString(),
            text(summary.contractRow, legacyPersian).ifEmpty { "000" },
            summary.totalSeniority.toString(),
            summary.totalSpouse.toString()
        )
        return DbfTable(workshopFields, listOf(values))
    }

    fun insuredTable(
        summary: DiskSummary,
        people: List<DiskPerson>,
        legacyPersian: Boolean = true
    ): DbfTable {
        val rows = people.map { person ->
            listOf(
                summary.workshopCode,
                two(summary.year),
                summary.month.toString().padStart(2, '0'),
                summary.listNo,
                person.insuranceNo,
                text(person.firstName, legacyPersian),
                text(person.lastName, legacyPersian),
                text(person.fatherName, legacyPersian),
                text(person.certNo, legacyPersian),
                text(person.issuePlace, legacyPersian),
                "",
                compactDate(person.birthDate),
                person.gender,
                text(person.nationality, legacyPersian).ifEmpty { "ایرانی" },
                text(person.jobTitle, legacyPersian),
                compactDate(person.startDate),
                compactDate(person.endDate),
                person.days.toString(),
                person.dailyWage.toString(),
                person.monthlyWage.toString(),
                person.monthlyBenefits.toString(),
                person.subjectTotal.toString(),
                person.totalPay.toString(),
                person.insuredShare.toString(),
                "0",
                text(person.jobCode, legacyPersian),
                person.nationalId,
                person.seniorityTotal.toString(),
                person.spouseAllowance.toString()
            )
        }
        return DbfTable(insuredFields, rows)
    }

    /** Blocking problems. Each message names the person and the fix. */
    fun problems(people: List<DiskPerson>, summary: DiskSummary): List<String> {
        val errors = mutableListOf<String>()
        if (!summary.workshopCode.matches(Regex("[0-9]{1,10}"))) {
            errors.add("کد کارگاه باید عددی و حداکثر ۱۰ رقم باشد؛ کد فعلی: «${summary.workshopCode}»")
        }
        if (summary.people == 0) errors.add("لیست هیچ بیمه‌شده‌ای ندارد؛ ابتدا کارکنان را به لیست اضافه کنید.")
        people.forEachIndexed { index, person -> errors.addAll(personProblems(person, index)) }
        return errors
    }

    /**
     * Identity rules for one insured person. Shared by the disk export and the
     * pre-flight check so both screens report exactly the same blocking reasons.
     */
    fun personProblems(person: DiskPerson, index: Int): List<String> {
        val errors = mutableListOf<String>()
        val who = sanitize("${person.firstName} ${person.lastName}").ifEmpty { "ردیف ${index + 1}" }
        if (!person.insuranceNo.matches(Regex("[0-9]{1,10}"))) {
            errors.add("$who: شماره بیمه باید عددی و حداکثر ۱۰ رقم باشد (مقدار: «${person.insuranceNo}»).")
        }
        if (!EmployeeRules.validNationalId(person.nationalId)) {
            errors.add("$who: کد ملی ۱۰ رقمی معتبر نیست؛ در پرونده کارمند اصلاح کنید.")
        }
        if (sanitize(person.firstName).isEmpty() || sanitize(person.lastName).isEmpty()) {
            errors.add("$who: نام و نام خانوادگی باید جداگانه در پرونده کارمند ثبت شود.")
        }
        if (person.gender != "مرد" && person.gender != "زن") {
            errors.add("$who: جنسیت باید «مرد» یا «زن» باشد.")
        }
        if (person.days !in 0..31) errors.add("$who: روزهای کارکرد باید بین ۰ و ۳۱ باشد.")
        if (person.days > 0 && person.dailyWage <= 0L) {
            errors.add("$who: برای روزهای کارکرد مثبت، دستمزد روزانه باید بزرگ‌تر از صفر باشد.")
        }
        return errors
    }
}
