package ir.saba.insurancedisk

import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * End-to-end migration tests against real SQLite files.
 *
 * Each legacy version is built with the schema that shipped at that time, populated
 * with rows, and then opened through the production [MainActivity.Store] path. That
 * exercises the same pre-migration backup and onUpgrade code the app uses.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MigrationTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private data class Seed(
        val workshopId: Long,
        val employeeId: Long,
        val listId: Long?,
        val itemId: Long?
    )

    @Before fun cleanBefore() = clean()

    @After fun cleanAfter() = clean()

    private fun clean() {
        context.deleteDatabase("insurance.db")
        context.deleteDatabase("restored.db")
        MigrationBackup.backupDirectory(context).deleteRecursively()
    }

    @Test
    fun upgradesEverySupportedLegacyVersionWithoutLosingRows() {
        for (version in 1..10) {
            clean()
            createLegacy(version)
            val store = MainActivity.Store(context)
            val db = store.writableDatabase
            try {
                assertEquals("نسخهٔ پایگاه داده پس از مهاجرت",
                    Migrations.SCHEMA_VERSION, db.version)
                assertEquals(1, count(db, "workshops"))
                assertEquals(1, count(db, "employees"))
                val expectedLists = if (version >= 4) 1 else 0
                assertEquals(expectedLists, count(db, "insurance_lists"))
                assertEquals(expectedLists, count(db, "insurance_list_items"))
                assertEquals("کارگاه نمونه", text(db, "SELECT name FROM workshops LIMIT 1"))
                assertEquals(
                    "0499370899",
                    text(db, "SELECT national_id FROM employees LIMIT 1")
                )
                assertTrue(Migrations.indexExists(db, "idx_employees_workshop"))
                assertTrue(Migrations.triggerExists(db, "trg_employee_workshop_insert"))
                val status = Migrations.status(db)
                assertNotNull("گزارش مهاجرت ثبت نشد", status)
                assertEquals(Migrations.SCHEMA_VERSION, status!!.version)
                assertEquals(1, status.counts["workshops"])

                val backups = MigrationBackup.backupDirectory(context)
                    .listFiles { file -> file.name.endsWith(".db") }
                    .orEmpty()
                assertEquals("برای نسخهٔ $version پشتیبان ساخته نشد", 1, backups.size)
                SQLiteDatabase.openDatabase(
                    backups[0].path, null, SQLiteDatabase.OPEN_READONLY
                ).use { backup ->
                    assertEquals(version, backup.version)
                    assertEquals(1, count(backup, "workshops"))
                    assertEquals(expectedLists, count(backup, "insurance_lists"))
                }
            } finally {
                store.close()
            }
        }
    }

    @Test
    fun versionThirteenKeepsOldRowsAndAddsWorkDetailColumns() {
        clean()
        createLegacy(10)
        val db = SQLiteDatabase.openDatabase(
            context.getDatabasePath("insurance.db").path, null, SQLiteDatabase.OPEN_READWRITE
        )
        try {
            val before = db.rawQuery(
                "SELECT days,daily_wage,benefits FROM insurance_list_items", null
            ).use { c ->
                assertTrue(c.moveToFirst())
                Triple(c.getInt(0), c.getLong(1), c.getLong(2))
            }
            val report = Migrations.migrate(db, 10, Migrations.SCHEMA_VERSION)
            assertTrue(report.appliedVersions.contains(13))
            assertTrue(report.countsPreserved)
            val columns = db.rawQuery("PRAGMA table_info(insurance_list_items)", null)
                .use { c ->
                    val names = mutableSetOf<String>()
                    while (c.moveToNext()) names.add(c.getString(c.getColumnIndex("name")))
                    names
                }
            assertTrue("work_start_date" in columns)
            assertTrue("work_leave_date" in columns)
            assertTrue("subject_nonrecurring_benefits" in columns)
            db.rawQuery(
                """SELECT days,daily_wage,benefits,subject_nonrecurring_benefits,work_start_date
                   FROM insurance_list_items""",
                null
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(before.first, c.getInt(0))
                assertEquals(before.second, c.getLong(1))
                assertEquals(before.third, c.getLong(2))
                assertEquals(0L, c.getLong(3))
                assertEquals("", c.getString(4))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun rerunningMigrationIsIdempotent() {
        clean()
        createLegacy(10)
        val db = SQLiteDatabase.openDatabase(
            context.getDatabasePath("insurance.db").path, null, SQLiteDatabase.OPEN_READWRITE
        )
        try {
            val first = Migrations.migrate(db, 10, 12)
            assertTrue(first.appliedVersions.contains(11))
            assertTrue(first.appliedVersions.contains(12))

            val second = Migrations.migrate(db, 10, 12)
            assertTrue("اجرای دوباره نباید مرحله‌ای اعمال کند", second.appliedVersions.isEmpty())
            assertEquals(first.before, second.before)
            assertEquals(2, count(db, Migrations.LEDGER))
            assertEquals(1, count(db, "workshops"))
        } finally {
            db.close()
        }
    }

    @Test
    fun failedStepRollsBackSchemaAndData() {
        clean()
        createLegacy(10)
        val db = SQLiteDatabase.openDatabase(
            context.getDatabasePath("insurance.db").path, null, SQLiteDatabase.OPEN_READWRITE
        )
        try {
            val failing = Migrations.Step(12, "test failure") { database ->
                database.execSQL("CREATE INDEX idx_should_rollback ON workshops(code)")
                throw IllegalStateException("boom")
            }
            assertThrows(Migrations.MigrationException::class.java) {
                Migrations.run(db, 10, 12, listOf(failing))
            }
            assertFalse(Migrations.indexExists(db, "idx_should_rollback"))
            assertFalse(Migrations.tableExists(db, Migrations.LEDGER))
            assertEquals(1, count(db, "workshops"))
            assertEquals(10, db.version)
        } finally {
            db.close()
        }
    }

    @Test
    fun reportsOrphansWithoutDeletingThemAndBlocksNewOnes() {
        clean()
        val seed = createLegacy(10, seed = false, orphan = true)
        val db = SQLiteDatabase.openDatabase(
            context.getDatabasePath("insurance.db").path, null, SQLiteDatabase.OPEN_READWRITE
        )
        try {
            val report = Migrations.migrate(db, 10, 12)
            val orphanEmployee = report.issues.firstOrNull {
                it.code == "orphan_employee_workshop"
            }
            assertNotNull("کارمند بدون کارگاه گزارش نشد", orphanEmployee)
            assertEquals(1, orphanEmployee!!.rows)
            assertFalse(report.relationsOk)
            assertTrue(report.countsPreserved)
            assertEquals(1, count(db, "employees"))
            assertEquals(1, count(db, "insurance_lists"))
            assertEquals(1, count(db, "insurance_list_items"))
            assertEquals(seed.employeeId, text(db, "SELECT id FROM employees LIMIT 1").toLong())

            assertThrows(SQLiteConstraintException::class.java) {
                db.insertOrThrow("employees", null, ContentValues().apply {
                    put("workshop_id", 999L)
                    put("name", "کارمند نامعتبر")
                })
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun keepsUniqueConstraintsAndExportsWorkAfterMigration() {
        clean()
        val seed = createLegacy(10)
        val store = MainActivity.Store(context)
        val db = store.writableDatabase
        try {
            assertThrows(SQLiteConstraintException::class.java) {
                db.insertOrThrow("insurance_lists", null, ContentValues().apply {
                    put("workshop_id", seed.workshopId)
                    put("year", 1404)
                    put("month", 5)
                })
            }
            assertThrows(SQLiteConstraintException::class.java) {
                db.insertOrThrow("insurance_list_items", null, ContentValues().apply {
                    put("list_id", seed.listId)
                    put("employee_id", seed.employeeId)
                    put("days", 1)
                    put("daily_wage", 1)
                })
            }

            val excel = ExcelExport.monthlyList(db, seed.listId!!)
            assertEquals(1, excel.people)
            assertTrue(excel.bytes.isNotEmpty())

            val check = TaminDiskExport.inspect(db, seed.listId)
            assertTrue(
                "کنترل لیست پس از مهاجرت خطا دارد: " +
                    check.blockers.joinToString(" | ") { it.message },
                check.ready
            )
            val disk = TaminDiskExport.build(db, seed.listId)
            assertTrue(
                "ساخت دیسکت پس از مهاجرت انجام نشد: ${disk.exceptionOrNull()?.message}",
                disk.isSuccess
            )
            assertTrue(disk.getOrThrow().insuredFile.isNotEmpty())
        } finally {
            store.close()
        }
    }

    @Test
    fun preMigrationBackupIsCompleteAndRestorable() {
        clean()
        createLegacy(10)
        val result = MigrationBackup.prepareIfNeeded(context, "insurance.db", 12)
        assertNotNull("پشتیبان پیش از مهاجرت ساخته نشد", result)
        val copy = File(result!!.path)
        assertTrue(copy.exists())
        assertTrue(File(result.reportPath).exists())

        SQLiteDatabase.openDatabase(
            copy.path, null, SQLiteDatabase.OPEN_READONLY
        ).use { backup ->
            assertEquals(10, backup.version)
            assertEquals(1, count(backup, "workshops"))
            assertEquals(1, count(backup, "employees"))
            assertEquals(1, count(backup, "insurance_lists"))
            assertEquals(1, count(backup, "insurance_list_items"))
        }

        // Restore the copy into a separate path and verify it is a usable v10 database.
        val restored = context.getDatabasePath("restored.db")
        copy.copyTo(restored, overwrite = true)
        File(copy.path + "-wal").takeIf { it.exists() }
            ?.copyTo(File(restored.path + "-wal"), overwrite = true)
        SQLiteDatabase.openDatabase(
            restored.path, null, SQLiteDatabase.OPEN_READONLY
        ).use { database ->
            assertEquals(10, database.version)
            assertEquals(1, count(database, "insurance_list_items"))
            assertEquals(
                "0499370899",
                text(database, "SELECT national_id FROM employees LIMIT 1")
            )
        }
    }

    @Test
    fun freshInstallRecordsCurrentSchema() {
        val store = MainActivity.Store(context)
        val db = store.writableDatabase
        try {
            assertEquals(Migrations.SCHEMA_VERSION, db.version)
            val status = Migrations.status(db)
            assertNotNull(status)
            assertEquals(Migrations.SCHEMA_VERSION, status!!.version)
            assertEquals(0, status.issues.size)
            assertTrue(Migrations.indexExists(db, "idx_items_employee"))
            assertTrue(Migrations.triggerExists(db, "trg_workshop_delete"))
            val noop = Migrations.migrate(db, 11, 11)
            assertTrue(noop.appliedVersions.isEmpty())
            assertEquals(0, count(db, "workshops"))
        } finally {
            store.close()
        }
    }

    private fun count(db: SQLiteDatabase, table: String): Int {
        if (!Migrations.tableExists(db, table)) return 0
        return db.rawQuery("SELECT COUNT(*) FROM $table", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    private fun text(db: SQLiteDatabase, sql: String): String =
        db.rawQuery(sql, null).use {
            if (it.moveToFirst()) it.getString(0).orEmpty() else ""
        }

    /**
     * Builds the exact schema of a shipped version. This is intentionally independent
     * from production migration code so the test is a real upgrade oracle.
     */
    private fun createLegacy(
        version: Int,
        seed: Boolean = true,
        orphan: Boolean = false
    ): Seed {
        val file = context.getDatabasePath("insurance.db")
        file.parentFile?.mkdirs()
        file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL(
                "CREATE TABLE workshops (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "name TEXT NOT NULL, code TEXT NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE employees (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "workshop_id INTEGER NOT NULL, name TEXT NOT NULL, " +
                    "national_id TEXT NOT NULL, insurance_no TEXT NOT NULL)"
            )
            if (version >= 2) {
                db.execSQL("ALTER TABLE workshops ADD COLUMN contract_row TEXT NOT NULL DEFAULT '000'")
                db.execSQL("ALTER TABLE workshops ADD COLUMN employer TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE workshops ADD COLUMN address TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE workshops ADD COLUMN insurance_rate REAL NOT NULL DEFAULT 0")
            }
            if (version >= 3) {
                listOf(
                    "personnel_no", "first_name", "last_name", "father_name",
                    "birth_cert_no", "birth_date", "issue_city", "gender",
                    "nationality", "job_title", "job_code"
                ).forEach {
                    db.execSQL("ALTER TABLE employees ADD COLUMN $it TEXT NOT NULL DEFAULT ''")
                }
                db.execSQL(
                    "UPDATE employees SET personnel_no=printf('%06d',id), first_name=name " +
                        "WHERE personnel_no=''"
                )
            }
            if (version >= 4) {
                db.execSQL(
                    "CREATE TABLE insurance_lists (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "workshop_id INTEGER NOT NULL, year INTEGER NOT NULL, " +
                        "month INTEGER NOT NULL, UNIQUE(workshop_id,year,month))"
                )
                db.execSQL(
                    "CREATE TABLE insurance_list_items (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "list_id INTEGER NOT NULL, employee_id INTEGER NOT NULL, " +
                        "days INTEGER NOT NULL, daily_wage INTEGER NOT NULL, " +
                        "benefits INTEGER NOT NULL DEFAULT 0, UNIQUE(list_id,employee_id))"
                )
            }
            if (version >= 5) {
                db.execSQL("ALTER TABLE insurance_lists ADD COLUMN list_number INTEGER NOT NULL DEFAULT 1")
                db.execSQL(
                    """UPDATE insurance_lists SET list_number=(SELECT COUNT(*) FROM insurance_lists previous
                       WHERE previous.workshop_id=insurance_lists.workshop_id
                         AND previous.year=insurance_lists.year
                         AND (previous.month<insurance_lists.month
                              OR (previous.month=insurance_lists.month
                                  AND previous.id<=insurance_lists.id)))"""
                )
            }
            if (version >= 6) {
                db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN seniority_daily INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN marital_allowance INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN non_subject_benefits INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE insurance_lists ADD COLUMN insured_rate_bps INTEGER NOT NULL DEFAULT 700")
                db.execSQL("ALTER TABLE insurance_lists ADD COLUMN employer_rate_bps INTEGER NOT NULL DEFAULT 2000")
                db.execSQL("ALTER TABLE insurance_lists ADD COLUMN unemployment_rate_bps INTEGER NOT NULL DEFAULT 300")
                db.execSQL("ALTER TABLE insurance_lists ADD COLUMN rates_confirmed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE insurance_lists ADD COLUMN employer_relief_amount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE insurance_lists ADD COLUMN employer_relief_reference TEXT NOT NULL DEFAULT ''")
            }
            if (version >= 7) {
                db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN work_detail_completed INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """UPDATE insurance_list_items SET work_detail_completed=1
                       WHERE days>0 OR daily_wage>0 OR benefits>0 OR seniority_daily>0
                          OR marital_allowance>0 OR non_subject_benefits>0"""
                )
            }
            if (version >= 8) {
                db.execSQL("ALTER TABLE insurance_lists ADD COLUMN contract_row TEXT NOT NULL DEFAULT ''")
            }
            if (version >= 9) {
                db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN hardship_eligible INTEGER NOT NULL DEFAULT 0")
            }
            if (version >= 10) {
                db.execSQL("ALTER TABLE employees ADD COLUMN hire_date TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE employees ADD COLUMN end_date TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE employees ADD COLUMN bank_account TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE employees ADD COLUMN active INTEGER NOT NULL DEFAULT 1")
            }
            db.version = version

            if (!seed) {
                val workshop = if (orphan) 999L else db.insertOrThrow(
                    "workshops", null, ContentValues().apply {
                        put("name", "کارگاه نمونه")
                        put("code", "1234567")
                    }
                )
                val employee = db.insertOrThrow("employees", null, ContentValues().apply {
                    put("workshop_id", workshop)
                    put("name", "زهرا محمدی")
                    put("national_id", if (orphan) "0013542419" else "0499370899")
                    put("insurance_no", "0001234567")
                    if (version >= 3) {
                        put("first_name", "زهرا")
                        put("last_name", "محمدی")
                        put("gender", "زن")
                        put("birth_date", "1370/05/12")
                    }
                })
                if (version < 4) return Seed(workshop, employee, null, null)
                val list = db.insertOrThrow("insurance_lists", null, ContentValues().apply {
                    put("workshop_id", workshop)
                    put("year", 1404)
                    put("month", 5)
                    if (version >= 5) put("list_number", 1)
                })
                val item = db.insertOrThrow("insurance_list_items", null, ContentValues().apply {
                    put("list_id", list)
                    put("employee_id", employee)
                    put("days", 30)
                    put("daily_wage", 5_541_850L)
                    put("benefits", 1_000_000L)
                    if (version >= 6) {
                        put("seniority_daily", 0L)
                        put("marital_allowance", 0L)
                        put("non_subject_benefits", 0L)
                    }
                    if (version >= 7) put("work_detail_completed", 1)
                })
                return Seed(workshop, employee, list, item)
            }

            val workshop = db.insertOrThrow("workshops", null, ContentValues().apply {
                put("name", "کارگاه نمونه")
                put("code", "1234567")
                if (version >= 2) {
                    put("employer", "شرکت نمونه")
                    put("address", "تهران")
                }
            })
            val employee = db.insertOrThrow("employees", null, ContentValues().apply {
                put("workshop_id", workshop)
                put("name", "زهرا محمدی")
                put("national_id", "0499370899")
                put("insurance_no", "0001234567")
                if (version >= 3) {
                    put("first_name", "زهرا")
                    put("last_name", "محمدی")
                    put("father_name", "حسن")
                    put("gender", "زن")
                    put("birth_date", "1370/05/12")
                    put("job_title", "کارشناس")
                    put("job_code", "123456")
                }
            })
            if (version < 4) return Seed(workshop, employee, null, null)
            val list = db.insertOrThrow("insurance_lists", null, ContentValues().apply {
                put("workshop_id", workshop)
                put("year", 1404)
                put("month", 5)
                if (version >= 5) put("list_number", 1)
                if (version >= 6) {
                    put("insured_rate_bps", 700)
                    put("employer_rate_bps", 2000)
                    put("unemployment_rate_bps", 300)
                    put("rates_confirmed", 1)
                }
            })
            val item = db.insertOrThrow("insurance_list_items", null, ContentValues().apply {
                put("list_id", list)
                put("employee_id", employee)
                put("days", 30)
                put("daily_wage", 5_541_850L)
                put("benefits", 1_000_000L)
                if (version >= 6) {
                    put("seniority_daily", 100_000L)
                    put("marital_allowance", 500_000L)
                    put("non_subject_benefits", 2_000_000L)
                }
                if (version >= 7) put("work_detail_completed", 1)
            })
            return Seed(workshop, employee, list, item)
        } finally {
            db.close()
        }
    }
}
