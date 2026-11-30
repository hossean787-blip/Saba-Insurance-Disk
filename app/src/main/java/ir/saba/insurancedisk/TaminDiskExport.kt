package ir.saba.insurancedisk

import android.database.sqlite.SQLiteDatabase

/**
 * Builds the official monthly disk files from one saved insurance list.
 *
 * Reads the workshop, list and per-employee rows, applies the same insurance engine
 * used on screen ([MonthlyInsuranceRules]), and returns two binary DBF files.
 * Nothing is written to disk here, so the whole export is testable and side-effect free.
 */
internal object TaminDiskExport {
    data class Failure(val errors: List<String>, val warnings: List<String>)

    private data class Header(
        val workshopCode: String,
        val workshopName: String,
        val employer: String,
        val address: String,
        val rate: Double,
        val year: Int,
        val month: Int,
        val listNo: String,
        val contractRow: String,
        val insuredRate: Int,
        val employerRate: Int,
        val unemploymentRate: Int,
        val relief: Long,
        val reliefReference: String
    )

    private data class Row(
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
        val days: Int,
        val dailyWage: Long,
        val benefits: Long,
        val seniorityDaily: Long,
        val marital: Long,
        val nonSubject: Long,
        val hardship: Boolean,
        val completed: Boolean
    )

