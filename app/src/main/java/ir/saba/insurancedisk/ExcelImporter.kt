package ir.saba.insurancedisk

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/**
 * Writes validated Excel rows into one monthly list and the employee files.
 *
 * All rows are written in a single transaction: a failure leaves both the list and
 * the employee files untouched. Existing employee identity data is never replaced;
 * only empty fields are filled from the file.
 */
internal object ExcelImporter {
    data class Report(val created: Int, val updated: Int, val items: Int)

    fun apply(db: SQLiteDatabase, listId: Long, rows: List<ImportRow>): Report {
        require(rows.isNotEmpty()) { "ردیفی برای ثبت وجود ندارد." }
        val workshopId = db.rawQuery(
            "SELECT workshop_id FROM insurance_lists WHERE id=?",
            arrayOf(listId.toString())
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            ?: throw IllegalArgumentException("لیست ماهانه انتخاب‌شده یافت نشد.")

        var created = 0
        var updated = 0
        var items = 0
        try {
            db.beginTransaction()
            try {
                rows.forEach { row ->
                    val existing = db.rawQuery(
                        "SELECT id FROM employees WHERE workshop_id=? AND national_id=? LIMIT 1",
                        arrayOf(workshopId.toString(), row.nationalId)
                    ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                    val employeeId = existing ?: insertEmployee(db, workshopId, row)
                    if (existing != null) {
                        updated++
                        fillMissing(db, existing, row)
                    } else {
                        created++
                    }
                    val itemId = db.rawQuery(
                        "SELECT id FROM insurance_list_items WHERE list_id=? AND employee_id=? LIMIT 1",
                        arrayOf(listId.toString(), employeeId.toString())
                    ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                    val values = ContentValues().apply {
                        put("list_id", listId)
                        put("employee_id", employeeId)
                        put("days", row.days)
                        put("daily_wage", row.dailyWage)
                        put("benefits", row.benefits)
                        put("seniority_daily", row.seniority)
                        put("marital_allowance", row.marital)
                        put("non_subject_benefits", row.nonSubject)
                        put("work_detail_completed", 1)
                    }
                    if (itemId == null) db.insertOrThrow("insurance_list_items", null, values)
                    else db.update(
                        "insurance_list_items", values, "id=?",
                        arrayOf(itemId.toString())
                    )
                    items++
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (ex: Exception) {
            throw IllegalStateException("ورود اطلاعات انجام نشد و هیچ تغییری ثبت نگردید: ${ex.message}", ex)
        }
        return Report(created, updated, items)
    }

    private fun insertEmployee(db: SQLiteDatabase, workshopId: Long, row: ImportRow): Long {
        val nextPersonnel = db.rawQuery(
            "SELECT COALESCE(MAX(CAST(personnel_no AS INTEGER)),0)+1 FROM employees WHERE workshop_id=?",
            arrayOf(workshopId.toString())
        ).use { c -> c.moveToFirst(); c.getInt(0) }
        val personnel = row.personnelNo.ifBlank { nextPersonnel.toString().padStart(6, '0') }
        val values = ContentValues().apply {
            put("workshop_id", workshopId)
            put("name", row.fullName)
            put("national_id", row.nationalId)
            put("insurance_no", row.insuranceNo)
            put("personnel_no", personnel)
            put("first_name", row.firstName)
            put("last_name", row.lastName)
            put("father_name", row.fatherName)
            put("birth_date", row.birthDate)
            put("gender", row.gender)
            put("job_title", row.jobTitle)
            put("job_code", row.jobCode)
        }
        return db.insertOrThrow("employees", null, values)
    }

    private fun fillMissing(db: SQLiteDatabase, employeeId: Long, row: ImportRow) {
        val current = db.rawQuery(
            """SELECT insurance_no,first_name,last_name,father_name,birth_date,
                      gender,job_title,job_code,personnel_no FROM employees WHERE id=?""",
            arrayOf(employeeId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return
            (0 until 9).map { c.getString(it) ?: "" }
        }
        val values = ContentValues()
        fun keep(index: Int, incoming: String, column: String) {
            if (current[index].isBlank() && incoming.isNotBlank()) values.put(column, incoming)
        }
        keep(0, row.insuranceNo, "insurance_no")
        keep(1, row.firstName, "first_name")
        keep(2, row.lastName, "last_name")
        keep(3, row.fatherName, "father_name")
        keep(4, row.birthDate, "birth_date")
        keep(5, row.gender, "gender")
        keep(6, row.jobTitle, "job_title")
        keep(7, row.jobCode, "job_code")
        keep(8, row.personnelNo, "personnel_no")
        if (values.size() > 0) db.update("employees", values, "id=?", arrayOf(employeeId.toString()))
    }
}
