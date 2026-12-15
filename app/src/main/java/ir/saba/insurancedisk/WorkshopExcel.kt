package ir.saba.insurancedisk

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.text.Normalizer

/** Excel template and transactional bulk import for workshops. */
internal object WorkshopExcel {
    data class WorkshopRow(
        val rowNumber: Int,
        val code: String,
        val contractRow: String,
        val name: String,
        val employer: String,
        val address: String,
        val insuranceRate: Double
    )

    data class ParseReport(val rows: List<WorkshopRow>, val issues: List<String>, val emptyRows: Int)
    data class ImportReport(val inserted: Int, val duplicates: Int)

    private val headers = listOf(
        "کد کارگاه", "ردیف پیمان", "نام کارگاه", "نام کارفرما", "آدرس کارگاه", "نرخ حق بیمه (%)"
    )

    fun template(): ByteArray {
        val guide = listOf(
            listOf("راهنمای ورود کارگاه‌ها"),
            listOf("در برگه «کارگاه‌ها»، اطلاعات را از ردیف دوم وارد کنید."),
            listOf("ستون‌های دارای ستاره الزامی هستند: کد کارگاه، نام کارگاه، نام کارفرما، آدرس کارگاه."),
            listOf("ردیف پیمان اختیاری است؛ در صورت خالی بودن مقدار ۰۰۰ ثبت می‌شود."),
            listOf("نرخ حق بیمه اختیاری است؛ در صورت خالی بودن صفر ثبت می‌شود."),
            listOf("هر ردیف فقط یک کارگاه است. ردیف‌های تکراری بر اساس کد کارگاه و ردیف پیمان دوباره ثبت نمی‌شوند."),
            listOf("فایل را با قالب Excel Workbook (*.xlsx) ذخیره کنید.")
        ).map { row -> row.map { XlsxWriter.Cell.Text(it) } }
        val worksheet = listOf(headers.map { XlsxWriter.Cell.Text(it) })
        return XlsxWriter.write(listOf(
            XlsxWriter.Sheet("کارگاه‌ها", worksheet),
            XlsxWriter.Sheet("راهنما", guide)
        ))
    }

    private fun digits(value: String): String = EmployeeRules.normalizeDigits(value).trim()

    /**
     * Normalize headings copied from Excel/Google Sheets and Persian keyboards.
     * Visually identical headings may contain BOM, zero-width characters,
     * Arabic Yeh/Kaf, diacritics or non-breaking spaces.
     */
    private fun headerKey(value: String): String {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
            .replace('ي', 'ی')
            .replace('ك', 'ک')
            .replace('ۀ', 'ه')
            .replace('ة', 'ه')
            .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
            .replace(Regex("[\\u200B-\\u200F\\u202A-\\u202E\\uFEFF]"), "")
        return normalized.lowercase()
            .replace(Regex("[\\s\\u00A0_()\\[\\]{}٪%*#:/\\\\.،,؛;\\-]+"), "")
    }

