package ir.saba.insurancedisk

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DbfFileTest {
    private val person = DiskPerson(
        insuranceNo = "1234567890",
        firstName = "زهرا",
        lastName = "محمدی",
        fatherName = "حسن",
        certNo = "1234",
        issuePlace = "تهران",
        birthDate = "1370/05/12",
        gender = "زن",
        nationality = "ایرانی",
        jobTitle = "کارشناس",
        jobCode = "123456",
        nationalId = "0499370899",
        startDate = "1404/01/01",
        endDate = "",
        days = 30,
        dailyWage = 5_541_850L,
        monthlyWage = 166_255_500L,
        monthlyBenefits = 0L,
        subjectTotal = 166_255_500L,
        totalPay = 166_255_500L,
        insuredShare = 11_637_885L,
        seniorityTotal = 0L,
        spouseAllowance = 0L
    )

    private val summary = DiskSummary(
        workshopCode = "1234567",
        workshopName = "شرکت نمونه",
        employer = "علی رضایی",
        address = "تهران، خیابان نمونه",
        year = 1404, month = 5, listNo = "01",
        description = "لیست ماهانه", contractRow = "000",
        ratePercent = 30, hardshipRate = 0, people = 1,
        totalDays = 30, totalDailyWage = 5_541_850L,
        totalMonthlyWage = 166_255_500L, totalBenefits = 0L,
        totalSubject = 166_255_500L, totalAll = 166_255_500L,
        totalInsured = 11_637_885L, totalEmployer = 33_251_100L,
        totalUnemployment = 4_987_665L, totalSeniority = 0L, totalSpouse = 0L
    )

    @Test fun writesValidDbaseHeaderAndDescriptors() {
        val table = TaminDisk.insuredTable(summary, listOf(person))
        val bytes = Dbf.encode(table, updated = LocalDate.of(2026, 11, 30))
        assertEquals(0x03, bytes[0].toInt())
        assertEquals(2026 - 1900, bytes[1].toInt())
        assertEquals(11, bytes[2].toInt())
        assertEquals(30, bytes[3].toInt())
        assertEquals(1, bytes[4].toInt())
        val headerLength = 32 + 32 * 29 + 1
        assertEquals(headerLength, (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8))
        val recordLength = 1 + TaminDisk.insuredFields.sumOf { it.length }
        assertEquals(recordLength, (bytes[10].toInt() and 0xFF) or ((bytes[11].toInt() and 0xFF) shl 8))
        assertEquals(0x0D, bytes[32 + 32 * 29].toInt())
        assertEquals(0x1A, bytes[bytes.size - 1].toInt())
        assertEquals(headerLength + recordLength + 1, bytes.size)
        assertEquals("DSW_ID", String(bytes, 32, 10, Charsets.US_ASCII).trimEnd('\u0000', ' '))
    }

    @Test fun roundTripsPersianTextAndNumbers() {
        val table = TaminDisk.insuredTable(summary, listOf(person))
        val decoded = Dbf.decode(Dbf.encode(table, updated = LocalDate.of(2026, 11, 30)))
        assertEquals(29, decoded.fields.size)
        assertEquals(1, decoded.records.size)
        val row = decoded.records.first()
        assertEquals("زهرا", row[5])
        // windows-1256 has no Persian yeh, so it is written as the Arabic yeh (U+064A).
        assertEquals("محمدي", row[6])
        assertEquals("زن", row[12])
        assertEquals("13700512", row[11])
        assertEquals("0499370899", row[26])
        assertEquals("30", row[17])
        assertEquals("166255500", row[19])
        assertEquals("1234567", row[0])
        assertEquals("04", row[1])
        assertEquals("05", row[2])
        assertEquals("01", row[3])
    }

    @Test fun numericFieldsAreRightAlignedAndSpacePadded() {
        val table = TaminDisk.insuredTable(summary, listOf(person))
        val bytes = Dbf.encode(table, updated = LocalDate.of(2026, 11, 30))
        val headerLength = 32 + 32 * 29 + 1
        val daysOffset = 1 + TaminDisk.insuredFields.take(17).sumOf { it.length }
        val colonne = String(bytes, headerLength + daysOffset, 2, Charsets.US_ASCII)
        assertEquals("30", colonne)
        val wageOffset = 1 + TaminDisk.insuredFields.take(19).sumOf { it.length }
        val wage = String(bytes, headerLength + wageOffset, 12, Charsets.US_ASCII)
        assertEquals("   166255500", wage)
        assertEquals(12, wage.length)
    }

    @Test fun rejectsValuesThatDoNotFitOrCannotBeEncoded() {
        val long = person.copy(lastName = "ا".repeat(120))
        assertThrows(IllegalArgumentException::class.java) {
            Dbf.encode(TaminDisk.insuredTable(summary, listOf(long)))
        }
        val foreign = person.copy(firstName = "中")
        assertThrows(IllegalArgumentException::class.java) {
            Dbf.encode(TaminDisk.insuredTable(summary, listOf(foreign)))
        }
        val numeric = person.copy(monthlyWage = 0L)
        val huge = TaminDisk.insuredTable(summary, listOf(numeric))
            .let { table ->
                DbfTable(table.fields, listOf(table.records.first().toMutableList().also {
                    it[19] = "1".repeat(13)
                }))
            }
        assertThrows(IllegalArgumentException::class.java) { Dbf.encode(huge) }
    }

    @Test fun decodesDeletedRecordsAsAbsent() {
        val table = DbfTable(
            listOf(DbfField("CODE", 'C', 5), DbfField("AMOUNT", 'N', 6)),
            listOf(listOf("A", "12"), listOf("B", "34"))
        )
        val bytes = Dbf.encode(table, updated = LocalDate.of(2026, 11, 30))
        val headerLength = 32 + 32 * 2 + 1
        bytes[headerLength] = '*'.code.toByte()
        val decoded = Dbf.decode(bytes)
        assertEquals(1, decoded.records.size)
        assertEquals(listOf("B", "34"), decoded.records.first())
    }
}
