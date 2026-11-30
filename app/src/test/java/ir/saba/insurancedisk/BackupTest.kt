package ir.saba.insurancedisk

import android.content.ContentValues
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BackupTest {
    private lateinit var store: MainActivity.Store
    private lateinit var db: android.database.sqlite.SQLiteDatabase
    private var workshopId = 0L
    private var employeeId = 0L
    private var listId = 0L

    @Before fun setUp() {
        store = MainActivity.Store(RuntimeEnvironment.getApplication())
        db = store.writableDatabase
        workshopId = db.insertOrThrow("workshops", null, ContentValues().apply {
            put("name", "کارگاه نمونه")
            put("code", "1234567")
            put("employer", "شرکت نمونه")
            put("address", "تهران")
            put("insurance_rate", 23.0)
        })
        employeeId = db.insertOrThrow("employees", null, ContentValues().apply {
            put("workshop_id", workshopId)
            put("name", "زهرا محمدی")
            put("first_name", "زهرا")
            put("last_name", "محمدی")
            put("national_id", "0499370899")
            put("insurance_no", "0001234567")
            put("personnel_no", "000001")
            put("gender", "زن")
            put("birth_date", "1370/05/12")
        })
        listId = db.insertOrThrow("insurance_lists", null, ContentValues().apply {
            put("workshop_id", workshopId)
            put("year", 1404)
            put("month", 5)
            put("list_number", 1)
            put("insured_rate_bps", 700)
            put("employer_rate_bps", 2000)
            put("unemployment_rate_bps", 300)
            put("rates_confirmed", 1)
        })
        db.insertOrThrow("insurance_list_items", null, ContentValues().apply {
            put("list_id", listId)
            put("employee_id", employeeId)
            put("days", 30)
            put("daily_wage", 5_541_850L)
            put("benefits", 1_000_000L)
            put("seniority_daily", 100_000L)
            put("marital_allowance", 500_000L)
            put("non_subject_benefits", 2_000_000L)
            put("work_detail_completed", 1)
            put("hardship_eligible", 1)
        })
    }

    @After fun tearDown() {
        store.close()
        RuntimeEnvironment.getApplication().deleteDatabase("insurance.db")
    }

    private fun count(table: String): Int =
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { it.moveToFirst(); it.getInt(0) }

    @Test fun createsAndValidatesABackupWithAllTables() {
        val snapshot = Backup.create(db, MainActivity.Store.VERSION, now = 1_700_000_000_000L)

        assertEquals(1, snapshot.meta.counts["workshops"])
        assertEquals(1, snapshot.meta.counts["employees"])
        assertEquals(1, snapshot.meta.counts["insurance_lists"])
        assertEquals(1, snapshot.meta.counts["insurance_list_items"])
        assertEquals(1_700_000_000_000L, snapshot.meta.createdAt)

        val meta = Backup.validate(snapshot.bytes)
        assertEquals(MainActivity.Store.VERSION, meta.dbVersion)
        assertEquals(snapshot.meta.counts, meta.counts)
        assertTrue(Backup.fileName(1_700_000_000_000L).endsWith(".${Backup.EXTENSION}"))
    }

    @Test fun restoreReplacesAllDataAndKeepsIdentifiers() {
        val snapshot = Backup.create(db, MainActivity.Store.VERSION)
        db.delete("insurance_list_items", "list_id=?", arrayOf(listId.toString()))
        db.insertOrThrow("workshops", null, ContentValues().apply {
            put("name", "کارگاه موقت")
            put("code", "9999999")
        })
        assertEquals(2, count("workshops"))

        val report = Backup.restore(db, snapshot.bytes, MainActivity.Store.VERSION)

        assertEquals(1, count("workshops"))
        assertEquals(1, count("insurance_list_items"))
        assertEquals(workshopId, db.rawQuery("SELECT id FROM workshops", null).use {
            it.moveToFirst(); it.getLong(0)
        })
        db.rawQuery(
            "SELECT days,daily_wage,benefits,seniority_daily,marital_allowance,non_subject_benefits,hardship_eligible FROM insurance_list_items",
            null
        ).use {
            assertTrue(it.moveToFirst())
            assertEquals(30, it.getInt(0))
            assertEquals(5_541_850L, it.getLong(1))
            assertEquals(1_000_000L, it.getLong(2))
            assertEquals(100_000L, it.getLong(3))
            assertEquals(500_000L, it.getLong(4))
            assertEquals(2_000_000L, it.getLong(5))
            assertEquals(1, it.getInt(6))
        }
        assertEquals(1, report.counts["insurance_list_items"])
        // The safety copy holds the data that existed before the restore.
        assertEquals(2, Backup.validate(report.safetyCopy).counts["workshops"])
    }

    @Test fun rejectsACorruptFileWithoutChangingData() {
        val bytes = "this is not json".toByteArray()

        assertThrows(IllegalArgumentException::class.java) { Backup.validate(bytes) }
        assertThrows(IllegalArgumentException::class.java) {
            Backup.restore(db, bytes, MainActivity.Store.VERSION)
        }
        assertEquals(1, count("workshops"))
        assertEquals(1, count("insurance_list_items"))
    }

    @Test fun rejectsAFileFromAnotherApplication() {
        val foreign = """{"app":"other","format":1,"tables":{}}""".toByteArray()

        val error = assertThrows(IllegalArgumentException::class.java) { Backup.validate(foreign) }

        assertTrue(error.message.orEmpty().contains("سورا"))
    }

    @Test fun rejectsABackupWithBrokenReferences() {
        val broken = """
            {"app":"sura-insurance-disk","format":1,"createdAt":1,"dbVersion":9,
             "tables":{
               "workshops":[],
               "employees":[{"id":"1","workshop_id":"99","name":"نمونه"}],
               "insurance_lists":[],
               "insurance_list_items":[]
             }}
        """.trimIndent().toByteArray()

        val error = assertThrows(IllegalArgumentException::class.java) { Backup.validate(broken) }

        assertTrue(error.message.orEmpty().contains("کارگاهی اشاره می‌کند"))
    }
}