    fun parse(bytes: ByteArray): ParseReport {
        val sheets = Xlsx.readAll(bytes)
        val matchingSheet = sheets.firstNotNullOfOrNull { sheetRows ->
            val index = sheetRows.indexOfFirst { row ->
                val keys = row.map(::headerKey)
                keys.any { it.contains("کدکارگاه") } && keys.any { it.contains("نامکارگاه") }
            }
            if (index >= 0) sheetRows to index else null
        }
        require(matchingSheet != null) {
            "سربرگ کارگاه‌ها در هیچ‌یک از برگه‌های فایل پیدا نشد. برگه‌ای که ستون‌های «کد کارگاه» و «نام کارگاه» را دارد بررسی کنید."
        }
        val (rows, headerIndex) = matchingSheet
        val headersInFile = rows[headerIndex].map(::headerKey)
        fun column(vararg aliases: String): Int =
            headersInFile.indexOfFirst { key -> aliases.any { key == headerKey(it) } }

        val codeCol = column("کد کارگاه", "کدکارگاه")
        val rowCol = column("ردیف پیمان", "ردیفپیمان")
        val nameCol = column("نام کارگاه", "نامکارگاه")
        val employerCol = column("نام کارفرما", "نامکارفرما")
        val addressCol = column("آدرس کارگاه", "نشانی کارگاه", "آدرس")
        val rateCol = column("نرخ حق بیمه (%)", "نرخ حق بیمه", "نرخ بیمه")
        val missing = buildList {
            if (codeCol < 0) add("کد کارگاه")
            if (nameCol < 0) add("نام کارگاه")
            if (employerCol < 0) add("نام کارفرما")
            if (addressCol < 0) add("آدرس کارگاه")
        }
        require(missing.isEmpty()) { "ستون‌های الزامی وجود ندارند: ${missing.joinToString("، ")}" }

        fun value(row: List<String>, index: Int): String =
            if (index < 0) "" else row.getOrNull(index)?.trim().orEmpty()

        val valid = mutableListOf<WorkshopRow>()
        val issues = mutableListOf<String>()
        var empty = 0
        rows.drop(headerIndex + 1).forEachIndexed { offset, row ->
            val number = headerIndex + offset + 2
            if (row.all { it.isBlank() }) {
                empty++
                return@forEachIndexed
            }
            val code = digits(value(row, codeCol))
            val contractRaw = digits(value(row, rowCol))
            val contract = if (contractRaw.isBlank()) "000" else contractRaw
            val name = value(row, nameCol)
            val employer = value(row, employerCol)
            val address = value(row, addressCol)
            val rateText = digits(value(row, rateCol)).replace(',', '.')
            val rate = if (rateText.isBlank()) 0.0 else rateText.toDoubleOrNull()
            val errors = mutableListOf<String>()
            if (!code.matches(Regex("[0-9]{1,10}"))) errors += "کد کارگاه باید ۱ تا ۱۰ رقم باشد"
            if (contractRaw.isNotBlank() && !contractRaw.matches(Regex("[0-9]{1,3}"))) errors += "ردیف پیمان باید حداکثر ۳ رقم باشد"
            if (name.isBlank()) errors += "نام کارگاه خالی است"
            if (employer.isBlank()) errors += "نام کارفرما خالی است"
            if (address.isBlank()) errors += "آدرس کارگاه خالی است"
            if (rate == null || !rate.isFinite() || rate !in 0.0..100.0) errors += "نرخ بیمه باید بین ۰ تا ۱۰۰ باشد"
            if (errors.isNotEmpty()) {
                issues += "ردیف $number: ${errors.joinToString("، ")}"
            } else {
                valid += WorkshopRow(number, code, contract, name, employer, address, rate!!)
            }
        }
        return ParseReport(valid, issues, empty)
    }

    fun apply(db: SQLiteDatabase, rows: List<WorkshopRow>): ImportReport {
        var inserted = 0
        var duplicates = 0
        db.beginTransaction()
        try {
            val seen = mutableSetOf<String>()
            rows.forEach { row ->
                val contract = row.contractRow.padStart(3, '0')
                val key = "${row.code}|${contract.trimStart('0').ifEmpty { "0" }}"
                val repeatedInFile = !seen.add(key)
                val exists = db.rawQuery(
                    """SELECT 1 FROM workshops WHERE code=? AND
                       (contract_row=? OR ltrim(contract_row,'0')=?) LIMIT 1""",
                    arrayOf(row.code, contract, contract.trimStart('0'))
                ).use { it.moveToFirst() }
                if (repeatedInFile || exists) {
                    duplicates++
                    return@forEach
                }

                db.insertWithOnConflict(
                    "employers", null,
                    ContentValues().apply {
                        put("name", row.employer)
                        put("created_at", System.currentTimeMillis())
                    },
                    SQLiteDatabase.CONFLICT_IGNORE
                )
                val employerId = db.rawQuery(
                    "SELECT id FROM employers WHERE name=? LIMIT 1", arrayOf(row.employer)
                ).use { c -> check(c.moveToFirst()) { "ثبت اطلاعات کارفرما ناموفق بود: ${row.employer}" }; c.getLong(0) }

                val values = ContentValues().apply {
                    put("code", row.code)
                    put("contract_row", contract)
                    put("name", row.name)
                    put("employer", row.employer)
                    put("employer_id", employerId)
                    put("address", row.address)
                    put("insurance_rate", row.insuranceRate)
                }
                val id = db.insertOrThrow("workshops", null, values)
                AuditLog.write(db, "create", "workshops", id, "ورود از اکسل: ${row.name} (${row.code})")
                inserted++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return ImportReport(inserted, duplicates)
    }
}
