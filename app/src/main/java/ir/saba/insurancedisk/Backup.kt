package ir.saba.insurancedisk

import android.database.sqlite.SQLiteDatabase
import android.content.ContentValues
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Logical backup and restore of the whole application data (spec §13).
 *
 * A backup is a self-describing JSON document that stores every table row as text,
 * so it survives schema-compatible upgrades and can be validated before anything is
 * overwritten. Restoring is one transaction: either the whole backup is applied or
 * the current data stays untouched. Callers receive a safety copy of the data that
 * existed before the restore.
 */
internal object Backup {
    const val FORMAT = 1
    const val EXTENSION = "surabackup"

    private val tables = listOf(
        "workshops", "employees", "insurance_lists", "insurance_list_items"
    )

    /** Tables added after format 1. Older backup files simply omit them. */
    private val optionalTables = listOf(
        "employers", "wage_rules", "employee_transfers", "submissions",
        "audit_log", "app_settings"
    )

    private val allTables = tables + optionalTables

    data class Meta(
        val createdAt: Long,
        val dbVersion: Int,
        val counts: Map<String, Int>
    )

    data class Snapshot(val meta: Meta, val bytes: ByteArray)

    data class RestoreReport(val counts: Map<String, Int>, val safetyCopy: ByteArray)

    fun fileName(now: Long = System.currentTimeMillis()): String {
        val calendar = java.util.Calendar.getInstance().apply { timeInMillis = now }
        return String.format(
            Locale.US, "Sura-Backup-%04d%02d%02d-%02d%02d.%s",
            calendar.get(java.util.Calendar.YEAR),
            calendar.get(java.util.Calendar.MONTH) + 1,
            calendar.get(java.util.Calendar.DAY_OF_MONTH),
            calendar.get(java.util.Calendar.HOUR_OF_DAY),
            calendar.get(java.util.Calendar.MINUTE),
            EXTENSION
        )
    }

    fun create(db: SQLiteDatabase, dbVersion: Int, now: Long = System.currentTimeMillis()): Snapshot {
        val tablesJson = JSONObject()
        val counts = linkedMapOf<String, Int>()
        allTables.forEach { table ->
            if (!Migrations.tableExists(db, table)) return@forEach
            val rows = JSONArray()
            val order = when (table) {
                "wage_rules" -> "year"
                "app_settings" -> "key"
                else -> "id"
            }
            db.rawQuery("SELECT * FROM $table ORDER BY $order", null).use { cursor ->
                val columns = cursor.columnNames
                while (cursor.moveToNext()) {
                    val row = JSONObject()
                    columns.forEachIndexed { index, column ->
                        if (!cursor.isNull(index)) row.put(column, cursor.getString(index))
                    }
                    rows.put(row)
                }
            }
            tablesJson.put(table, rows)
            counts[table] = rows.length()
        }
        val root = JSONObject().apply {
            put("app", "sura-insurance-disk")
            put("format", FORMAT)
            put("createdAt", now)
            put("dbVersion", dbVersion)
            put("counts", JSONObject(counts))
            put("tables", tablesJson)
        }
        val meta = Meta(now, dbVersion, counts)
        return Snapshot(meta, root.toString().toByteArray(Charsets.UTF_8))
    }

