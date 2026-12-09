package ir.saba.insurancedisk

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned, incremental and transactional migration of the local SQLite database.
 *
 * Rules implemented here:
 * - Data tables are never rebuilt and rows are never deleted by a migration.
 * - Every new schema version is a separate, ordered [Step]; old steps are not rewritten.
 * - All steps run inside one transaction. A failure rolls the whole migration back and
 *   the previous schema version and data stay usable.
 * - The row count of every data table is compared before and after. A mismatch aborts
 *   the migration instead of silently losing or duplicating records.
 * - Referential integrity is checked (and reported) without deleting orphan records.
 * - The operation and its report are stored in `schema_migrations`.
 *
 * The pre-migration file backup is handled by [MigrationBackup] before the database is
 * opened for writing.
 */
internal object Migrations {
    const val SCHEMA_VERSION = 13
    const val FIRST_VERSION = 1

    const val LEDGER = "schema_migrations"

    val DATA_TABLES = listOf(
        "workshops", "employees", "insurance_lists", "insurance_list_items"
    )

    private val INDEXES = listOf(
        "idx_employees_workshop",
        "idx_employees_national_id",
        "idx_employees_insurance_no",
        "idx_lists_workshop",
        "idx_items_list",
        "idx_items_employee"
    )

    private val REQUIRED_COLUMNS = mapOf(
        "workshops" to listOf(
            "id", "name", "code", "contract_row", "employer", "address", "insurance_rate"
        ),
        "employees" to listOf(
            "id", "workshop_id", "name", "national_id", "insurance_no", "personnel_no",
            "first_name", "last_name", "father_name", "birth_cert_no", "birth_date",
            "issue_city", "gender", "nationality", "job_title", "job_code",
            "hire_date", "end_date", "bank_account", "active"
        ),
        "insurance_lists" to listOf(
            "id", "workshop_id", "year", "month", "list_number", "contract_row",
            "insured_rate_bps", "employer_rate_bps", "unemployment_rate_bps",
            "rates_confirmed", "employer_relief_amount", "employer_relief_reference"
        ),
        "insurance_list_items" to listOf(
            "id", "list_id", "employee_id", "days", "daily_wage", "benefits",
            "seniority_daily", "marital_allowance", "non_subject_benefits",
            "work_detail_completed", "hardship_eligible"
        )
    )

    data class Issue(val code: String, val message: String, val rows: Int)

    data class Report(
        val fromVersion: Int,
        val toVersion: Int,
        val appliedVersions: List<Int>,
        val before: Map<String, Int>,
        val after: Map<String, Int>,
        val issues: List<Issue>,
        val backupPath: String?
    ) {
        val countsPreserved: Boolean get() = before == after
        val relationsOk: Boolean get() = issues.none {
            it.code.startsWith("orphan_") ||
                it.code.startsWith("duplicate_period") ||
                it.code.startsWith("duplicate_item")
        }
    }

    data class Status(
        val version: Int,
        val appliedAt: Long,
        val appVersion: String,
        val backupPath: String,
        val counts: Map<String, Int>,
        val issues: List<Issue>
    )

    class MigrationException(message: String, cause: Throwable? = null) :
        IllegalStateException(message, cause)

    /** One versioned migration. The version is the database version it produces. */
    internal class Step(
        val version: Int,
        val name: String,
        val apply: (SQLiteDatabase) -> Unit
    )

    fun migrate(
        db: SQLiteDatabase,
        fromVersion: Int,
        toVersion: Int = SCHEMA_VERSION,
        now: Long = System.currentTimeMillis(),
        appVersion: String = "",
        backupPath: String? = null
    ): Report = run(db, fromVersion, toVersion, defaultSteps(), now, appVersion, backupPath)

