package ir.saba.insurancedisk

import org.junit.Assert.*
import org.junit.Test

class WorkDetailExtendedTest {
    @Test fun separatesSubjectAndNonSubjectAndAddsDailySeniority(){
        val r=WorkDetailRules.calculateExtended("۳۰","۵۵۴۱۸۵۰","۲۲۰۰۰۰۰۰","۱۶۶۶۶۷","۵۰۰۰۰۰۰","۱۰۰۰۰۰۰",7)!!
        assertEquals(5_000_010L,r.seniorityMonthly)
        assertEquals(198_255_510L,r.subjectTotal)
        assertEquals(199_255_510L,r.grossTotal)
    }
    @Test fun addsSubjectNonrecurringBenefitsAndInsuredShare(){
        val base=WorkDetailRules.calculateExtended(
            "۳۰","۵۵۴۱۸۵۰","۲۲۰۰۰۰۰۰","۱۶۶۶۶۷","۵۰۰۰۰۰۰","۱۰۰۰۰۰۰",7)!!
        val r=WorkDetailRules.calculateExtended(
            "۳۰","۵۵۴۱۸۵۰","۲۲۰۰۰۰۰۰","۱۶۶۶۶۷","۵۰۰۰۰۰۰","۱۰۰۰۰۰۰",7,
            subjectNonrecurringBenefits="۲۰۰۰۰۰۰",insuredRateBps=700)!!
        assertEquals(2_000_000L,r.subjectNonrecurringBenefits)
        assertEquals(base.subjectTotal+2_000_000L,r.subjectTotal)
        assertEquals(base.grossTotal+2_000_000L,r.grossTotal)
        assertEquals(r.subjectTotal*700/10000,r.insuredShare)
    }
    @Test fun proratesFullMonthAllowanceByCalendarLength(){
        assertEquals(5_000_000L,WorkDetailRules.prorateMonthlyAmount(5_000_000,31,1,1404))
        assertEquals(4_838_710L,WorkDetailRules.prorateMonthlyAmount(5_000_000,30,1,1404))
        assertEquals(5_000_000L,WorkDetailRules.prorateMonthlyAmount(5_000_000,30,7,1404))
        assertEquals(2_500_000L,WorkDetailRules.prorateMonthlyAmount(5_000_000,15,7,1404))
        assertEquals(5_000_000L,WorkDetailRules.prorateMonthlyAmount(5_000_000,29,12,1405))
        assertNull(WorkDetailRules.prorateMonthlyAmount(5_000_000,30,12,1405))
    }
    @Test fun legacyCalculatorRemainsCompatible(){
        assertEquals(1000L,WorkDetailRules.calculate("1","700","300",1)!!.total)
    }
    @Test fun enforcesEsfandByYear(){
        assertNull(WorkDetailRules.calculateExtended(
            "30","100","0","0","0","0",12,1405))
        assertNotNull(WorkDetailRules.calculateExtended(
            "30","100","0","0","0","0",12,1403))
    }
    @Test fun refusesNegativeNonnumericAndOverflow(){
        assertNull(WorkDetailRules.calculateExtended("1","100","0","-1","0","0",1))
        assertNull(WorkDetailRules.calculateExtended("1","100","0","0","x","0",1))
        assertNull(WorkDetailRules.calculateExtended("31","100","0","0","0","0",7))
        assertNull(WorkDetailRules.calculateExtended("1","1","0","0","0","9223372036854775807",1))
        assertNull(WorkDetailRules.calculateExtended("1","100","0","0","0","0",1,null,"x"))
        assertNull(WorkDetailRules.calculateExtended("1","100","0","0","0","0",1,null,"0",10001))
    }
}
