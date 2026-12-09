package ir.saba.insurancedisk

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/**
 * Copies one saved monthly list into the next period of the same workshop.
 *
 * Rules (spec §7):
 *  - the source list is never modified;
 *  - the new list is an independent record with its own items;
 *  - only employees who still belong to the workshop are copied;
 *  - work detail values are copied as editable initial values;
 *  - the whole operation runs in one transaction or not at all.
 *
 * The planning step is pure Kotlin so it is covered by JVM tests.
 */
internal object MonthlyCopy {
    data class Options(
        val days: Boolean = true,
        val wages: Boolean = true,
        val allowances: Boolean = true,
        val addNewEmployees: Boolean = true
    )

    data class SourceRow(
        val employeeId: Long,
        val workshopId: Long?,
        val name: String,
        val days: Int,
        val dailyWage: Long,
        val benefits: Long,
        val seniorityDaily: Long = 0L,
        val maritalAllowance: Long = 0L,
        val nonSubjectBenefits: Long = 0L,
        val subjectNonrecurringBenefits: Long = 0L,
        val workStartDate: String = "",
        val workLeaveDate: String = "",
        val hardship: Boolean = false,
        val active: Boolean = true
    )

    data class Planned(
        val employeeId: Long,
        val name: String,
        val days: Int,
        val dailyWage: Long,
        val benefits: Long,
        val seniorityDaily: Long,
        val maritalAllowance: Long,
        val nonSubjectBenefits: Long,
        val subjectNonrecurringBenefits: Long,
        val workStartDate: String,
        val workLeaveDate: String,
        val hardship: Boolean,
        val completed: Boolean
    )

    data class Plan(
        val rows: List<Planned>,
        val copied: Int,
        val added: Int,
        val skipped: List<String>
    )

    data class Report(
        val newListId: Long,
        val workshopName: String,
        val year: Int,
        val month: Int,
        val plan: Plan,
        val notes: List<String>
    )

    fun nextPeriod(year: Int, month: Int): Pair<Int, Int> = when {
        month !in 1..12 -> throw IllegalArgumentException("ماه نامعتبر است")
        month == 12 -> year + 1 to 1
        else -> year to month + 1
    }

    /**
     * @param target destination period. When it is set, days are capped to the real
     * length of the destination month and the monthly allowances are recalculated in
     * proportion to the worked days.
     */
    fun plan(
        source: List<SourceRow>,
        workshopId: Long,
        workshopEmployees: Map<Long, String>,
        options: Options,
        target: Pair<Int, Int>? = null
    ): Plan {
        val copied = mutableListOf<Planned>()
        val skipped = mutableListOf<String>()
        val targetDays = target?.let { (year, month) -> WorkDetailRules.maxDays(month, year) } ?: 0
        source.forEach { row ->
            when {
                row.workshopId == null || row.workshopId != workshopId || !row.active ->
                    skipped.add(row.name)
                else -> {
                    val rawDays = if (options.days) row.days else 0
                    val days = if (targetDays > 0) rawDays.coerceAtMost(targetDays) else rawDays
                    val wage = if (options.wages) row.dailyWage else 0L
                    val benefits = if (options.wages) row.benefits else 0L
                    val seniority = if (options.allowances) row.seniorityDaily else 0L
                    val marital = prorated(
                        row.maritalAllowance, WorkDetailRules.FULL_MARITAL_ALLOWANCE,
                        days, target, options.allowances
                    )
                    val nonrecurring = prorated(
                        row.subjectNonrecurringBenefits,
                        WorkDetailRules.FULL_SUBJECT_NONRECURRING,
                        days, target, options.allowances
                    )
                    val nonSubject = if (options.allowances) row.nonSubjectBenefits else 0L
                    copied.add(
                        Planned(
                            employeeId = row.employeeId,
                            name = row.name,
                            days = days,
                            dailyWage = wage,
                            benefits = benefits,
                            seniorityDaily = seniority,
                            maritalAllowance = marital,
                            nonSubjectBenefits = nonSubject,
                            subjectNonrecurringBenefits = nonrecurring,
                            workStartDate = row.workStartDate,
                            workLeaveDate = row.workLeaveDate,
                            hardship = options.allowances && row.hardship,
                            completed = days > 0 || wage > 0L || benefits > 0L ||
                                seniority > 0L || marital > 0L || nonSubject > 0L ||
                                nonrecurring > 0L
                        )
                    )
                }
            }
        }
        val present = copied.map { it.employeeId }.toSet()
        val additions = if (!options.addNewEmployees) emptyList() else workshopEmployees
            .filterKeys { it !in present }
            .map { (id, name) ->
                Planned(id, name, 0, 0L, 0L, 0L, 0L, 0L, 0L, "", "", false, false)
            }
        return Plan(copied + additions, copied.size, additions.size, skipped)
    }

