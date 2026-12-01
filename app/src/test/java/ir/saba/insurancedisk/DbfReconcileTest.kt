package ir.saba.insurancedisk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DbfReconcileTest {
    private val person = DiskPerson(
        insuranceNo = "0123456789", firstName = "زهرا", lastName = "محمدی",
        fatherName = "حسن", certNo = "1234", issuePlace = "تهران",
        birthDate = "1370/05/12", gender = "زن", nationality = "ایرانی",
        jobTitle = "کارشناس", jobCode = "123456", nationalId = "0499370899",
        startDate = "", endDate = "", days = 30, dailyWage = 5_541_850L,
        monthlyWage = 166_255_500L, monthlyBenefits = 2_000_000L,
        subjectTotal = 168_255_500L, totalPay = 170_000_000L,
        insuredShare = 11_777_885L, seniorityTotal = 0L, spouseAllowance = 0L
    )

    private val summary = DiskSummary(
        workshopCode = "1234567", workshopName = "کارگاه نمونه",
        employer = "شرکت نمونه", address = "تهران", year = 1404, month = 5,
        listNo = "03", description = "لیست ماهانه", contractRow = "12",
        ratePercent = 30, hardshipRate = 0, people = 1, totalDays = 30,
        totalDailyWage = 5_541_850L, totalMonthlyWage = 166_255_500L,
        totalBenefits = 2_000_000L, totalSubject = 168_255_500L,
        totalAll = 170_000_000L, totalInsured = 11_777_885L,
        totalEmployer = 33_651_100L, totalUnemployment = 5_047_665L,
        totalSeniority = 0L, totalSpouse = 0L
    )

    private fun bytes(workshop: DbfTable, insured: DbfTable): Pair<ByteArray, ByteArray> =
        Dbf.encode(workshop) to Dbf.encode(insured)

    @Test fun identicalFilesAreAcceptedWithoutDifferences() {
        val (workshop, insured) = bytes(
            TaminDisk.workshopTable(summary),
            TaminDisk.insuredTable(summary, listOf(person))
        )
        val generated = DiskExport(workshop, insured, summary, emptyList())

        val report = DbfReconcile.compare(generated, workshop, insured)

        assertTrue(report.ready)
        assertTrue(report.differences.any { it.message.contains("یکسان") })
        assertTrue(report.generatedPeople == 1 && report.officialPeople == 1)
    }

    @Test fun aChangedOfficialTotalIsReportedAsABlocker() {
        val (workshop, insured) = bytes(
            TaminDisk.workshopTable(summary),
            TaminDisk.insuredTable(summary, listOf(person))
        )
        val generated = DiskExport(workshop, insured, summary, emptyList())
        val changedSummary = summary.copy(totalSubject = summary.totalSubject + 1)
        val changed = Dbf.encode(TaminDisk.workshopTable(changedSummary))

        val report = DbfReconcile.compare(generated, changed, insured)

        assertFalse(report.ready)
        assertTrue(report.differences.any {
            it.level == DbfReconcile.Level.ERROR && it.message.contains("DSK_TMASH")
        })
    }

    @Test fun aMissingOfficialPersonIsReported() {
        val (workshop, insured) = bytes(
            TaminDisk.workshopTable(summary),
            TaminDisk.insuredTable(summary, listOf(person))
        )
        val generated = DiskExport(workshop, insured, summary, emptyList())
        val emptyInsured = Dbf.encode(
            TaminDisk.insuredTable(summary.copy(people = 0), emptyList())
        )

        val report = DbfReconcile.compare(generated, workshop, emptyInsured)

        assertFalse(report.ready)
        assertTrue(report.differences.any { it.message.contains("در فایل رسمی نیست") })
    }
}