    /**
     * Runs a custom step list. Used by the production migration and by rollback tests;
     * it is internal so a malformed step list cannot be supplied by application code.
     */
    internal fun run(
        db: SQLiteDatabase,
        fromVersion: Int,
        toVersion: Int,
        steps: List<Step>,
        now: Long = System.currentTimeMillis(),
        appVersion: String = "",
        backupPath: String? = null
    ): Report {
        require(FIRST_VERSION <= toVersion && toVersion <= SCHEMA_VERSION) {
            "نسخهٔ مقصد مهاجرت نامعتبر است: $toVersion"
        }
        require(fromVersion in 0..toVersion) {
            "نسخهٔ مبدأ مهاجرت نامعتبر است: $fromVersion"
        }

        if (fromVersion >= toVersion) {
            verifyRequiredSchema(db, toVersion)
            return Report(
                fromVersion, toVersion, emptyList(), counts(db), counts(db),
                detectIssues(db), backupPath
            )
        }

        val before = counts(db)
        val ownTransaction = !db.inTransaction()
        if (ownTransaction) db.beginTransaction()
        try {
            if (!tableExists(db, LEDGER)) createLedger(db)
            val alreadyApplied = appliedVersions(db)
            val done = mutableListOf<Int>()
            steps.asSequence()
                .filter { it.version > fromVersion && it.version <= toVersion }
                .sortedBy { it.version }
                .forEach { step ->
                    if (step.version !in alreadyApplied) {
                        step.apply(db)
                        val afterStep = counts(db)
                        checkCounts(before, afterStep, step.version)
                        record(
                            db, step, fromVersion, before, afterStep,
                            detectIssues(db), now, appVersion, backupPath
                        )
                        done += step.version
                    }
                }
            val after = counts(db)
            checkCounts(before, after, toVersion)
            verifyRequiredSchema(db, toVersion)
            val issues = detectIssues(db)
            if (ownTransaction) db.setTransactionSuccessful()
            return Report(
                fromVersion, toVersion, done, before, after, issues, backupPath
            )
        } catch (error: Exception) {
            val base = buildString {
                append("مهاجرت پایگاه داده انجام نشد و همهٔ تغییرات برگشت داده شد؛ ")
                append("اطلاعات قبلی دست‌نخورده باقی مانده است.")
                if (backupPath != null) {
                    append("\nپشتیبان پیش از مهاجرت: ").append(backupPath)
                }
            }
            throw MigrationException("$base\nعلت: ${error.message ?: error.javaClass.simpleName}", error)
        } finally {
            if (ownTransaction) db.endTransaction()
        }
    }

    /** Called by [MainActivity.Store.onCreate] for a brand-new database. */
    fun onCreate(db: SQLiteDatabase, now: Long = System.currentTimeMillis()) {
        createLedger(db)
        normalizeEmptyValues(db)
        createIndexes(db)
        createIntegrityTriggers(db)
        createV12(db, now)
        createV13(db)
        val current = counts(db)
        val issues = detectIssues(db)
        record(
            db,
            Step(SCHEMA_VERSION, "نصب تازه") { },
            fromVersion = 0,
            before = current,
            after = current,
            issues = issues,
            now = now,
            appVersion = "",
            backupPath = ""
        )
    }

    fun status(db: SQLiteDatabase): Status? {
        if (!tableExists(db, LEDGER)) return null
        return runCatching {
            db.rawQuery(
                """SELECT version,applied_at,app_version,backup_path,after_counts,issues
                   FROM $LEDGER ORDER BY version DESC LIMIT 1""",
                null
            ).use { cursor ->
                if (!cursor.moveToFirst()) return null
                Status(
                    version = cursor.getInt(0),
                    appliedAt = cursor.getLong(1),
                    appVersion = cursor.getString(2).orEmpty(),
                    backupPath = cursor.getString(3).orEmpty(),
                    counts = parseCounts(cursor.getString(4)),
                    issues = parseIssues(cursor.getString(5))
                )
            }
        }.getOrNull()
    }

