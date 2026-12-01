package ir.saba.insurancedisk

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Append-only audit trail for changes to money, identity and archive records.
 * A failure to write the log never blocks the user's main operation, but is
 * exposed by the audit screen so it is not silently ignored forever.
 */
internal object AuditLog {
    data class Entry(
        val id: Long,
        val createdAt: Long,
        val action: String,
        val entity: String,
        val entityId: Long,
        val detail: String,
        val actor: String
    )

    private val actionNames = mapOf(
        "create" to "ایجاد",
        "update" to "ویرایش",
        "delete" to "حذف",
        "restore" to "بازیابی",
        "transfer" to "انتقال",
        "submit" to "ثبت ارسال",
        "check" to "کنترل"
    )

    private val entityNames = mapOf(
        "workshops" to "کارگاه",
        "employees" to "کارمند",
        "insurance_lists" to "لیست ماهانه",
        "insurance_list_items" to "ریزکارکرد",
        "employers" to "کارفرما",
        "wage_rules" to "قواعد سالانه",
        "submissions" to "بسته ارسال",
        "backup" to "پشتیبان"
    )

    fun write(
        db: SQLiteDatabase,
        action: String,
        entity: String,
        entityId: Long = 0L,
        detail: String = "",
        actor: String = "user",
        now: Long = System.currentTimeMillis()
    ) {
        if (!Migrations.tableExists(db, "audit_log")) return
        runCatching {
            db.insertOrThrow(
                "audit_log",
                null,
                ContentValues().apply {
                    put("created_at", now)
                    put("action", action)
                    put("entity", entity)
                    put("entity_id", entityId)
                    put("detail", detail.take(2000))
                    put("actor", actor.take(80))
                }
            )
        }
    }

    fun entries(db: SQLiteDatabase, limit: Int = 300, query: String = ""): List<Entry> {
        if (!Migrations.tableExists(db, "audit_log")) return emptyList()
        val needle = EmployeeRules.normalizeDigits(query.trim())
        val result = mutableListOf<Entry>()
        db.rawQuery(
            "SELECT id,created_at,action,entity,entity_id,detail,actor " +
                "FROM audit_log ORDER BY created_at DESC,id DESC LIMIT ?",
            arrayOf(limit.coerceIn(1, 2000).toString())
        ).use { c ->
            while (c.moveToNext()) {
                val entry = Entry(
                    c.getLong(0), c.getLong(1), c.getString(2) ?: "",
                    c.getString(3) ?: "", c.getLong(4), c.getString(5) ?: "",
                    c.getString(6) ?: ""
                )
                if (needle.isNotEmpty()) {
                    val haystack = "${entry.detail} ${entry.action} ${entry.entity} ${entry.entityId}"
                    if (!haystack.contains(needle, ignoreCase = true)) continue
                }
                result.add(entry)
            }
        }
        return result
    }

    fun actionName(action: String): String = actionNames[action] ?: action

    fun entityName(entity: String): String = entityNames[entity] ?: entity

    fun time(value: Long): String =
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(value))

    fun asText(db: SQLiteDatabase, limit: Int = 500): String = buildString {
        appendLine("سورا — گزارش لاگ حسابرسی")
        appendLine("تعداد رکورد: ${entries(db, limit).size}")
        appendLine()
        entries(db, limit).forEach { entry ->
            appendLine(
                "${time(entry.createdAt)} | ${actionName(entry.action)} | " +
                    "${entityName(entry.entity)} #${entry.entityId} | ${entry.detail}"
            )
        }
    }
}