    /** Parses and validates a backup without touching the database. */
    fun validate(bytes: ByteArray): Meta {
        require(bytes.isNotEmpty()) { "فایل پشتیبان خالی است." }
        val text = bytes.toString(Charsets.UTF_8)
        val root = runCatching { JSONObject(text) }
            .getOrElse { throw IllegalArgumentException("فایل پشتیبان معتبر نیست یا خراب شده است.") }
        require(root.optString("app") == "sura-insurance-disk") {
            "این فایل، پشتیبان برنامهٔ سورا نیست."
        }
        require(root.optInt("format", 0) == FORMAT) {
            "نسخهٔ فایل پشتیبان با این نسخه از برنامه سازگار نیست."
        }
        val tablesJson = root.optJSONObject("tables")
            ?: throw IllegalArgumentException("ساختار فایل پشتیبان ناقص است.")
        val counts = linkedMapOf<String, Int>()
        tables.forEach { table ->
            val rows = tablesJson.optJSONArray(table)
                ?: throw IllegalArgumentException("جدول «$table» در فایل پشتیبان وجود ندارد.")
            counts[table] = rows.length()
        }
        optionalTables.forEach { table ->
            tablesJson.optJSONArray(table)?.let { counts[table] = it.length() }
        }

        val workshopIds = ids(tablesJson, "workshops")
        val employeeIds = ids(tablesJson, "employees")
        val listIds = ids(tablesJson, "insurance_lists")
        val employerIds = tablesJson.optJSONArray("employers")?.let { ids(tablesJson, "employers") }
            ?: emptySet()
        tablesJson.getJSONArray("workshops").let { rows ->
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val employer = row.optString("employer_id")
                if (employer.isNotEmpty() && employer.toLongOrNull() !in employerIds) {
                    throw IllegalArgumentException(
                        "کارگاه ردیف ${index + 1} به کارفرمایی اشاره می‌کند که در پشتیبان نیست."
                    )
                }
            }
        }
        tablesJson.getJSONArray("employees").let { rows ->
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val workshop = row.optString("workshop_id")
                if (workshop.isNotEmpty() && workshop.toLongOrNull() !in workshopIds) {
                    throw IllegalArgumentException("کارمند ردیف ${index + 1} به کارگاهی اشاره می‌کند که در پشتیبان نیست.")
                }
            }
        }
        tablesJson.getJSONArray("insurance_lists").let { rows ->
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val workshop = row.optString("workshop_id").toLongOrNull()
                if (workshop == null || workshop !in workshopIds) {
                    throw IllegalArgumentException("لیست ردیف ${index + 1} به کارگاهی اشاره می‌کند که در پشتیبان نیست.")
                }
            }
        }
        tablesJson.getJSONArray("insurance_list_items").let { rows ->
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val list = row.optString("list_id").toLongOrNull()
                val employee = row.optString("employee_id").toLongOrNull()
                if (list == null || list !in listIds) {
                    throw IllegalArgumentException("ریزکارکرد ردیف ${index + 1} به لیستی اشاره می‌کند که در پشتیبان نیست.")
                }
                if (employee == null || employee !in employeeIds) {
                    throw IllegalArgumentException("ریزکارکرد ردیف ${index + 1} به کارمندی اشاره می‌کند که در پشتیبان نیست.")
                }
            }
        }

        return Meta(
            createdAt = root.optLong("createdAt", 0L),
            dbVersion = root.optInt("dbVersion", 0),
            counts = counts
        )
    }

    /** Replaces all data with the backup inside one transaction. */
    fun restore(db: SQLiteDatabase, bytes: ByteArray, dbVersion: Int): RestoreReport {
        validate(bytes)
        val safety = create(db, dbVersion)
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        val tablesJson = root.getJSONObject("tables")
        db.beginTransaction()
        try {
            val presentOptional = optionalTables.filter { tablesJson.has(it) }
            (presentOptional + tables).asReversed().forEach { table ->
                if (Migrations.tableExists(db, table)) db.delete(table, null, null)
            }
            val ordered = listOf("employers") + tables + (presentOptional - "employers")
            ordered.filter { tablesJson.has(it) }.forEach { table ->
                val rows = tablesJson.getJSONArray(table)
                val types = columnTypes(db, table)
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONObject(index)
                    val values = ContentValues()
                    row.keys().forEach { column ->
                        if (!types.containsKey(column)) return@forEach
                        val raw = row.optString(column)
                        putTyped(values, column, raw, types[column].orEmpty())
                    }
                    if (db.insertOrThrow(table, null, values) < 0L) {
                        throw IllegalStateException("نوشتن جدول «$table» در بازیابی انجام نشد.")
                    }
                }
            }
            db.setTransactionSuccessful()
        } catch (error: Exception) {
            throw IllegalArgumentException(
                "بازیابی انجام نشد و اطلاعات قبلی دست‌نخورده ماند: ${error.message ?: "خطای پایگاه داده"}",
                error
            )
        } finally {
            db.endTransaction()
        }
        return RestoreReport(validate(bytes).counts, safety.bytes)
    }

    private fun ids(tablesJson: JSONObject, table: String): Set<Long> {
        val rows = tablesJson.getJSONArray(table)
        val result = mutableSetOf<Long>()
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            val id = row.optString("id").toLongOrNull()
                ?: throw IllegalArgumentException("ردیف ${index + 1} جدول «$table» شناسهٔ معتبر ندارد.")
            require(result.add(id)) { "شناسهٔ تکراری $id در جدول «$table» فایل پشتیبان وجود دارد." }
        }
        return result
    }

    private fun columnTypes(db: SQLiteDatabase, table: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            val typeIndex = cursor.getColumnIndex("type")
            while (cursor.moveToNext()) {
                result[cursor.getString(nameIndex)] = cursor.getString(typeIndex) ?: ""
            }
        }
        return result
    }

    private fun putTyped(values: ContentValues, column: String, raw: String, type: String) {
        val upper = type.uppercase(Locale.US)
        when {
            upper.contains("INT") -> values.put(column, raw.toLongOrNull())
            upper.contains("REAL") || upper.contains("FLOA") || upper.contains("DOUB") ->
                values.put(column, raw.toDoubleOrNull())
            else -> values.put(column, raw)
        }
    }
}
