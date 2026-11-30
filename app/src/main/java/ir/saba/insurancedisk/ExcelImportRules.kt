package ir.saba.insurancedisk

/**
 * Column mapping and row validation for Excel imports (spec §9).
 * Pure Kotlin: the whole mapping and validation layer is unit tested on the JVM.
 */
internal enum class ImportField(val label: String, val aliases: List<String>, val required: Boolean = false) {
    NATIONAL_ID("کد ملی", listOf("کدملی", "کد ملی", "شماره ملی", "شناسه ملی", "nationalid", "melli"), true),
    INSURANCE_NO("شماره بیمه", listOf("شماره بیمه", "شماره بیمه شده", "بیمه", "insuranceno", "shenase"), true),
    FIRST_NAME("نام", listOf("نام", "firstname", "name")),
    LAST_NAME("نام خانوادگی", listOf("نام خانوادگی", "نامخانوادگی", "فامیلی", "lastname")),
    FATHER_NAME("نام پدر", listOf("نام پدر", "پدر", "fathername")),
    PERSONNEL_NO("شماره پرسنلی", listOf("شماره پرسنلی", "کد پرسنلی", "پرسنلی", "personnelno")),
    BIRTH_DATE("تاریخ تولد", listOf("تاریخ تولد", "تولد", "birthdate")),
    GENDER("جنسیت", listOf("جنسیت", "مرد/زن", "sex", "gender")),
    JOB_TITLE("عنوان شغل", listOf("عنوان شغل", "شغل", "job", "jobtitle")),
    JOB_CODE("کد شغل", listOf("کد شغل", "کدشغل", "jobcode")),
    DAYS("روزهای کارکرد", listOf("روزهای کارکرد", "روز کارکرد", "کارکرد", "روز", "days"), true),
    DAILY_WAGE("دستمزد روزانه", listOf("دستمزد روزانه", "مزد روزانه", "دستمزد", "مزد", "dailywage"), true),
    BENEFITS("مزایای مشمول", listOf("مزایای مشمول", "مزایا", "مزایای ماهانه", "benefits")),
    SENIORITY("پایه سنوات", listOf("پایه سنوات", "سنوات", "seniority")),
    MARITAL("حق تأهل", listOf("حق تاهل", "حق تأهل", "تاهل", "تأهل", "marital")),
    NON_SUBJECT("مزایای غیرمشمول", listOf("مزایای غیرمشمول", "غیرمشمول", "nonsubject"))
}

internal data class ImportRow(
    val rowNumber: Int,
    val nationalId: String,
    val insuranceNo: String,
    val firstName: String,
    val lastName: String,
    val fatherName: String,
    val personnelNo: String,
    val birthDate: String,
    val gender: String,
    val jobTitle: String,
    val jobCode: String,
    val days: Int,
    val dailyWage: Long,
    val benefits: Long,
    val seniority: Long,
    val marital: Long,
    val nonSubject: Long
) {
    val fullName: String get() = "$firstName $lastName".trim().ifEmpty { nationalId }
}

internal data class ImportIssue(
    val rowNumber: Int,
    val person: String,
    val title: String,
    val detail: String,
    val fix: String
) {
    fun format(): String = "ردیف $rowNumber • ${person.ifBlank { "—" }}\n$title: $detail\nراهکار: $fix"
}

internal data class ParseResult(
    val rows: List<ImportRow>,
    val issues: List<ImportIssue>,
    val emptyRows: Int
)

internal object ExcelImportRules {
    fun normalize(value: String): String = EmployeeRules.normalizeDigits(value)
        .replace("\u200c", "")
        .replace('\u064a', '\u06cc')
        .replace('\u0643', '\u06a9')
        .replace(Regex("\\s+"), "")
        .replace("*", "")
        .replace(":", "")
        .trim()
        .lowercase()

    /** Finds the header row: the row that matches most known column names. */
    fun headerRow(sheet: List<List<String>>): Int? {
        var best: Int? = null
        var bestScore = 0
        sheet.take(20).forEachIndexed { index, row ->
            val score = autoMap(row).size
            if (score > bestScore) {
                bestScore = score
                best = index
            }
        }
        return best?.takeIf { bestScore >= 3 }
    }

    fun autoMap(headers: List<String>): Map<ImportField, Int> {
        val normalized = headers.map { normalize(it) }
        val result = linkedMapOf<ImportField, Int>()
        ImportField.entries.forEach { field ->
            val aliases = field.aliases.map { normalize(it) }
            val exact = normalized.indexOfFirst { it.isNotEmpty() && aliases.any { alias -> it == alias } }
            val index = if (exact >= 0) exact else normalized.indexOfFirst { header ->
                header.isNotEmpty() && aliases.any { it.length >= 3 && header.contains(it) }
            }
            if (index >= 0) result[field] = index
        }
        return result
    }

    fun missingRequired(mapping: Map<ImportField, Int>): List<ImportField> =
        ImportField.entries.filter { it.required && it !in mapping }

    fun headers(sheet: List<List<String>>, headerIndex: Int): List<String> =
        sheet.getOrNull(headerIndex)?.mapIndexed { index, value ->
            value.trim().ifEmpty { "ستون ${index + 1}" }
        } ?: emptyList()

