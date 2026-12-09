package ir.saba.insurancedisk

/** Amount parsing and arithmetic independent from Android, for repeatable JVM testing. */
internal object WorkDetailRules {
    data class Calculation(val days:Int,val dailyWage:Long,val benefits:Long,val total:Long)
    data class ExtendedCalculation(
        val days:Int,val dailyWage:Long,val benefits:Long,
        val seniorityDaily:Long,val maritalAllowance:Long,
        val nonSubjectBenefits:Long,val subjectTotal:Long,val grossTotal:Long,
        val subjectNonrecurringBenefits:Long=0L,
        val wageMonthly:Long=0L,
        val insuredShare:Long=0L
    ){
        val seniorityMonthly:Long get()=Math.multiplyExact(days.toLong(),seniorityDaily)
        val subjectAllowances:Long get()=Math.addExact(
            Math.addExact(benefits,Math.addExact(seniorityMonthly,maritalAllowance)),
            subjectNonrecurringBenefits)
    }

    /** Full-month reference amounts used for proportional monthly allowances. */
    const val FULL_MARITAL_ALLOWANCE = 5_000_000L
    const val FULL_SUBJECT_NONRECURRING = 52_000_000L

    private val JALALI_BREAKS = intArrayOf(
        -61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181,
        1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178
    )

    fun <T> fromPlaceholder(items:List<T>,selectedIndex:Int):T? =
        if(selectedIndex<=0)null else items.getOrNull(selectedIndex-1)

    fun matchesSearch(
        name:String,insuranceNo:String,personnelNo:String,employeeId:Long,query:String
    ):Boolean {
        val needle=EmployeeRules.normalizeDigits(query.trim())
        val haystack=EmployeeRules.normalizeDigits(
            name + " " + insuranceNo + " " + personnelNo + " " + employeeId
        )
        return needle.isEmpty() || haystack.contains(needle,ignoreCase=true)
    }

    fun parseNonnegative(raw:String):Long? {
        val value=EmployeeRules.normalizeDigits(raw.trim()
            .replace(",", "").replace("٬", ""))
        return if(value.matches(Regex("[0-9]+")))value.toLongOrNull() else null
    }

    /** Maximum workable calendar days in a Jalali month. */
    fun maxDays(month:Int,year:Int?=null)=when {
        month in 1..6 -> 31
        month in 7..11 -> 30
        month==12 && year==null -> 30
        month==12 && year!=null && year in -61 until 3178 ->
            if(isLeapJalaliYear(year)) 30 else 29
        month==12 -> 0
        else -> 0
    }

    /**
     * Borkowski/Jalaali break-year calculation. Returns true only for leap years
     * in the supported Jalali range; this avoids assuming every unspecified year
     * after 1405 has a 30-day Esfand.
     */
    private fun isLeapJalaliYear(year:Int):Boolean {
        var jp=JALALI_BREAKS[0]
        var jump=0
        for(i in 1 until JALALI_BREAKS.size) {
            val jm=JALALI_BREAKS[i]
            jump=jm-jp
            if(year<jm) break
            jp=jm
        }
        var n=year-jp
        if(jump-n<6) n=n-jump+((jump+4)/33)*33
        var leap=(((n+1)%33)-1)%4
        if(leap==-1) leap=4
        return leap==0
    }

    /**
     * Pro-rate a full-month allowance by worked days and the real length of the
     * destination month. The result is rounded to the nearest rial.
     */
    fun prorateMonthlyAmount(fullMonthAmount:Long,days:Int,month:Int,year:Int?=null):Long? {
        val monthDays=maxDays(month,year)
        if(fullMonthAmount<0L || monthDays<=0 || days<0 || days>monthDays)return null
        return try {
            (Math.multiplyExact(fullMonthAmount,days.toLong())+monthDays.toLong()/2L)/monthDays.toLong()
        }catch(ex:ArithmeticException){null}
    }

    fun calculateExtended(
        days:String,dailyWage:String,benefits:String,
        seniorityDaily:String,maritalAllowance:String,nonSubjectBenefits:String,
        month:Int,year:Int?=null,
        subjectNonrecurringBenefits:String="",insuredRateBps:Int=700
    ):ExtendedCalculation? {
        val base=calculate(days,dailyWage,benefits,month,year) ?:return null
        val seniority=parseNonnegative(seniorityDaily) ?:return null
        val marital=parseNonnegative(maritalAllowance) ?:return null
        val nonSubject=parseNonnegative(nonSubjectBenefits) ?:return null
        val nonrecurring=if(subjectNonrecurringBenefits.isBlank())0L
            else parseNonnegative(subjectNonrecurringBenefits) ?:return null
        if(insuredRateBps !in 0..10000)return null
        return try{
            val wageMonthly=Math.multiplyExact(base.days.toLong(),
                Math.addExact(base.dailyWage,seniority))
            val allowances=Math.addExact(Math.addExact(base.benefits,marital),nonrecurring)
            val subject=Math.addExact(wageMonthly,allowances)
            val gross=Math.addExact(subject,nonSubject)
            val insured=Math.multiplyExact(subject,insuredRateBps.toLong())/10000L
            ExtendedCalculation(base.days,base.dailyWage,base.benefits,seniority,marital,
                nonSubject,subject,gross,nonrecurring,wageMonthly,insured)
        }catch(e:ArithmeticException){null}
    }

    fun calculate(days:String,dailyWage:String,benefits:String,
        month:Int,year:Int?=null):Calculation? {
        val d=parseNonnegative(days) ?:return null
        val wage=parseNonnegative(dailyWage) ?:return null
        val allowance=parseNonnegative(benefits) ?:return null
        if(month !in 1..12 || d>maxDays(month,year) || (d>0 && wage==0L))return null
        return try {
            val total=Math.addExact(Math.multiplyExact(d,wage),allowance)
            Calculation(d.toInt(),wage,allowance,total)
        }catch(ex:ArithmeticException){null}
    }
}
