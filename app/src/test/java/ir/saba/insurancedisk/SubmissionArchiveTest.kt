package ir.saba.insurancedisk

import android.content.ContentValues
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SubmissionArchiveTest {
    private lateinit var store: MainActivity.Store
    private lateinit var db: android.database.sqlite.SQLiteDatabase
    private var listId = 0L

    @Before fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        SubmissionArchive.root(context).deleteRecursively()
        store = MainActivity.Store(context)
        db = store.writableDatabase
        val workshop = db.insertOrThrow("workshops", null, ContentValues().apply {
            put("name", "کارگاه نمونه")
            put("code", "1234567")
            put("employer", "شرکت نمونه")
            put("address", "تهران")
            put("insurance_rate", 23.0)
        })
        val employee = db.insertOrThrow("employees", null, ContentValues().apply {
            put("workshop_id", workshop)
            put("name", "زهرا محمدی")
            put("first_name", "زهرا")
            put("last_name", "محمدی")
            put("national_id", "0499370899")
            put("insurance_no", "0001234567")
            put("personnel_no", "000001")
            put("gender", "زن")
            put("birth_date", "1370/05/12")
            put("job_title", "کارشناس")
            put("job_code", "123456")
        })
        listId = db.insertOrThrow("insurance_lists", null, ContentValues().apply {
            put("workshop_id", workshop)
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
            put("employee_id", employee)
            put("days", 30)
            put("daily_wage", 5_541_850L)
            put("benefits", 1_000_000L)
            put("work_detail_completed", 1)
        })
    }

    @After fun tearDown() {
        store.close()
        val context = RuntimeEnvironment.getApplication()
        SubmissionArchive.root(context).deleteRecursively()
        context.deleteDatabase("insurance.db")
    }

    @Test fun createsImmutablePackWithManifestAndHashes() {
        val context = RuntimeEnvironment.getApplication()
        // Robolectric's PdfDocument shadow is closed; PDF output is exercised on-device.
        val pack = SubmissionArchive.create(context, db, listId, includePdf = false)

        assertTrue(pack.files.contains(TaminDisk.WORKSHOP_FILE))
        assertTrue(pack.files.contains(TaminDisk.INSURED_FILE))
        assertTrue(pack.files.any { it.endsWith(".xlsx") })
        assertTrue(SubmissionArchive.verify(pack).isEmpty())
        assertEquals(1, SubmissionArchive.list(db, listId).size)
        val submitted = db.rawQuery(
            "SELECT submitted_at FROM insurance_lists WHERE id=?", arrayOf(listId.toString())
        ).use { c -> c.moveToFirst(); c.getLong(0) }
        assertTrue(submitted > 0L)
    }

    @Test fun editingTheListDoesNotChangeAnExistingPack() {
        val context = RuntimeEnvironment.getApplication()
        val pack = SubmissionArchive.create(context, db, listId, includePdf = false)
        val before = java.io.File(pack.directory, TaminDisk.WORKSHOP_FILE).readBytes()

        db.update(
            "insurance_list_items",
            ContentValues().apply { put("days", 10) },
            "list_id=?",
            arrayOf(listId.toString())
        )

        assertTrue(before.contentEquals(java.io.File(pack.directory, TaminDisk.WORKSHOP_FILE).readBytes()))
        assertTrue(SubmissionArchive.verify(pack).isEmpty())
    }
}
