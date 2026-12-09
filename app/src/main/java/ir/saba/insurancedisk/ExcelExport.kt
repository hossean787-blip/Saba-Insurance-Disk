package ir.saba.insurancedisk

import android.database.sqlite.SQLiteDatabase
import java.util.Locale

/**
 * Excel (xlsx) export of one saved monthly list (spec §10).
 *
 * The sheet keeps the list's own numbers: per-person subject wage, insured share
 * from [MonthlyInsuranceRules], and the totals of the pre-flight check, so the
 * spreadsheet and the DBF export never disagree.
 */
internal object ExcelExport {
    data class Result(
        val fileName: String,
        val bytes: ByteArray,
        val people: Int,
        val warnings: List<String>
    )

    private fun text(value: String) = XlsxWriter.Cell.Text(value)
    private fun number(value: Long) = XlsxWriter.Cell.Number(value)

    private data class Header(
        val workshop: String,
        val code: String,
        val employer: String,
        val address: String,
        val year: Int,
        val month: Int,
        val listNo: Int,
        val insuredRate: Int,
        val employerRate: Int,
        val unemploymentRate: Int
    )

    private data class Row(
        val insuranceNo: String,
        val firstName: String,
        val lastName: String,
        val fullName: String,
        val nationalId: String,
        val days: Int,
        val dailyWage: Long,
        val benefits: Long,
        val seniorityDaily: Long,
        val marital: Long,
        val nonSubject: Long,
        val completed: Boolean,
        val subjectNonrecurring: Long = 0L
    ) {
        val name: String get() = "$firstName $lastName".trim().ifEmpty { fullName }
        val seniority: Long get() = Math.multiplyExact(days.toLong(), seniorityDaily)
        val monthlyWage: Long get() = Math.multiplyExact(days.toLong(), dailyWage)
        val subject: Long get() = Math.addExact(
            Math.addExact(monthlyWage, seniority),
            Math.addExact(Math.addExact(benefits, marital), subjectNonrecurring)
        )
        val total: Long get() = Math.addExact(subject, nonSubject)
    }

    fun monthlyList(db: SQLiteDatabase, listId: Long): Result {
        val header = readHeader(db, listId)
            ?: throw IllegalArgumentException("لیست انتخاب‌شده یافت نشد.")
        val rows = readRows(db, listId)
        val period = "${header.year}/${header.month.toString().padStart(2, '0')}"
        val report = TaminDiskExport.inspect(db, listId)

        val table = mutableListOf<List<XlsxWriter.Cell>>()
        table.add(listOf(text("لیست بیمه ماهانه تأمین اجتماعی")))
        table.add(listOf(text("کارگاه"), text(header.workshop), text("کد کارگاه"), text(header.code)))
        table.add(listOf(text("کارفرما"), text(header.employer), text("دوره"), text(period)))
        table.add(
            listOf(
                text("شماره لیست"), text(header.listNo.toString().padStart(2, '0')),
                text("تعداد بیمه‌شده"), text(report.people.toString())
            )
        )
        table.add(listOf(text("تاریخ تهیه"), text(today())))

        val headings = listOf(
            "ردیف", "شماره بیمه", "نام", "نام خانوادگی", "کد ملی",
            "روز کارکرد", "دستمزد روزانه", "مزایای ماهانه", "پایه سنوات روزانه",
            "حق تأهل", "مزایای مشمول غیرمستمر", "مزایای غیرمشمول", "جمع مشمول",
            "جمع کل پرداختی", "سهم بیمه‌شده"
        )
        table.add(emptyRowAt(headings.size))
        table.add(headings.map { text(it) })

        var totalDays = 0L
        var totalWage = 0L
        var totalBenefits = 0L
        var totalSeniority = 0L
        var totalMarital = 0L
        var totalNonrecurring = 0L
        var totalNonSubject = 0L
        var totalSubject = 0L
        var totalAll = 0L
        var totalInsured = 0L
        rows.forEachIndexed { index, row ->
            val insuredShare = runCatching {
                MonthlyInsuranceRules.calculate(
                    header.year, header.month,
                    listOf(
                        MonthlyInsuranceEntry(
                            row.days, row.dailyWage, row.benefits,
                            row.seniorityDaily, row.marital, 0L, false,
                            row.subjectNonrecurring
                        )
                    ),
                    header.insuredRate, header.employerRate, header.unemploymentRate
                ).insured
            }.getOrDefault(0L)
            table.add(
                listOf(
                    number(index + 1L),
                    text(row.insuranceNo),
                    text(row.firstName),
                    text(row.lastName),
                    text(row.nationalId),
                    number(row.days.toLong()),
                    number(row.dailyWage),
                    number(row.benefits),
                    number(row.seniorityDaily),
                    number(row.marital),
                    number(row.subjectNonrecurring),
                    number(row.nonSubject),
                    number(row.subject),
                    number(row.total),
                    number(insuredShare)
                )
            )
            totalDays += row.days
            totalWage += row.monthlyWage
            totalBenefits += row.benefits
            totalSeniority += row.seniority
            totalMarital += row.marital
            totalNonrecurring += row.subjectNonrecurring
            totalNonSubject += row.nonSubject
            totalSubject += row.subject
            totalAll += row.total
            totalInsured += insuredShare
        }
        table.add(headings.map { XlsxWriter.Cell.Empty })
        table.add(
            listOf(
                text("جمع کل"), text("${rows.size} نفر"), text(""), text(""), text(""),
                number(totalDays), number(totalWage), number(totalBenefits), number(totalSeniority),
                number(totalMarital), number(totalNonrecurring), number(totalNonSubject), number(totalSubject),
                number(totalAll), number(totalInsured)
            )
        )
        if (rows.any { !it.completed }) {
            table.add(
                listOf(
                    text(
                        "توجه: ریزکارکرد ${rows.count { !it.completed }} نفر تکمیل نشده است و اعداد آن‌ها صفر فرض شده است."
                    )
                )
            )
        }

        val summary = mutableListOf<List<XlsxWriter.Cell>>()
        summary.add(listOf(text("جمع‌بندی لیست ${header.workshop} — دوره $period")))
        summary.add(emptyRowAt(2))
        summary.add(listOf(text("تعداد بیمه‌شده"), number(report.people.toLong())))
        summary.add(listOf(text("جمع روزهای کارکرد"), number(report.totalDays)))
        summary.add(listOf(text("جمع مشمول بیمه (ریال)"), number(report.totalSubject)))
        summary.add(listOf(text("جمع سهم بیمه‌شده (ریال)"), number(report.totalInsured)))
        summary.add(listOf(text("سهم کارفرما پس از معافیت (ریال)"), number(report.totalEmployer)))
        summary.add(listOf(text("جمع حق بیمه قابل پرداخت (ریال)"), number(report.totalPayable)))
        summary.add(emptyRowAt(2))
        summary.add(listOf(text("نتیجه کنترل پیش از تأیید")))
        if (report.blockers.isEmpty()) {
            summary.add(listOf(text("بدون خطای بازدارنده؛ لیست آماده تهیه فایل دیسکت است.")))
        } else {
            summary.add(listOf(text("${report.blockers.size} خطای بازدارنده:")))
            report.blockers.forEach { summary.add(listOf(text("• ${it.message}"))) }
        }
        if (report.warnings.isNotEmpty()) {
            summary.add(emptyRowAt(1))
            summary.add(listOf(text("هشدارها (${report.warnings.size}):")))
            report.warnings.forEach { summary.add(listOf(text("• ${it.message}"))) }
        }

        val bytes = XlsxWriter.write(
            listOf(
                XlsxWriter.Sheet("لیست بیمه", table),
                XlsxWriter.Sheet("جمع‌بندی", summary)
            )
        )
        val fileName = String.format(
            Locale.US, "Sura-List-%d-%02d-%02d.xlsx",
            header.year, header.month, header.listNo
        )
        return Result(fileName, bytes, rows.size, report.warnings.map { it.message })
    }

