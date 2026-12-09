package ir.saba.insurancedisk

/** Pure rules for copying monthly list rows without exceeding the destination month. */
internal object MonthlyListCopyRules {
    fun capDays(previousDays:Int,targetMonthDays:Int):Int {
        require(previousDays>=0) { "روزهای کارکرد قبلی نمی‌تواند منفی باشد" }
        require(targetMonthDays>0) { "تعداد روزهای ماه مقصد نامعتبر است" }
        return minOf(previousDays,targetMonthDays)
    }

    fun prorate(fullMonthAmount:Long,days:Int,month:Int,year:Int):Long {
        return WorkDetailRules.prorateMonthlyAmount(fullMonthAmount,days,month,year)
            ?: throw IllegalArgumentException("مبلغ یا روزهای کارکرد برای ماه مقصد معتبر نیست")
    }
}
