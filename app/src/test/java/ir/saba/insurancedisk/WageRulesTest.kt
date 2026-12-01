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
class WageRulesTest {
    private lateinit var store: MainActivity.Store
    private lateinit var db: android.database.sqlite.SQLiteDatabase

    @Before fun setUp() {
        WageRules.resetForTests()
        store = MainActivity.Store(RuntimeEnvironment.getApplication())
        db = store.writableDatabase
    }

    @After fun tearDown() {
        store.close()
        WageRules.resetForTests()
        RuntimeEnvironment.getApplication().deleteDatabase("insurance.db")
    }

    @Test fun aNewYearCanBeEnteredWithoutRebuildingTheApp() {
        assertEquals(null, MonthlyInsuranceRules.minimumDailyWage(1406))
        WageRules.save(db, 1406, 8_000_000L, 200_000L, 6_000_000L, "ابلاغ رسمی ۱۴۰۶")
        WageRules.load(db)

        assertEquals(8_000_000L, MonthlyInsuranceRules.minimumDailyWage(1406))
        val totals = MonthlyInsuranceRules.calculate(
            1406, 1,
            listOf(MonthlyInsuranceEntry(30, 8_000_000L, 0L))
        )
        assertTrue(totals.insured > 0L)
        assertTrue(WageRules.rules(db).any { it.year == 1406 && it.minimumDailyWage == 8_000_000L })
    }

    @Test fun shippedDefaultsRemainAvailableWithoutADatabaseOverride() {
        assertEquals(3_463_656L, MonthlyInsuranceRules.minimumDailyWage(1404))
        assertEquals(5_541_850L, MonthlyInsuranceRules.minimumDailyWage(1405))
        assertEquals(null, MonthlyInsuranceRules.minimumDailyWage(1407))
    }

    @Test fun existingWorkshopEmployerIsLinkedToAnEmployerEntity() {
        val workshop = db.insertOrThrow("workshops", null, ContentValues().apply {
            put("name", "کارگاه بدون اتصال")
            put("code", "7654321")
            put("employer", "شرکت نمونه")
        })
        Migrations.createV12(db, System.currentTimeMillis())
        val employerId = db.rawQuery(
            "SELECT employer_id FROM workshops WHERE id=?", arrayOf(workshop.toString())
        ).use { c -> c.moveToFirst(); if (c.isNull(0)) null else c.getLong(0) }
        assertTrue(employerId != null)
        val name = db.rawQuery(
            "SELECT name FROM employers WHERE id=?", arrayOf(employerId.toString())
        ).use { c -> c.moveToFirst(); c.getString(0) }
        assertEquals("شرکت نمونه", name)
    }

    @Test fun auditTrailRecordsTheRuleChange() {
        WageRules.save(db, 1406, 8_000_000L, 0L, 0L, "آزمون")
        val entries = AuditLog.entries(db, 20)
        assertTrue(entries.any {
            it.entity == "wage_rules" && it.entityId == 1406L && it.action == "update"
        })
    }
}