    internal fun tableExists(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
            arrayOf(table)
        ).use { it.moveToFirst() }

    internal fun indexExists(db: SQLiteDatabase, index: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='index' AND name=? LIMIT 1",
            arrayOf(index)
        ).use { it.moveToFirst() }

    internal fun triggerExists(db: SQLiteDatabase, trigger: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='trigger' AND name=? LIMIT 1",
            arrayOf(trigger)
        ).use { it.moveToFirst() }

    private fun defaultSteps(): List<Step> = listOf(
        Step(
            11,
            "ایندکس‌ها، قیدهای یکپارچگی و عادی‌سازی مقادیر خالی"
        ) { db ->
            normalizeEmptyValues(db)
            createIndexes(db)
            createIntegrityTriggers(db)
        },
        Step(
            12,
            "کارفرما، قواعد سالانه، لاگ حسابرسی، آرشیو ارسال و انتقال کارمند"
        ) { db ->
            createV12(db)
        },
        Step(
            13,
            "تاریخ شروع و ترک کار و مزایای مشمول غیرمستمر ریزکارکرد"
        ) { db ->
            createV13(db)
        }
    )

    /**
     * Version 13 is additive: it only adds columns to `insurance_list_items` and keeps
     * every existing row and value. Old rows get an empty date and a zero allowance.
     */
    internal fun createV13(db: SQLiteDatabase) {
        if (!columnExists(db, "insurance_list_items", "work_start_date")) {
            db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN work_start_date TEXT NOT NULL DEFAULT ''")
        }
        if (!columnExists(db, "insurance_list_items", "work_leave_date")) {
            db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN work_leave_date TEXT NOT NULL DEFAULT ''")
        }
        if (!columnExists(db, "insurance_list_items", "subject_nonrecurring_benefits")) {
            db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN subject_nonrecurring_benefits INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * Version 12 is additive: no existing table is rebuilt and no row is deleted.
     * It adds the employer entity, yearly wage rules, audit trail, immutable
     * submission archive metadata and employee transfer history. Existing workshop
     * employer text is preserved and linked to an employer row with the same name.
     */
    internal fun createV12(db: SQLiteDatabase, now: Long = System.currentTimeMillis()) {
        if (!columnExists(db, "workshops", "employer_id")) {
            db.execSQL("ALTER TABLE workshops ADD COLUMN employer_id INTEGER")
        }
        if (!columnExists(db, "insurance_lists", "checked_at")) {
            db.execSQL("ALTER TABLE insurance_lists ADD COLUMN checked_at INTEGER NOT NULL DEFAULT 0")
        }
        if (!columnExists(db, "insurance_lists", "submitted_at")) {
            db.execSQL("ALTER TABLE insurance_lists ADD COLUMN submitted_at INTEGER NOT NULL DEFAULT 0")
        }
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS employers (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                national_id TEXT NOT NULL DEFAULT '',
                phone TEXT NOT NULL DEFAULT '',
                address TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_employers_name ON employers(name)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS wage_rules (
                year INTEGER PRIMARY KEY,
                minimum_daily_wage INTEGER NOT NULL,
                seniority_daily INTEGER NOT NULL DEFAULT 0,
                marital_allowance INTEGER NOT NULL DEFAULT 0,
                note TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS audit_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                created_at INTEGER NOT NULL,
                action TEXT NOT NULL,
                entity TEXT NOT NULL,
                entity_id INTEGER NOT NULL DEFAULT 0,
                detail TEXT NOT NULL DEFAULT '',
                actor TEXT NOT NULL DEFAULT 'user'
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_log(created_at)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS submissions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                list_id INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                directory TEXT NOT NULL,
                manifest_sha256 TEXT NOT NULL,
                total_subject INTEGER NOT NULL DEFAULT 0,
                total_insured INTEGER NOT NULL DEFAULT 0,
                total_employer INTEGER NOT NULL DEFAULT 0,
                total_payable INTEGER NOT NULL DEFAULT 0,
                files TEXT NOT NULL DEFAULT ''
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_submissions_list ON submissions(list_id)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS employee_transfers (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                employee_id INTEGER NOT NULL,
                from_workshop_id INTEGER,
                to_workshop_id INTEGER NOT NULL,
                effective_date TEXT NOT NULL DEFAULT '',
                reason TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_transfers_employee ON employee_transfers(employee_id)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS app_settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL DEFAULT ''
            )"""
        )
        db.execSQL(
            """INSERT OR IGNORE INTO employers(name,created_at)
               SELECT DISTINCT TRIM(employer),? FROM workshops WHERE TRIM(employer)<>''""",
            arrayOf(now)
        )
        db.execSQL(
            """UPDATE workshops SET employer_id=(
                   SELECT id FROM employers WHERE name=TRIM(workshops.employer) LIMIT 1
               ) WHERE employer_id IS NULL AND TRIM(employer)<>''"""
        )
        db.execSQL(
            """INSERT OR IGNORE INTO wage_rules
                   (year,minimum_daily_wage,seniority_daily,marital_allowance,note,updated_at)
               VALUES (1404,3463656,0,0,'قاعده پیش‌فرض ۱۴۰۴',?)""",
            arrayOf(now)
        )
        db.execSQL(
            """INSERT OR IGNORE INTO wage_rules
                   (year,minimum_daily_wage,seniority_daily,marital_allowance,note,updated_at)
               VALUES (1405,5541850,166667,5000000,'قاعده پیش‌فرض ۱۴۰۵',?)""",
            arrayOf(now)
        )
    }

    private fun createLedger(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS $LEDGER (
                version INTEGER PRIMARY KEY,
                name TEXT NOT NULL DEFAULT '',
                applied_at INTEGER NOT NULL,
                app_version TEXT NOT NULL DEFAULT '',
                from_version INTEGER NOT NULL,
                before_counts TEXT NOT NULL DEFAULT '{}',
                after_counts TEXT NOT NULL DEFAULT '{}',
                issues TEXT NOT NULL DEFAULT '[]',
                backup_path TEXT NOT NULL DEFAULT ''
            )"""
        )
    }

    private fun appliedVersions(db: SQLiteDatabase): Set<Int> =
        db.rawQuery("SELECT version FROM $LEDGER", null).use { cursor ->
            val result = mutableSetOf<Int>()
            while (cursor.moveToNext()) result.add(cursor.getInt(0))
            result
        }

    private fun record(
        db: SQLiteDatabase,
        step: Step,
        fromVersion: Int,
        before: Map<String, Int>,
        after: Map<String, Int>,
        issues: List<Issue>,
        now: Long,
        appVersion: String,
        backupPath: String?
    ) {
        val values = ContentValues().apply {
            put("version", step.version)
            put("name", step.name)
            put("applied_at", now)
            put("app_version", appVersion)
            put("from_version", fromVersion)
            put("before_counts", countsJson(before))
            put("after_counts", countsJson(after))
            put("issues", issuesJson(issues))
            put("backup_path", backupPath.orEmpty())
        }
        db.insertWithOnConflict(LEDGER, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun counts(db: SQLiteDatabase): Map<String, Int> =
        DATA_TABLES.associateWith { table ->
            if (!tableExists(db, table)) 0
            else db.rawQuery("SELECT COUNT(*) FROM $table", null).use {
                if (it.moveToFirst()) it.getInt(0) else 0
            }
        }

    private fun checkCounts(before: Map<String, Int>, after: Map<String, Int>, version: Int) {
        if (before != after) {
            val changes = before.keys.mapNotNull { table ->
                val old = before[table] ?: 0
                val new = after[table] ?: 0
                if (old == new) null else "$table: $old → $new"
            }
            throw MigrationException(
                "تعداد رکوردها در مهاجرت نسخهٔ $version تغییر کرد (${changes.joinToString("، ")}). " +
                    "برای جلوگیری از حذف یا تکرار اطلاعات، مهاجرت متوقف شد."
            )
        }
    }

    private fun verifyRequiredSchema(db: SQLiteDatabase, toVersion: Int) {
        REQUIRED_COLUMNS.forEach { (table, columns) ->
            if (!tableExists(db, table)) {
                throw MigrationException("جدول «$table» در پایگاه دادهٔ ارتقایافته وجود ندارد.")
            }
            val existing = columnNames(db, table)
            columns.forEach { column ->
                if (column !in existing) {
                    throw MigrationException("ستون «$column» در جدول «$table» وجود ندارد.")
                }
            }
        }
        listOf("employers", "wage_rules", "audit_log", "submissions", "employee_transfers", "app_settings").forEach {
            if (!tableExists(db, it)) {
                throw MigrationException("جدول «$it» پس از مهاجرت ساخته نشده است.")
            }
        }
        if (!columnExists(db, "workshops", "employer_id") ||
            !columnExists(db, "insurance_lists", "checked_at")
        ) {
            throw MigrationException("ستون‌های نسخهٔ ۱۲ پس از مهاجرت ساخته نشده‌اند.")
        }
        if (toVersion >= 13 && listOf(
                "work_start_date", "work_leave_date", "subject_nonrecurring_benefits"
            ).any { !columnExists(db, "insurance_list_items", it) }
        ) {
            throw MigrationException("ستون‌های نسخهٔ ۱۳ پس از مهاجرت ساخته نشده‌اند.")
        }
        INDEXES.forEach { index ->
            if (!indexExists(db, index)) {
                throw MigrationException("ایندکس «$index» پس از مهاجرت ساخته نشده است.")
            }
        }
        if (!triggerExists(db, "trg_employee_workshop_insert")) {
            throw MigrationException("قیدهای یکپارچگی پس از مهاجرت ساخته نشده‌اند.")
        }
    }

    private fun columnNames(db: SQLiteDatabase, table: String): Set<String> =
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            val result = mutableSetOf<String>()
            while (cursor.moveToNext()) result.add(cursor.getString(nameIndex))
            result
        }

    private fun columnExists(db: SQLiteDatabase, table: String, column: String): Boolean =
        tableExists(db, table) && column in columnNames(db, table)

    private val TEXT_COLUMNS = mapOf(
        "workshops" to listOf(
            "name", "code", "contract_row", "employer", "address"
        ),
        "employees" to listOf(
            "name", "national_id", "insurance_no", "personnel_no", "first_name",
            "last_name", "father_name", "birth_cert_no", "birth_date", "issue_city",
            "gender", "nationality", "job_title", "job_code", "hire_date", "end_date",
            "bank_account"
        ),
        "insurance_lists" to listOf("contract_row"),
        "insurance_list_items" to emptyList()
    )

    /**
     * Explicit conversion rule for empty values only: a NULL in a text column becomes
     * the empty string, and a NULL flag becomes its documented default. No amount,
     * date or non-empty identity value is modified.
     */
    private fun normalizeEmptyValues(db: SQLiteDatabase) {
        TEXT_COLUMNS.forEach { (table, columns) ->
            columns.forEach { column ->
                if (columnExists(db, table, column)) {
                    db.execSQL("UPDATE $table SET $column='' WHERE $column IS NULL")
                }
            }
        }
        if (columnExists(db, "employees", "active")) {
            db.execSQL("UPDATE employees SET active=1 WHERE active IS NULL")
        }
        if (columnExists(db, "insurance_lists", "rates_confirmed")) {
            db.execSQL("UPDATE insurance_lists SET rates_confirmed=0 WHERE rates_confirmed IS NULL")
        }
        if (columnExists(db, "insurance_list_items", "work_detail_completed")) {
            db.execSQL(
                "UPDATE insurance_list_items SET work_detail_completed=0 " +
                    "WHERE work_detail_completed IS NULL"
            )
        }
        if (columnExists(db, "insurance_list_items", "hardship_eligible")) {
            db.execSQL(
                "UPDATE insurance_list_items SET hardship_eligible=0 " +
                    "WHERE hardship_eligible IS NULL"
            )
        }
    }

    private fun createIndexes(db: SQLiteDatabase) {
        listOf(
            "CREATE INDEX IF NOT EXISTS idx_employees_workshop ON employees(workshop_id)",
            "CREATE INDEX IF NOT EXISTS idx_employees_national_id ON employees(national_id)",
            "CREATE INDEX IF NOT EXISTS idx_employees_insurance_no ON employees(insurance_no)",
            "CREATE INDEX IF NOT EXISTS idx_lists_workshop ON insurance_lists(workshop_id)",
            "CREATE INDEX IF NOT EXISTS idx_items_list ON insurance_list_items(list_id)",
            "CREATE INDEX IF NOT EXISTS idx_items_employee ON insurance_list_items(employee_id)"
        ).forEach { db.execSQL(it) }
    }

    /**
     * Referential integrity without rebuilding any table. The old data is never
     * rewritten; these triggers protect every future write and delete, while the
     * migration itself only reports pre-existing orphans.
     */
    private fun createIntegrityTriggers(db: SQLiteDatabase) {
        val statements = listOf(
            """CREATE TRIGGER IF NOT EXISTS trg_employee_workshop_insert
               BEFORE INSERT ON employees
               WHEN NEW.workshop_id IS NOT NULL
                    AND NOT EXISTS (SELECT 1 FROM workshops WHERE id=NEW.workshop_id)
               BEGIN SELECT RAISE(ABORT, 'کارمند به کارگاه ناموجود اشاره می‌کند'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_employee_workshop_update
               BEFORE UPDATE OF workshop_id ON employees
               WHEN NEW.workshop_id IS NOT NULL
                    AND NOT EXISTS (SELECT 1 FROM workshops WHERE id=NEW.workshop_id)
               BEGIN SELECT RAISE(ABORT, 'کارمند به کارگاه ناموجود اشاره می‌کند'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_list_workshop_insert
               BEFORE INSERT ON insurance_lists
               WHEN NOT EXISTS (SELECT 1 FROM workshops WHERE id=NEW.workshop_id)
               BEGIN SELECT RAISE(ABORT, 'لیست به کارگاه ناموجود اشاره می‌کند'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_list_workshop_update
               BEFORE UPDATE OF workshop_id ON insurance_lists
               WHEN NOT EXISTS (SELECT 1 FROM workshops WHERE id=NEW.workshop_id)
               BEGIN SELECT RAISE(ABORT, 'لیست به کارگاه ناموجود اشاره می‌کند'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_item_list_insert
               BEFORE INSERT ON insurance_list_items
               WHEN NOT EXISTS (SELECT 1 FROM insurance_lists WHERE id=NEW.list_id)
               BEGIN SELECT RAISE(ABORT, 'ریزکارکرد به لیست ناموجود اشاره می‌کند'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_item_list_update
               BEFORE UPDATE OF list_id ON insurance_list_items
               WHEN NOT EXISTS (SELECT 1 FROM insurance_lists WHERE id=NEW.list_id)
               BEGIN SELECT RAISE(ABORT, 'ریزکارکرد به لیست ناموجود اشاره می‌کند'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_item_employee_insert
               BEFORE INSERT ON insurance_list_items
               WHEN NOT EXISTS (SELECT 1 FROM employees WHERE id=NEW.employee_id)
               BEGIN SELECT RAISE(ABORT, 'ریزکارکرد به کارمند ناموجود اشاره می‌کند'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_item_employee_update
               BEFORE UPDATE OF employee_id ON insurance_list_items
               WHEN NOT EXISTS (SELECT 1 FROM employees WHERE id=NEW.employee_id)
               BEGIN SELECT RAISE(ABORT, 'ریزکارکرد به کارمند ناموجود اشاره می‌کند'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_workshop_delete
               BEFORE DELETE ON workshops
               WHEN EXISTS (SELECT 1 FROM employees WHERE workshop_id=OLD.id)
                    OR EXISTS (SELECT 1 FROM insurance_lists WHERE workshop_id=OLD.id)
               BEGIN SELECT RAISE(ABORT, 'کارگاه دارای کارمند یا لیست بیمه است'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_employee_delete
               BEFORE DELETE ON employees
               WHEN EXISTS (SELECT 1 FROM insurance_list_items WHERE employee_id=OLD.id)
               BEGIN SELECT RAISE(ABORT, 'کارمند دارای سابقهٔ ریزکارکرد است'); END""",
            """CREATE TRIGGER IF NOT EXISTS trg_list_delete
               BEFORE DELETE ON insurance_lists
               WHEN EXISTS (SELECT 1 FROM insurance_list_items WHERE list_id=OLD.id)
               BEGIN SELECT RAISE(ABORT, 'لیست دارای ریزکارکرد است'); END"""
        )
        statements.forEach { db.execSQL(it) }
    }

    private fun detectIssues(db: SQLiteDatabase): List<Issue> {
        fun issue(code: String, message: String, sql: String): Issue =
            Issue(code, message, safeCount(db, sql))

        val issues = mutableListOf<Issue>()
        if (hasTables(db, "employees", "workshops")) {
            issues += issue(
                "orphan_employee_workshop",
                "کارمند با کارگاه ناموجود",
                """SELECT COUNT(*) FROM employees e
                   LEFT JOIN workshops w ON w.id=e.workshop_id
                   WHERE e.workshop_id IS NOT NULL AND w.id IS NULL"""
            )
        }
        if (hasTables(db, "insurance_lists", "workshops")) {
            issues += issue(
                "orphan_list_workshop",
                "لیست با کارگاه ناموجود",
                """SELECT COUNT(*) FROM insurance_lists l
                   LEFT JOIN workshops w ON w.id=l.workshop_id
                   WHERE w.id IS NULL"""
            )
        }
        if (hasTables(db, "insurance_list_items", "insurance_lists", "employees")) {
            issues += issue(
                "orphan_item_list",
                "ریزکارکرد با لیست ناموجود",
                """SELECT COUNT(*) FROM insurance_list_items i
                   LEFT JOIN insurance_lists l ON l.id=i.list_id
                   WHERE l.id IS NULL"""
            )
            issues += issue(
                "orphan_item_employee",
                "ریزکارکرد با کارمند ناموجود",
                """SELECT COUNT(*) FROM insurance_list_items i
                   LEFT JOIN employees e ON e.id=i.employee_id
                   WHERE e.id IS NULL"""
            )
        }
        if (hasTables(db, "employees") && columnExists(db, "employees", "national_id")) {
            issues += issue(
                "duplicate_national_id",
                "کد ملی تکراری",
                """SELECT COALESCE(SUM(n-1),0) FROM (
                       SELECT COUNT(*) AS n FROM employees
                       WHERE national_id<>'' GROUP BY national_id HAVING n>1
                   )"""
            )
        }
        if (hasTables(db, "employees") && columnExists(db, "employees", "insurance_no")) {
            issues += issue(
                "duplicate_insurance_no",
                "شماره بیمه تکراری",
                """SELECT COALESCE(SUM(n-1),0) FROM (
                       SELECT COUNT(*) AS n FROM employees
                       WHERE insurance_no<>'' GROUP BY insurance_no HAVING n>1
                   )"""
            )
        }
        if (hasTables(db, "insurance_lists")) {
            issues += issue(
                "duplicate_period",
                "دورهٔ بیمهٔ تکراری برای یک کارگاه",
                """SELECT COALESCE(SUM(n-1),0) FROM (
                       SELECT COUNT(*) AS n FROM insurance_lists
                       GROUP BY workshop_id,year,month HAVING n>1
                   )"""
            )
            issues += issue(
                "invalid_month",
                "ماه دورهٔ خارج از ۱ تا ۱۲",
                "SELECT COUNT(*) FROM insurance_lists WHERE month<1 OR month>12"
            )
        }
        if (hasTables(db, "insurance_list_items")) {
            issues += issue(
                "duplicate_item",
                "ریزکارکرد تکراری برای یک نفر در یک لیست",
                """SELECT COALESCE(SUM(n-1),0) FROM (
                       SELECT COUNT(*) AS n FROM insurance_list_items
                       GROUP BY list_id,employee_id HAVING n>1
                   )"""
            )
            issues += issue(
                "invalid_days",
                "روز کارکرد منفی یا بیش از ۳۱",
                "SELECT COUNT(*) FROM insurance_list_items WHERE days<0 OR days>31"
            )
            issues += issue(
                "negative_amount",
                "مبلغ منفی در ریزکارکرد",
                """SELECT COUNT(*) FROM insurance_list_items
                   WHERE daily_wage<0 OR benefits<0 OR seniority_daily<0
                      OR marital_allowance<0 OR non_subject_benefits<0"""
            )
            if (columnExists(db, "insurance_list_items", "work_detail_completed")) {
                issues += issue(
                    "invalid_flag",
                    "مقدار نامعتبر در وضعیت تکمیل ریزکارکرد",
                    """SELECT COUNT(*) FROM insurance_list_items
                       WHERE work_detail_completed NOT IN (0,1)"""
                )
            }
        }
        if (hasTables(db, "employees") && columnExists(db, "employees", "active")) {
            issues += issue(
                "invalid_flag",
                "مقدار نامعتبر در وضعیت فعال کارمند",
                "SELECT COUNT(*) FROM employees WHERE active NOT IN (0,1)"
            )
        }
        if (hasTables(db, "workshops") && columnExists(db, "workshops", "insurance_rate")) {
            issues += issue(
                "invalid_rate",
                "نرخ بیمهٔ کارگاه خارج از محدودهٔ ۰ تا ۱۰۰",
                "SELECT COUNT(*) FROM workshops WHERE insurance_rate<0 OR insurance_rate>100"
            )
        }
        return issues.filter { it.rows > 0 }
    }

    private fun hasTables(db: SQLiteDatabase, vararg tables: String): Boolean =
        tables.all { tableExists(db, it) }

    private fun safeCount(db: SQLiteDatabase, sql: String): Int = runCatching {
        db.rawQuery(sql, null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }.getOrDefault(0)

    private fun countsJson(counts: Map<String, Int>): String =
        JSONObject().apply {
            counts.forEach { (table, value) -> put(table, value) }
        }.toString()

    private fun issuesJson(issues: List<Issue>): String =
        JSONArray().apply {
            issues.forEach { issue ->
                put(
                    JSONObject()
                        .put("code", issue.code)
                        .put("message", issue.message)
                        .put("rows", issue.rows)
                )
            }
        }.toString()

    private fun parseCounts(value: String?): Map<String, Int> {
        if (value.isNullOrBlank()) return emptyMap()
        return runCatching {
            val json = JSONObject(value)
            DATA_TABLES.associateWith { json.optInt(it, 0) }
        }.getOrDefault(emptyMap())
    }

    private fun parseIssues(value: String?): List<Issue> {
        if (value.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(value)
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                Issue(
                    item.optString("code"),
                    item.optString("message"),
                    item.optInt("rows")
                )
            }
        }.getOrDefault(emptyList())
    }
}
