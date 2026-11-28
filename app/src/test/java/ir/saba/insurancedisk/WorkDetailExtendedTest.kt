package ir.saba.insurancedisk

import org.junit.Assert.*
import org.junit.Test

class WorkDetailExtendedTest {
    @Test fun separatesSubjectAndNonSubjectAndAddsDailySeniority(){
        val r=WorkDetailRules.calculateExtended("۳۰","۵۵۴۱۸۵۰","۲۲۰۰۰۰۰۰","۱۶۶۶۶۷","۵۰۰۰۰۰۰","۱۰۰۰۰۰۰","0",7)!!
        assertEquals(171_255_510L,r.wageMonthly)
        assertEquals(27_000_000L,r.subjectAllowances)
        assertEquals(13_877_885L,r.insuredShare)
        assertEquals(198_255_510L,r.subjectTotal)
        assertEquals(199_255_510L,r.grossTotal)
    }
    @Test fun legacyCalculatorRemainsCompatible(){
        assertEquals(1000L,WorkDetailRules.calculate("1","700","300",1)!!.total)
    }
    @Test fun enforcesEsfandByYear(){
        assertNull(WorkDetailRules.calculateExtended(
            "30","100","0","0","0","0","0",12,1405))
        assertNotNull(WorkDetailRules.calculateExtended(
            "30","100","0","0","0","0","0",12,1403))
    }
    @Test fun addsSubjectNonrecurringBenefitsToSubjectBase(){
        val r=WorkDetailRules.calculateExtended(
            "30","5541850","22000000","166667","5000000","1000000","1500000",7)!!
        assertEquals(199_755_510L,r.subjectTotal)
        assertEquals(200_755_510L,r.grossTotal)
        assertEquals(13_982_885L,r.insuredShare)
    }
    @Test fun proratesMonthlyAllowancesUsingActualCalendarDays(){
        assertEquals(25_161_290L,WorkDetailRules.prorateMonthlyAmount(52_000_000L,15,1,1405))
        assertEquals(26_000_000L,WorkDetailRules.prorateMonthlyAmount(52_000_000L,15,7,1405))
        assertEquals(2_500_000L,WorkDetailRules.prorateMonthlyAmount(5_000_000L,15,7,1405))
        assertEquals(52_000_000L,WorkDetailRules.prorateMonthlyAmount(52_000_000L,30,7,1405))
        assertEquals(5_000_000L,WorkDetailRules.prorateMonthlyAmount(5_000_000L,30,7,1405))
        assertEquals(50_322_581L,WorkDetailRules.prorateMonthlyAmount(52_000_000L,30,1,1405))
        assertEquals(4_838_710L,WorkDetailRules.prorateMonthlyAmount(5_000_000L,30,1,1405))
        assertEquals(52_000_000L,WorkDetailRules.prorateMonthlyAmount(52_000_000L,31,1,1405))
        assertEquals(5_000_000L,WorkDetailRules.prorateMonthlyAmount(5_000_000L,31,1,1405))
        assertNull(WorkDetailRules.prorateMonthlyAmount(52_000_000L,31,7,1405))
    }
    @Test fun refusesNegativeNonnumericAndOverflow(){
        assertNull(WorkDetailRules.calculateExtended("1","100","0","-1","0","0","0",1))
        assertNull(WorkDetailRules.calculateExtended("1","100","0","0","x","0","0",1))
        assertNull(WorkDetailRules.calculateExtended("31","100","0","0","0","0","0",7))
        assertNull(WorkDetailRules.calculateExtended("1","1","0","0","0","9223372036854775807","0",1))
    }
}