    private fun emptyRowAt(width: Int): List<XlsxWriter.Cell> =
        List(width) { XlsxWriter.Cell.Empty }

    private fun today(): String {
        val calendar = java.util.Calendar.getInstance()
        return String.format(
            Locale.US, "%04d/%02d/%02d",
            calendar.get(java.util.Calendar.YEAR),
            calendar.get(java.util.Calendar.MONTH) + 1,
            calendar.get(java.util.Calendar.DAY_OF_MONTH)
        )
    }

    private fun readHeader(db: SQLiteDatabase, listId: Long): Header? =
        db.rawQuery(
            """SELECT w.name,w.code,w.employer,w.address,l.year,l.month,l.list_number,
                      l.insured_rate_bps,l.employer_rate_bps,l.unemployment_rate_bps
               FROM insurance_lists l JOIN workshops w ON w.id=l.workshop_id
               WHERE l.id=?""",
            arrayOf(listId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            Header(
                workshop = c.getString(0) ?: "",
                code = c.getString(1) ?: "",
                employer = c.getString(2) ?: "",
                address = c.getString(3) ?: "",
                year = c.getInt(4),
                month = c.getInt(5),
                listNo = c.getInt(6),
                insuredRate = c.getInt(7),
                employerRate = c.getInt(8),
                unemploymentRate = c.getInt(9)
            )
        }

    private fun readRows(db: SQLiteDatabase, listId: Long): List<Row> {
        val rows = mutableListOf<Row>()
        db.rawQuery(
            """SELECT e.insurance_no,e.first_name,e.last_name,e.name,e.national_id,
                      i.days,i.daily_wage,i.benefits,i.seniority_daily,i.marital_allowance,
                      i.non_subject_benefits,i.work_detail_completed,
                      i.subject_nonrecurring_benefits
               FROM insurance_list_items i JOIN employees e ON e.id=i.employee_id
               WHERE i.list_id=? ORDER BY e.personnel_no,e.id""",
            arrayOf(listId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                rows.add(
                    Row(
                        insuranceNo = c.getString(0) ?: "",
                        firstName = c.getString(1) ?: "",
                        lastName = c.getString(2) ?: "",
                        fullName = c.getString(3) ?: "",
                        nationalId = c.getString(4) ?: "",
                        days = c.getInt(5),
                        dailyWage = c.getLong(6),
                        benefits = c.getLong(7),
                        seniorityDaily = c.getLong(8),
                        marital = c.getLong(9),
                        nonSubject = c.getLong(10),
                        completed = c.getInt(11) == 1,
                        subjectNonrecurring = c.getLong(12)
                    )
                )
            }
        }
        return rows
    }
}