    fun build(db: SQLiteDatabase, listId: Long): Result<DiskExport> {
        val header = readHeader(db, listId)
            ?: return Result.failure(IllegalArgumentException("لیست انتخاب‌شده یافت نشد."))
        val rows = readRows(db, listId)
        val warnings = mutableListOf<String>()
        if (rows.isEmpty()) {
            return Result.failure(IllegalArgumentException("این لیست هیچ بیمه‌شده‌ای ندارد."))
        }
        if (rows.any { !it.completed }) {
            warnings.add("ریزکارکرد ${rows.count { !it.completed }} نفر تکمیل نشده است؛ اعداد آن‌ها صفر فرض می‌شود.")
        }

        val minimum = MonthlyInsuranceRules.minimumDailyWage(header.year)
            ?: return Result.failure(
                IllegalArgumentException(
                    "قواعد دستمزد سال ${header.year} در برنامه ثبت نشده است؛ خروجی دیسکت فقط برای دوره‌های دارای قواعد معتبر ساخته می‌شود."
                )
            )
        val maxDays = WorkDetailRules.maxDays(header.month, header.year)
        val ceiledPremium = runCatching {
            MonthlyInsuranceRules.calculate(
                header.year, header.month,
                rows.map {
                    MonthlyInsuranceEntry(
                        it.days, it.dailyWage, it.benefits,
                        it.seniorityDaily, it.marital, it.nonSubject, it.hardship
                    )
                },
                header.insuredRate, header.employerRate, header.unemploymentRate,
                header.relief, header.reliefReference
            )
        }.getOrElse { return Result.failure(it) }
        warnings.addAll(ceiledPremium.warnings)

        val maxDaily = Math.multiplyExact(minimum, 7L)
        var totalDays = 0L
        var totalDaily = 0L
        var totalMonthly = 0L
        var totalBenefits = 0L
        var totalSubject = 0L
        var totalAll = 0L
        var totalSeniority = 0L
        var totalSpouse = 0L
        val people = mutableListOf<DiskPerson>()

        rows.forEach { row ->
            if (row.days > maxDays) {
                return Result.failure(
                    IllegalArgumentException(
                        "${row.firstName} ${row.lastName}: روزهای کارکرد (${row.days}) از حداکثر ${maxDays} روز این ماه بیشتر است."
                    )
                )
            }
            val monthlyWage = Math.multiplyExact(row.days.toLong(), row.dailyWage)
            val seniority = Math.multiplyExact(row.days.toLong(), row.seniorityDaily)
            val subject = Math.addExact(
                Math.addExact(monthlyWage, seniority),
                Math.addExact(row.benefits, row.marital)
            )
            val total = Math.addExact(subject, row.nonSubject)
            val basis = minOf(subject, Math.multiplyExact(row.days.toLong(), maxDaily))
            val insuredShare = MonthlyInsuranceRules.calculate(
                header.year, header.month,
                listOf(MonthlyInsuranceEntry(row.days, row.dailyWage, row.benefits,
                    row.seniorityDaily, row.marital, 0L, row.hardship)),
                header.insuredRate, header.employerRate, header.unemploymentRate
            ).insured
            require(insuredShare >= 0L) { "محاسبه سهم بیمه‌شده نامعتبر شد" }
            people.add(
                DiskPerson(
                    insuranceNo = row.insuranceNo.trim(),
                    firstName = row.firstName,
                    lastName = row.lastName,
                    fatherName = row.fatherName,
                    certNo = row.certNo,
                    issuePlace = row.issuePlace,
                    birthDate = row.birthDate,
                    gender = gender(row.gender),
                    nationality = row.nationality.ifBlank { "ایرانی" },
                    jobTitle = row.jobTitle,
                    jobCode = row.jobCode,
                    nationalId = row.nationalId,
                    startDate = "",
                    endDate = "",
                    days = row.days,
                    dailyWage = row.dailyWage,
                    monthlyWage = monthlyWage,
                    monthlyBenefits = Math.addExact(row.benefits, Math.addExact(seniority, row.marital)),
                    subjectTotal = subject,
                    totalPay = total,
                    insuredShare = insuredShare,
                    seniorityTotal = seniority,
                    spouseAllowance = row.marital
                )
            )
            totalDays = Math.addExact(totalDays, row.days.toLong())
            totalDaily = Math.addExact(totalDaily, row.dailyWage)
            totalMonthly = Math.addExact(totalMonthly, monthlyWage)
            totalBenefits = Math.addExact(totalBenefits, Math.addExact(row.benefits, row.marital))
            totalSubject = Math.addExact(totalSubject, subject)
            totalAll = Math.addExact(totalAll, total)
            totalSeniority = Math.addExact(totalSeniority, seniority)
            totalSpouse = Math.addExact(totalSpouse, row.marital)
            if (basis < subject) {
                warnings.add("${row.firstName} ${row.lastName}: مزد مشمول به سقف هفت‌برابر حداقل محدود شد.")
            }
        }

        val summary = DiskSummary(
            workshopCode = header.workshopCode.trim(),
            workshopName = header.workshopName,
            employer = header.employer,
            address = header.address,
            year = header.year,
            month = header.month,
            listNo = header.listNo,
            description = "لیست ماهانه ${header.year}/${header.month.toString().padStart(2, '0')}",
            contractRow = header.contractRow.ifBlank { "000" },
            ratePercent = (header.insuredRate + header.employerRate + header.unemploymentRate) / 100,
            hardshipRate = if (ceiledPremium.hardshipPremium > 0L) 4 else 0,
            people = people.size,
            totalDays = totalDays,
            totalDailyWage = totalDaily,
            totalMonthlyWage = totalMonthly,
            totalBenefits = totalBenefits,
            totalSubject = totalSubject,
            totalAll = totalAll,
            totalInsured = ceiledPremium.insured,
            totalEmployer = ceiledPremium.employerPayable,
            totalUnemployment = ceiledPremium.unemployment,
            totalSeniority = totalSeniority,
            totalSpouse = totalSpouse
        )

        val problems = TaminDisk.problems(people, summary)
        if (problems.isNotEmpty()) return Result.failure(IllegalArgumentException(problems.joinToString("\n")))

        val insuredSum = people.sumOf { it.insuredShare }
        if (insuredSum != ceiledPremium.insured) {
            return Result.failure(
                IllegalStateException("جمع سهم بیمه‌شده ردیف‌ها با جمع کل لیست یکسان نیست؛ محاسبات را بررسی کنید.")
            )
        }

        return try {
            Result.success(
                DiskExport(
                    workshopFile = Dbf.encode(TaminDisk.workshopTable(summary)),
                    insuredFile = Dbf.encode(TaminDisk.insuredTable(summary, people)),
                    summary = summary,
                    warnings = warnings
                )
            )
        } catch (ex: IllegalArgumentException) {
            Result.failure(ex)
        } catch (ex: ArithmeticException) {
            Result.failure(IllegalStateException("مبلغی از محدوده مجاز خارج شده است؛ دستمزدها را بررسی کنید."))
        }
    }

