package ir.saba.insurancedisk

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/** Standalone employee register XLSX import/export. Imports never overwrite existing records. */
internal object EmployeeExcel {
    data class Report(val inserted:Int,val skipped:Int)
    private val columns = listOf(
        "کد کارگاه","نام کارگاه","شماره پرسنلی","شماره بیمه","نام","نام خانوادگی",
        "نام پدر","شماره شناسنامه","کد ملی","تاریخ تولد","شهر محل صدور",
        "جنسیت","ملیت","عنوان شغل","کد شغل","تاریخ استخدام","تاریخ خاتمه",
        "شماره حساب یا شبا","وضعیت"
    )
    private val keys = listOf(
        "workshop_code","workshop_name","personnel_no","insurance_no","first_name","last_name",
        "father_name","birth_cert_no","national_id","birth_date","issue_city",
        "gender","nationality","job_title","job_code","hire_date","end_date","bank_account","active"
    )
    private fun t(v:String)=XlsxWriter.Cell.Text(v)
    fun export(db:SQLiteDatabase):ByteArray {
        val rows=mutableListOf<List<XlsxWriter.Cell>>()
        rows.add(listOf(t("فهرست کارکنان سورا")))
        rows.add(columns.map(::t))
        db.rawQuery("""SELECT w.code,w.name,e.personnel_no,e.insurance_no,e.first_name,e.last_name,
            e.father_name,e.birth_cert_no,e.national_id,e.birth_date,e.issue_city,e.gender,e.nationality,
            e.job_title,e.job_code,e.hire_date,e.end_date,e.bank_account,e.active
            FROM employees e LEFT JOIN workshops w ON w.id=e.workshop_id
            ORDER BY w.code,e.personnel_no,e.id""",null).use { c ->
            while(c.moveToNext()) rows.add((0 until c.columnCount).map { i ->
                if(i==18) t(if(c.getInt(i)==1) "فعال" else "غیرفعال") else t(c.getString(i) ?: "")
            })
        }
        return XlsxWriter.write(listOf(XlsxWriter.Sheet("کارکنان",rows)))
    }
    private fun norm(v:String)=EmployeeRules.normalizeDigits(v.trim())
        .replace("ي","ی").replace("ك","ک").replace("\u200c","")
        .replace(Regex("\\s+"),"").lowercase()
    private val aliases= listOf(
        listOf("کدکارگاه","کدکارگاه","workshopcode"),listOf("نامکارگاه","workshopname"),
        listOf("شمارهپرسنلی","کدپرسنلی","personnelno"),listOf("شمارهبیمه","شمارهبیمهشده","insuranceno"),
        listOf("نام","firstname"),listOf("نامخانوادگی","فامیلی","lastname"),
        listOf("نامپدر","fathername"),listOf("شمارهشناسنامه","birthcertno"),
        listOf("کدملی","شمارهملی","nationalid"),listOf("تاریختولد","birthdate"),
        listOf("شهرمحلصدور","محلصدور","issuecity"),listOf("جنسیت","gender"),
        listOf("ملیت","nationality"),listOf("عنوانشغل","شغل","jobtitle"),
        listOf("کدشغل","jobcode"),listOf("تاریخاستخدام","hiredate"),
        listOf("تاریخخاتمه","enddate"),listOf("شمارهحساب","شمارهشبا","bankaccount"),
        listOf("وضعیت","فعال","active")
    )
    fun import(db:SQLiteDatabase, sheet:List<List<String>>):Report {
        require(sheet.isNotEmpty()) { "فایل Excel خالی است." }
        val headerIndex=sheet.take(20).indices.maxByOrNull { i ->
            val h=sheet[i].map(::norm)
            aliases.count { a -> h.any { it in a } }
        } ?: 0
        val headers=sheet[headerIndex].map(::norm)
        val map=aliases.map { a -> headers.indexOfFirst { it in a } }
        val required=listOf(0,3,4,5,6,7,8,9,10,11,12,13,14)
        val missing=required.filter { map[it]<0 }
        require(missing.isEmpty()) { "ستون‌های الزامی یافت نشد: "+missing.joinToString("، "){columns[it]} }
        var inserted=0; var skipped=0
        db.beginTransaction()
        try {
            sheet.drop(headerIndex+1).forEachIndexed { offset,row ->
                if(row.all { it.isBlank() }) return@forEachIndexed
                fun v(i:Int)=map[i].takeIf { it>=0 }?.let { row.getOrNull(it)?.trim().orEmpty() }.orEmpty()
                val code=EmployeeRules.normalizeDigits(v(0))
                val workshopId=db.rawQuery("SELECT id FROM workshops WHERE code=? ORDER BY id LIMIT 1",arrayOf(code)).use { c ->
                    if(c.moveToFirst()) c.getLong(0) else null
                } ?: throw IllegalArgumentException("ردیف ${headerIndex+offset+2}: کارگاه با کد $code یافت نشد.")
                val national=EmployeeRules.normalizeDigits(v(8))
                val insurance=EmployeeRules.normalizeInsuranceNo(v(3))
                    ?: throw IllegalArgumentException("ردیف ${headerIndex+offset+2}: شماره بیمه نامعتبر است.")
                require(EmployeeRules.validNationalId(national)) { "ردیف ${headerIndex+offset+2}: کد ملی نامعتبر است." }
                require(EmployeeRules.validSolarDate(EmployeeRules.normalizeDigits(v(9)))) { "ردیف ${headerIndex+offset+2}: تاریخ تولد نامعتبر است." }
                val gender= v(11).let { if(it=="مرد"||it.equals("male",true)) "مرد" else if(it=="زن"||it.equals("female",true)) "زن" else "" }
                val nationality= v(12).let { if(it.contains("ایرانی")||it.equals("iranian",true)) "ایرانی" else if(it.isNotBlank()) "غیرایرانی" else "" }
                require(gender.isNotBlank() && nationality.isNotBlank()) { "ردیف ${headerIndex+offset+2}: جنسیت یا ملیت نامعتبر است." }
                val exists=db.rawQuery("SELECT 1 FROM employees WHERE workshop_id=? AND (national_id=? OR insurance_no=?) LIMIT 1",
                    arrayOf(workshopId.toString(),national,insurance)).use { it.moveToFirst() }
                if(exists){ skipped++; return@forEachIndexed }
                val hire=EmployeeRules.normalizeDigits(v(15)); val end=EmployeeRules.normalizeDigits(v(16))
                require(EmployeeRules.validEmploymentRange(hire,end)) { "ردیف ${headerIndex+offset+2}: بازه استخدام نامعتبر است." }
                val data=ContentValues().apply {
                    put("workshop_id",workshopId);put("national_id",national);put("insurance_no",insurance)
                    put("personnel_no",v(2).ifBlank { "" });put("first_name",v(4));put("last_name",v(5))
                    put("name",(v(4)+" "+v(5)).trim());put("father_name",v(6));put("birth_cert_no",EmployeeRules.normalizeDigits(v(7)))
                    put("birth_date",EmployeeRules.normalizeDigits(v(9)));put("issue_city",v(10));put("gender",gender)
                    put("nationality",nationality);put("job_title",v(13));put("job_code",EmployeeRules.normalizeDigits(v(14)))
                    put("hire_date",hire);put("end_date",end);put("bank_account",v(17))
                    put("active",if(v(18).contains("غیرفعال")) 0 else 1)
                }
                require(data.getAsString("first_name").isNotBlank() && data.getAsString("last_name").isNotBlank() &&
                    data.getAsString("father_name").isNotBlank() && data.getAsString("job_title").isNotBlank() &&
                    EmployeeRules.validJobCode(data.getAsString("job_code"))) {
                    "ردیف ${headerIndex+offset+2}: اطلاعات هویتی یا شغلی ناقص است."
                }
                if(v(2).isBlank()) {
                    val next=db.rawQuery("SELECT COALESCE(MAX(CAST(personnel_no AS INTEGER)),0)+1 FROM employees WHERE workshop_id=?",
                        arrayOf(workshopId.toString())).use { c->c.moveToFirst();c.getInt(0) }
                    data.put("personnel_no",next.toString().padStart(6,'0'))
                }
                db.insertOrThrow("employees",null,data);inserted++
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return Report(inserted,skipped)
    }
}
