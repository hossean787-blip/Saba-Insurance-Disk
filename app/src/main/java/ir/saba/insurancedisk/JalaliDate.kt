package ir.saba.insurancedisk

import java.time.LocalDate

/** Pure Gregorian → Jalali conversion used for the current-period dashboard. */
internal object JalaliDate {
    data class Date(val year: Int, val month: Int, val day: Int) {
        val period: String get() = "$year/${month.toString().padStart(2, '0')}"
    }

    fun today(): Date = fromGregorian(LocalDate.now())

    fun fromGregorian(date: LocalDate): Date {
        var gy = date.year
        var gm = date.monthValue
        val gd = date.dayOfMonth
        val gDaysInMonth = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        var jy = if (gy > 1600) 979 else 0
        gy -= if (gy > 1600) 1600 else 621
        var days = 365 * gy + (gy + 3) / 4 - (gy + 99) / 100 + (gy + 399) / 400 -
            80 + gd + gDaysInMonth[gm - 1]
        jy += 33 * (days / 12053)
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm = if (days < 186) 1 + days / 31 else 7 + (days - 186) / 30
        val jd = 1 + if (days < 186) days % 31 else (days - 186) % 30
        return Date(jy, jm, jd)
    }
}