    /** Monthly allowances are recalculated for the destination month when it is known. */
    private fun prorated(
        copiedValue: Long,
        fullMonthAmount: Long,
        days: Int,
        target: Pair<Int, Int>?,
        allowances: Boolean
    ): Long = when {
        !allowances -> 0L
        target == null -> copiedValue
        copiedValue <= 0L -> 0L
        else -> WorkDetailRules.prorateMonthlyAmount(
            fullMonthAmount, days, target.second, target.first
        ) ?: 0L
    }

    private data class Header(
        val workshopId: Long,
        val workshopName: String,
        val year: Int,
        val month: Int,
        val contractRow: String,
        val insured: Int,
        val employer: Int,
        val unemployment: Int,
        val confirmed: Boolean
    )

    fun copy(db: SQLiteDatabase, sourceListId: Long, options: Options): Report {
        val header = db.rawQuery(
            """SELECT w.id,w.name,l.year,l.month,l.contract_row,
                      l.insured_rate_bps,l.employer_rate_bps,l.unemployment_rate_bps,l.rates_confirmed
               FROM insurance_lists l JOIN workshops w ON w.id=l.workshop_id WHERE l.id=?""",
            arrayOf(sourceListId.toString())
        ).use { c ->
            if (!c.moveToFirst()) null else Header(
                c.getLong(0), c.getString(1), c.getInt(2), c.getInt(3),
                c.getString(4) ?: "000", c.getInt(5), c.getInt(6), c.getInt(7), c.getInt(8) == 1
            )
        } ?: throw IllegalArgumentException("لیست مبدأ یافت نشد.")

        val (year, month) = nextPeriod(header.year, header.month)
        val duplicated = db.rawQuery(
            "SELECT 1 FROM insurance_lists WHERE workshop_id=? AND year=? AND month=? LIMIT 1",
            arrayOf(header.workshopId.toString(), year.toString(), month.toString())
        ).use { it.moveToFirst() }
        require(!duplicated) {
            "برای دوره ${year}/${month.toString().padStart(2, '0')} این کارگاه از قبل لیست وجود دارد."
        }

        val employees = linkedMapOf<Long, String>()
        db.rawQuery(
            "SELECT id,COALESCE(first_name,''),COALESCE(last_name,''),name FROM employees WHERE workshop_id=? AND active=1",
            arrayOf(header.workshopId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val name = "${c.getString(1)} ${c.getString(2)}".trim()
                employees[c.getLong(0)] = name.ifEmpty { c.getString(3) ?: "" }
            }
        }
        val sourceRows = mutableListOf<SourceRow>()
        db.rawQuery(
            """SELECT e.id,e.workshop_id,COALESCE(e.first_name,''),COALESCE(e.last_name,''),e.name,
                      i.days,i.daily_wage,i.benefits,i.seniority_daily,i.marital_allowance,
                      i.non_subject_benefits,i.hardship_eligible,e.active,
                      i.subject_nonrecurring_benefits,i.work_start_date,i.work_leave_date
               FROM insurance_list_items i JOIN employees e ON e.id=i.employee_id
               WHERE i.list_id=? ORDER BY e.personnel_no,e.id""",
            arrayOf(sourceListId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val name = "${c.getString(2)} ${c.getString(3)}".trim()
                sourceRows.add(
                    SourceRow(
                        employeeId = c.getLong(0),
                        workshopId = if (c.isNull(1)) null else c.getLong(1),
                        name = name.ifEmpty { c.getString(4) ?: "" },
                        days = c.getInt(5), dailyWage = c.getLong(6), benefits = c.getLong(7),
                        seniorityDaily = c.getLong(8), maritalAllowance = c.getLong(9),
                        nonSubjectBenefits = c.getLong(10), hardship = c.getInt(11) == 1,
                        active = c.getInt(12) == 1,
                        subjectNonrecurringBenefits = c.getLong(13),
                        workStartDate = c.getString(14).orEmpty(),
                        workLeaveDate = c.getString(15).orEmpty()
                    )
                )
            }
        }
        val plan = plan(sourceRows, header.workshopId, employees, options, year to month)

        val notes = mutableListOf<String>()
        if (plan.rows.isEmpty()) {
            notes.add("هیچ کارمند فعالی برای انتقال نبود؛ لیست جدید خالی ساخته شد و می‌توانید کارکنان را اضافه کنید.")
        }
        if (plan.skipped.isNotEmpty()) {
            notes.add("${plan.skipped.size} نفر غیرفعال یا خارج از کارگاه منتقل نشدند؛ سوابق قبلی آن‌ها حفظ شده است.")
        }
        if (!options.days) notes.add("روزهای کارکرد منتقل نشد؛ ماه جدید با صفر شروع می‌شود.")
        if (!options.wages) notes.add("دستمزد روزانه و مزایای ماهانه منتقل نشد.")
        if (!options.allowances) notes.add("پایه سنوات، حق تأهل، مزایای غیرمشمول و مشاغل سخت منتقل نشد.")
        else notes.add("حق تأهل و مزایای مشمول ماهانه بر اساس روزهای کارکرد و طول ماه مقصد دوباره محاسبه شد.")
        if (MonthlyInsuranceRules.minimumDailyWage(year) == null) {
            notes.add("قواعد محاسبه سال $year ثبت نشده است؛ محاسبه حق بیمه این دوره انجام نمی‌شود.")
        }

        var newId: Long? = null
        try {
            db.beginTransaction()
            try {
                val next = db.rawQuery(
                    "SELECT COALESCE(MAX(list_number),0)+1 FROM insurance_lists WHERE workshop_id=? AND year=?",
                    arrayOf(header.workshopId.toString(), year.toString())
                ).use { c -> c.moveToFirst(); c.getInt(0) }
                require(next <= 99) { "شماره لیست این سال از ۹۹ بیشتر می‌شود." }
                val values = ContentValues().apply {
                    put("workshop_id", header.workshopId)
                    put("year", year)
                    put("month", month)
                    put("list_number", next)
                    put("contract_row", header.contractRow)
                    put("insured_rate_bps", header.insured)
                    put("employer_rate_bps", header.employer)
                    put("unemployment_rate_bps", header.unemployment)
                    put("rates_confirmed", if (header.confirmed) 1 else 0)
                }
                newId = db.insertOrThrow("insurance_lists", null, values)
                val listId = newId ?: throw IllegalStateException("شناسه لیست جدید ساخته نشد.")
                plan.rows.forEach { row ->
                    val item = ContentValues().apply {
                        put("list_id", listId)
                        put("employee_id", row.employeeId)
                        put("days", row.days)
                        put("daily_wage", row.dailyWage)
                        put("benefits", row.benefits)
                        put("seniority_daily", row.seniorityDaily)
                        put("marital_allowance", row.maritalAllowance)
                        put("non_subject_benefits", row.nonSubjectBenefits)
                        put("subject_nonrecurring_benefits", row.subjectNonrecurringBenefits)
                        put("work_start_date", row.workStartDate)
                        put("work_leave_date", row.workLeaveDate)
                        put("work_detail_completed", if (row.completed) 1 else 0)
                        put("hardship_eligible", if (row.hardship) 1 else 0)
                    }
                    db.insertOrThrow("insurance_list_items", null, item)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (ex: Exception) {
            throw IllegalStateException("انتقال انجام نشد و هیچ تغییری ثبت نگردید: ${ex.message}", ex)
        }
        return Report(
            newListId = newId ?: throw IllegalStateException("لیست جدید ساخته نشد."),
            workshopName = header.workshopName,
            year = year, month = month, plan = plan, notes = notes
        )
    }
}