    private fun gender(raw: String): String {
        val value = TaminDisk.sanitize(raw)
        return when {
            value.contains("مرد") || value.equals("male", true) || value == "M" -> "مرد"
            value.contains("زن") || value.equals("female", true) || value == "F" -> "زن"
            else -> value
        }
    }

    private fun readHeader(db: SQLiteDatabase, listId: Long): Header? =
        db.rawQuery(
            """SELECT w.code,w.name,w.employer,w.address,w.insurance_rate,
                      l.year,l.month,l.list_number,l.contract_row,
                      l.insured_rate_bps,l.employer_rate_bps,l.unemployment_rate_bps,
                      l.employer_relief_amount,l.employer_relief_reference
               FROM insurance_lists l JOIN workshops w ON w.id=l.workshop_id
               WHERE l.id=?""",
            arrayOf(listId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            Header(
                workshopCode = c.getString(0) ?: "",
                workshopName = c.getString(1) ?: "",
                employer = c.getString(2) ?: "",
                address = c.getString(3) ?: "",
                rate = c.getDouble(4),
                year = c.getInt(5),
                month = c.getInt(6),
                listNo = c.getInt(7).toString().padStart(2, '0'),
                contractRow = c.getString(8) ?: "000",
                insuredRate = c.getInt(9),
                employerRate = c.getInt(10),
                unemploymentRate = c.getInt(11),
                relief = c.getLong(12),
                reliefReference = c.getString(13) ?: ""
            )
        }

    private fun readRows(db: SQLiteDatabase, listId: Long): List<Row> {
        val rows = mutableListOf<Row>()
        db.rawQuery(
            """SELECT e.insurance_no,e.first_name,e.last_name,e.name,e.father_name,
                      e.birth_cert_no,e.issue_city,e.birth_date,e.gender,e.nationality,
                      e.job_title,e.job_code,e.national_id,
                      i.days,i.daily_wage,i.benefits,i.seniority_daily,i.marital_allowance,
                      i.non_subject_benefits,i.hardship_eligible,i.work_detail_completed
               FROM insurance_list_items i JOIN employees e ON e.id=i.employee_id
               WHERE i.list_id=? ORDER BY e.personnel_no,e.id""",
            arrayOf(listId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val first = c.getString(1) ?: ""
                val last = c.getString(2) ?: ""
                val full = c.getString(3) ?: ""
                rows.add(
                    Row(
                        insuranceNo = c.getString(0) ?: "",
                        firstName = first.ifBlank { splitFirst(full) },
                        lastName = last.ifBlank { splitLast(full) },
                        fatherName = c.getString(4) ?: "",
                        certNo = c.getString(5) ?: "",
                        issuePlace = c.getString(6) ?: "",
                        birthDate = c.getString(7) ?: "",
                        gender = c.getString(8) ?: "",
                        nationality = c.getString(9) ?: "",
                        jobTitle = c.getString(10) ?: "",
                        jobCode = c.getString(11) ?: "",
                        nationalId = c.getString(12) ?: "",
                        days = c.getInt(13),
                        dailyWage = c.getLong(14),
                        benefits = c.getLong(15),
                        seniorityDaily = c.getLong(16),
                        marital = c.getLong(17),
                        nonSubject = c.getLong(18),
                        hardship = c.getInt(19) == 1,
                        completed = c.getInt(20) == 1
                    )
                )
            }
        }
        return rows
    }

    private fun splitFirst(full: String) = full.trim().substringBefore(' ').trim()

    private fun splitLast(full: String): String {
        val value = full.trim()
        return if (value.contains(' ')) value.substringAfter(' ').trim() else value
    }
}
