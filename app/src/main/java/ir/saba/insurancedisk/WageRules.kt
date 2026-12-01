package ir.saba.insurancedisk

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.util.concurrent.ConcurrentHashMap

/**
 * Yearly statutory wage rules. The 1404/1405 values are the defaults shipped with
 * the app; any later year (including 1406) is stored in the database and can be
 * entered as soon as the official figure is announced, without a new APK.
 *
 * Loading is explicit so the calculation engine stays deterministic in tests until
 * a database actually provides overrides.
 */
internal object WageRules {
    data class Rule(
        val year: Int,
        val minimumDailyWage: Long,
        val seniorityDaily: Long,
        val maritalAllowance: Long,
        val note: String,
        val updatedAt: Long
    )

    private val overrides = ConcurrentHashMap<Int, Long>()

    fun defaultMinimum(year: Int): Long? = when (year) {
        1404 -> 3_463_656L
        1405 -> 5_541_850L
        else -> null
    }

    fun minimum(year: Int): Long? = overrides[year] ?: defaultMinimum(year)

    fun hasOfficialRule(year: Int): Boolean = minimum(year) != null

    /** Called after the database is open (and after a restore) to apply overrides. */
    fun load(db: SQLiteDatabase) {
        overrides.clear()
        if (!Migrations.tableExists(db, "wage_rules")) return
        db.rawQuery("SELECT year,minimum_daily_wage FROM wage_rules", null).use { c ->
            while (c.moveToNext()) {
                val year = c.getInt(0)
                val value = c.getLong(1)
                if (year in 1300..1500 && value > 0L) overrides[year] = value
            }
        }
    }

    fun rules(db: SQLiteDatabase): List<Rule> {
        if (!Migrations.tableExists(db, "wage_rules")) return emptyList()
        val result = mutableListOf<Rule>()
        db.rawQuery(
            "SELECT year,minimum_daily_wage,seniority_daily,marital_allowance,note,updated_at " +
                "FROM wage_rules ORDER BY year",
            null
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    Rule(
                        c.getInt(0), c.getLong(1), c.getLong(2), c.getLong(3),
                        c.getString(4) ?: "", c.getLong(5)
                    )
                )
            }
        }
        return result
    }

    fun save(
        db: SQLiteDatabase,
        year: Int,
        minimumDailyWage: Long,
        seniorityDaily: Long,
        maritalAllowance: Long,
        note: String,
        now: Long = System.currentTimeMillis()
    ): Rule {
        require(year in 1400..1500) { "سال باید چهاررقمی و بین ۱۴۰۰ تا ۱۵۰۰ باشد." }
        require(minimumDailyWage > 0L) { "حداقل دستمزد روزانه باید بزرگ‌تر از صفر باشد." }
        require(seniorityDaily >= 0L && maritalAllowance >= 0L) {
            "پایه سنوات و حق تأهل نمی‌توانند منفی باشند."
        }
        val values = ContentValues().apply {
            put("year", year)
            put("minimum_daily_wage", minimumDailyWage)
            put("seniority_daily", seniorityDaily)
            put("marital_allowance", maritalAllowance)
            put("note", note.trim())
            put("updated_at", now)
        }
        db.insertWithOnConflict("wage_rules", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        overrides[year] = minimumDailyWage
        AuditLog.write(
            db, "update", "wage_rules", year.toLong(),
            "حداقل دستمزد روزانه $minimumDailyWage ریال ثبت شد"
        )
        return Rule(year, minimumDailyWage, seniorityDaily, maritalAllowance, note.trim(), now)
    }

    fun delete(db: SQLiteDatabase, year: Int) {
        require(year != 1404 && year != 1405) {
            "قواعد پایهٔ ۱۴۰۴ و ۱۴۰۵ قابل حذف نیستند."
        }
        db.delete("wage_rules", "year=?", arrayOf(year.toString()))
        overrides.remove(year)
        AuditLog.write(db, "delete", "wage_rules", year.toLong(), "قاعده سال حذف شد")
    }

    /** Test helper: forget database overrides without touching the file. */
    internal fun resetForTests() = overrides.clear()
}