    fun parse(
        sheet: List<List<String>>,
        headerIndex: Int,
        mapping: Map<ImportField, Int>,
        year: Int,
        month: Int
    ): ParseResult {
        val rows = mutableListOf<ImportRow>()
        val issues = mutableListOf<ImportIssue>()
        var empty = 0
        val seenNational = mutableMapOf<String, Int>()
        val maximumDays = WorkDetailRules.maxDays(month, year)

        fun cell(row: List<String>, field: ImportField): String {
            val index = mapping[field] ?: return ""
            return row.getOrNull(index)?.trim() ?: ""
        }

        sheet.drop(headerIndex + 1).forEachIndexed { offset, row ->
            val rowNumber = headerIndex + offset + 2
            if (row.all { it.isBlank() }) {
                empty++
                return@forEachIndexed
            }
            val nationalId = EmployeeRules.normalizeDigits(cell(row, ImportField.NATIONAL_ID))
            val insuranceNo = EmployeeRules.normalizeDigits(cell(row, ImportField.INSURANCE_NO))
            val firstName = cell(row, ImportField.FIRST_NAME)
            val lastName = cell(row, ImportField.LAST_NAME)
            val person = "$firstName $lastName".trim()
            val problems = mutableListOf<ImportIssue>()
            fun issue(title: String, detail: String, fix: String) {
                problems.add(ImportIssue(rowNumber, person, title, detail, fix))
            }

            if (!EmployeeRules.validNationalId(nationalId)) {
                issue("کد ملی نامعتبر", "«$nationalId» کد ملی معتبر ۱۰ رقمی نیست.",
                    "ستون کد ملی این ردیف را اصلاح کنید یا ردیف را حذف کنید.")
            } else if (seenNational.containsKey(nationalId)) {
                issue("کد ملی تکراری", "این کد ملی در ردیف ${seenNational[nationalId]} هم آمده است.",
                    "یک ردیف برای هر بیمه‌شده نگه دارید و ردیف تکراری را حذف کنید.")
            }
            if (!insuranceNo.matches(Regex("[0-9]{1,10}"))) {
                issue("شماره بیمه نامعتبر", "«$insuranceNo» شماره بیمه معتبر نیست.",
                    "شماره بیمه عددی حداکثر ۱۰ رقمی را در ستون مربوطه وارد کنید.")
            }
            if (firstName.isBlank() || lastName.isBlank()) {
                issue("اطلاعات ناقص", "نام یا نام خانوادگی خالی است.",
                    "نام و نام خانوادگی را در دو ستون جداگانه تکمیل کنید.")
            }
            val days = WorkDetailRules.parseNonnegative(cell(row, ImportField.DAYS))
            val wage = WorkDetailRules.parseNonnegative(cell(row, ImportField.DAILY_WAGE))
            val benefits = money(cell(row, ImportField.BENEFITS))
            val seniority = money(cell(row, ImportField.SENIORITY))
            val marital = money(cell(row, ImportField.MARITAL))
            val nonSubject = money(cell(row, ImportField.NON_SUBJECT))
            if (days == null || days > maximumDays) {
                issue("روزهای کارکرد نامعتبر", "مقدار «${cell(row, ImportField.DAYS)}» برای این ماه قابل قبول نیست (حداکثر $maximumDays روز).",
                    "روز کارکرد را عددی بین ۰ و $maximumDays بنویسید.")
            }
            if (wage == null) {
                issue("دستمزد نامعتبر", "مقدار «${cell(row, ImportField.DAILY_WAGE)}» عدد نیست.",
                    "دستمزد روزانه را به ریال و بدون جداکننده وارد کنید.")
            } else if (days != null && days > 0 && wage == 0L) {
                issue("دستمزد صفر", "برای روز کارکرد مثبت، دستمزد روزانه صفر است.",
                    "دستمزد روزانه واقعی این فرد را وارد کنید.")
            }
            if (benefits == null || seniority == null || marital == null || nonSubject == null) {
                issue("مبلغ نامعتبر", "یکی از ستون‌های مزایا عدد معتبر نیست.",
                    "مبالغ را به ریال و فقط با رقم وارد کنید یا ستون خالی بگذارید.")
            }
            if (problems.isNotEmpty()) {
                issues.addAll(problems)
                return@forEachIndexed
            }
            if (EmployeeRules.validNationalId(nationalId)) seenNational[nationalId] = rowNumber
            rows.add(
                ImportRow(
                    rowNumber = rowNumber,
                    nationalId = nationalId,
                    insuranceNo = insuranceNo.padStart(10, '0'),
                    firstName = firstName,
                    lastName = lastName,
                    fatherName = cell(row, ImportField.FATHER_NAME),
                    personnelNo = EmployeeRules.normalizeDigits(cell(row, ImportField.PERSONNEL_NO)),
                    birthDate = cell(row, ImportField.BIRTH_DATE),
                    gender = cell(row, ImportField.GENDER),
                    jobTitle = cell(row, ImportField.JOB_TITLE),
                    jobCode = EmployeeRules.normalizeDigits(cell(row, ImportField.JOB_CODE)),
                    days = days!!.toInt(),
                    dailyWage = wage!!,
                    benefits = benefits!!,
                    seniority = seniority!!,
                    marital = marital!!,
                    nonSubject = nonSubject!!
                )
            )
        }
        return ParseResult(rows, issues, empty)
    }

    private fun money(raw: String): Long? {
        val value = raw.trim()
        if (value.isEmpty()) return 0L
        return WorkDetailRules.parseNonnegative(value)
    }
}
