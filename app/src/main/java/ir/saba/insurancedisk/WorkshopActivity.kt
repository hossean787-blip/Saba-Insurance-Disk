package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*

class WorkshopActivity : Activity() {
    private companion object {
        const val PICK_WORKSHOP_EXCEL = 201
        const val SAVE_WORKSHOP_TEMPLATE = 202
    }
    private lateinit var store: MainActivity.Store
    private lateinit var root: LinearLayout
    private lateinit var code: EditText
    private lateinit var contract: EditText
    private lateinit var name: EditText
    private lateinit var employer: EditText
    private lateinit var address: EditText
    private lateinit var rate: EditText
    private var selectedId: Long? = null
    private var employerId: Long? = null
    private var editing = false
    private val blue = SuraUi.primary
    private val gold = Color.rgb(234, 174, 52)
    private val ink = SuraUi.title
    private val muted = SuraUi.muted

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = SuraUi.charcoal
        store = MainActivity.Store(this)
        render()
    }

    private fun dp(value:Int):Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun shape(color:Int, radius:Int=16, stroke:Int=0):GradientDrawable =
        GradientDrawable().apply {
            setColor(color); cornerRadius=dp(radius).toFloat()
            if(stroke!=0) setStroke(dp(1),stroke)
        }

    private fun label(value:String,size:Float=14f,color:Int=ink):TextView =
        TextView(this).apply {
            text=value; textSize=size; setTextColor(color)
            gravity=Gravity.START or Gravity.CENTER_VERTICAL
        }

    private fun button(title:String, icon:String, color:Int, action:()->Unit):TextView =
        label("$icon  $title",14f,color).apply {
            gravity=Gravity.CENTER
            setTypeface(null,Typeface.BOLD)
            background=shape(Color.WHITE,13,SuraUi.line)
            elevation=dp(2).toFloat()
            SuraUi.touch(this@WorkshopActivity,this)
            setOnClickListener { action() }
        }

    private fun addButtonRow(actions:List<Triple<String,String,()->Unit>>) {
        val row=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; layoutDirection=View.LAYOUT_DIRECTION_RTL }
        actions.forEach { (title,icon,action) ->
            val item=button(title,icon,blue,action)
            row.addView(item,LinearLayout.LayoutParams(0,dp(56),1f).apply { setMargins(dp(3),dp(4),dp(3),dp(4)) })
        }
        root.addView(row)
    }

    private fun field(container:LinearLayout, title:String, decimal:Boolean=false, numeric:Boolean=false):EditText {
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=shape(Color.WHITE,12,SuraUi.line)
            setPadding(dp(10),dp(8),dp(10),dp(4))
        }
        box.addView(label(title,12f,muted))
        val edit=EditText(this).apply {
            textSize=15f; setTextColor(ink); setHintTextColor(muted)
            setSingleLine(title!="آدرس کارگاه")
            if(numeric) inputType=InputType.TYPE_CLASS_NUMBER or (if(decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
            isEnabled=false
            minHeight=dp(40)
        }
        box.addView(edit,LinearLayout.LayoutParams(-1,dp(46)))
        container.addView(box,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
        return edit
    }

    private fun pair(firstTitle:String, secondTitle:String, firstNumeric:Boolean=false, secondNumeric:Boolean=false):Pair<EditText,EditText> {
        val row=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; layoutDirection=View.LAYOUT_DIRECTION_RTL }
        val right=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val left=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        if(SuraUi.isCompact(this)) {
            row.orientation=LinearLayout.VERTICAL
            row.addView(right,LinearLayout.LayoutParams(-1,-2))
            row.addView(left,LinearLayout.LayoutParams(-1,-2))
        }else{
            row.addView(right,LinearLayout.LayoutParams(0,-2,1f).apply{leftMargin=dp(5)})
            row.addView(left,LinearLayout.LayoutParams(0,-2,1f).apply{rightMargin=dp(5)})
        }
        root.addView(row)
        return field(right,firstTitle,numeric=firstNumeric) to field(left,secondTitle,numeric=secondNumeric)
    }

    private fun render() {
        root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; layoutDirection=View.LAYOUT_DIRECTION_RTL
            setPadding(dp(15),dp(16),dp(15),dp(22))
            setBackgroundColor(SuraUi.canvas)
        }
        val scroll=ScrollView(this).apply { isFillViewport=true; addView(root) }
        scroll.clipToPadding=false
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            val top=if(android.os.Build.VERSION.SDK_INT>=30) insets.getInsets(android.view.WindowInsets.Type.statusBars()).top else insets.systemWindowInsetTop
            val bottom=if(android.os.Build.VERSION.SDK_INT>=30) insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom else insets.systemWindowInsetBottom
            view.setPadding(0,top,0,bottom+dp(12))
            insets
        }
        setContentView(SuraUi.mount(this,scroll,"workshops"))

        root.addView(SuraUi.banner(this,"مدیریت کارگاه‌ها","ثبت و سازماندهی اطلاعات کارگاه بیمه","building"),
            LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(14)})

        addButtonRow(listOf(
            Triple("جدید","＋",{ clear(true) }),
            Triple("ویرایش","✎",{ if(selectedId!=null) enable(true) else toast("ابتدا کارگاه را انتخاب کنید") }),
            Triple("حذف","×",{ deleteSelected() })
        ))
        addButtonRow(listOf(
            Triple("ثبت","✓",{ save() }),
            Triple("لغو","↶",{ clear(false) }),
            Triple("خروج","⌂",{ finish() })
        ))

        addButtonRow(listOf(
            Triple("ورود از اکسل","⇧",{ pickWorkshopExcel() }),
            Triple("نمونه اکسل","⇩",{ saveWorkshopTemplate() })
        ))

        root.addView(label("فهرست کارگاه‌ها",17f,blue).apply {
            setTypeface(null,Typeface.BOLD); setPadding(0,0,0,dp(9))
        })
        val table=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=shape(Color.WHITE,13,SuraUi.line)
            setPadding(dp(4),dp(4),dp(4),dp(4))
        }
        val tableScroll=HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=true
            background=shape(Color.WHITE,13,SuraUi.line)
            isFillViewport=true
        }
        tableScroll.addView(table,LinearLayout.LayoutParams(-2,-2))
        fun tableRow(columns:List<String>, header:Boolean, id:Long?=null, index:Int=0) {
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL; layoutDirection=View.LAYOUT_DIRECTION_RTL; gravity=Gravity.CENTER_VERTICAL
                background=shape(if(header) blue else if(index%2==0) Color.WHITE else SuraUi.pastel,6)
                if(id!=null) {
                    SuraUi.touch(this@WorkshopActivity,this,6)
                    setOnClickListener { load(id) }
                }
            }
            columns.forEachIndexed { columnIndex, value ->
                val cell=label(value,if(header) 12f else 12.5f,if(header) Color.WHITE else ink).apply {
                    gravity=Gravity.CENTER
                    maxLines=2
                    ellipsize=android.text.TextUtils.TruncateAt.END
                    setPadding(dp(6),dp(13),dp(6),dp(13))
                    if(header) setTypeface(null,Typeface.BOLD)
                }
                val widths=listOf(115,95,187,178)
                row.addView(cell,LinearLayout.LayoutParams(dp(widths[columnIndex]),dp(57)))
            }
            table.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(2) })
        }
        tableRow(listOf("کد کارگاه","ردیف پیمان","نام کارگاه","نام کارفرما"),true)
        var count=0
        store.readableDatabase.rawQuery(
            "SELECT id,code,contract_row,name,employer FROM workshops ORDER BY id DESC",
            null
        ).use { cursor ->
            while(cursor.moveToNext()) {
                val id=cursor.getLong(0)
                tableRow(listOf(cursor.getString(1) ?: "",
                    (cursor.getString(2) ?: "").takeUnless { it=="000" } ?: "—",
                    cursor.getString(3) ?: "", cursor.getString(4) ?: ""),false,id,count)
                count++
            }
        }
        root.addView(tableScroll,LinearLayout.LayoutParams(-1,-2).apply {
            bottomMargin=dp(7)
        })
        if(count==0)root.addView(label("هنوز کارگاهی برای نمایش ثبت نشده است.",13f,muted).apply{
            gravity=Gravity.CENTER
            background=shape(Color.WHITE,12,SuraUi.line)
            setPadding(dp(12),dp(18),dp(12),dp(18))
        },LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(9)})
        root.addView(label("برای دیدن همه ستون‌ها، جدول را افقی حرکت دهید.",12f,muted)
            .apply{setPadding(dp(5),0,dp(5),dp(12))})
        root.addView(label("اطلاعات کارگاه",17f,blue).apply {
            setTypeface(null,Typeface.BOLD); setPadding(0,0,0,dp(10))
        })
        val codes=pair("کد کارگاه","ردیف پیمان",true,true)
        code=codes.first; contract=codes.second
        val names=pair("نام کارگاه","نام کارفرما")
        name=names.first; employer=names.second
        address=field(root,"آدرس کارگاه")
        rate=field(root,"نرخ حق بیمه (%)",decimal=true,numeric=true)
    }

    private fun enable(value:Boolean) {
        editing=value
        listOf(code,contract,name,employer,address,rate).forEach { it.isEnabled=value }
        if(value) code.requestFocus()
    }

    private fun clear(startEditing:Boolean) {
        selectedId=null
        employerId=null
        listOf(code,contract,name,employer,address,rate).forEach { it.setText("") }
        enable(startEditing)
    }

    private fun load(id:Long) {
        store.readableDatabase.rawQuery(
            "SELECT code,contract_row,name,employer,address,insurance_rate,employer_id FROM workshops WHERE id=?",
            arrayOf(id.toString())
        ).use { cursor ->
            if(cursor.moveToFirst()) {
                selectedId=id
                employerId=if(cursor.isNull(6))null else cursor.getLong(6)
                listOf(code,contract,name,employer,address).forEachIndexed { i, edit ->
                    val value=cursor.getString(i) ?: ""
                    edit.setText(if(i==1 && value=="000") "" else value)
                }
                val percent=cursor.getDouble(5)
                rate.setText(if(percent==0.0) "" else percent.toString())
                enable(false)
            }
        }
    }

    private fun save() {
        if(!editing) { toast("ابتدا جدید یا ویرایش را انتخاب کنید");return }
        val raw=listOf(code,contract,name,employer,address,rate).map { it.text.toString().trim() }
        val values=raw.toMutableList()
        values[0]=EmployeeRules.normalizeDigits(values[0])
        values[1]=EmployeeRules.normalizeDigits(values[1])
        values[5]=EmployeeRules.normalizeDigits(values[5]).replace(',', '.')
        val percent=if(values[5].isBlank()) 0.0 else values[5].toDoubleOrNull()
        if(!values[0].matches(Regex("[0-9]{1,10}")) ||
            (values[1].isNotEmpty() && !values[1].matches(Regex("[0-9]{1,3}"))) ||
            values[2].isBlank() || values[3].isBlank() || values[4].isBlank() ||
            percent==null || !percent.isFinite() || percent<0 || percent>100) {
            toast("کد کارگاه باید ۱ تا ۱۰ رقم باشد؛ نام‌ها، آدرس، ردیف پیمان و نرخ را بررسی کنید")
            return
        }
        val row=values[1].ifBlank { "000" }.padStart(3,'0')
        val normalizedRow=row.trimStart('0').ifEmpty { "0" }
        val duplicate=store.readableDatabase.rawQuery(
            """SELECT id FROM workshops WHERE code=? AND
               ltrim(contract_row,'0')=? AND id<>?""",
            arrayOf(values[0],normalizedRow,(selectedId ?: -1L).toString())
        ).use { it.moveToFirst() }
        if(duplicate) { toast("این کد کارگاه و ردیف پیمان قبلاً ثبت شده است");return }
        val data=ContentValues().apply {
            put("code",values[0]);put("contract_row",row)
            put("name",values[2]);put("employer",values[3])
            put("address",values[4]);put("insurance_rate",percent)
        }
        try {
            val database=store.writableDatabase
            database.beginTransaction()
            try {
                val matchedEmployer=database.rawQuery(
                    "SELECT id FROM employers WHERE name=? LIMIT 1",arrayOf(values[3])
                ).use { c -> if(c.moveToFirst())c.getLong(0) else null }
                val linkedEmployer=matchedEmployer ?: database.insertOrThrow(
                    "employers",null,ContentValues().apply {
                        put("name",values[3]);put("created_at",System.currentTimeMillis())
                    }
                )
                data.put("employer_id",linkedEmployer)
                val id=selectedId
                val savedId=if(id==null) database.insertOrThrow("workshops",null,data)
                else {
                    val changed=database.update("workshops",data,"id=?",arrayOf(id.toString()))
                    check(changed==1) { "کارگاه انتخاب‌شده دیگر وجود ندارد؛ فهرست را تازه‌سازی کنید." }
                    id
                }
                AuditLog.write(database,if(id==null)"create" else "update","workshops",savedId,
                    "کارگاه ${values[2]} (${values[0]})")
                database.setTransactionSuccessful()
            } finally { database.endTransaction() }
            toast("اطلاعات کارگاه ذخیره شد")
            render()
        } catch(e:Exception) { toast("ذخیره کارگاه انجام نشد: ${e.message ?: "خطای نامشخص"}") }
    }

    private fun pickWorkshopExcel() {
        val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
            type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        }
        startActivityForResult(intent, PICK_WORKSHOP_EXCEL)
    }

    private fun saveWorkshopTemplate() {
        val intent = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
            type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            putExtra(android.content.Intent.EXTRA_TITLE, "نمونه_ورود_کارگاه‌ها.xlsx")
        }
        startActivityForResult(intent, SAVE_WORKSHOP_TEMPLATE)
    }

    @Deprecated("Activity result API kept for minSdk compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            SAVE_WORKSHOP_TEMPLATE -> {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { it.write(WorkshopExcel.template()) }
                        ?: error("فایل خروجی ایجاد نشد.")
                }.onSuccess {
                    toast("نمونه اکسل کارگاه‌ها ذخیره شد")
                }.onFailure {
                    toast("ذخیره نمونه اکسل ناموفق بود: ${it.message}")
                }
            }
            PICK_WORKSHOP_EXCEL -> {
                Thread {
                    val result = runCatching {
                        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("فایل انتخاب‌شده قابل خواندن نیست.")
                        WorkshopExcel.parse(bytes)
                    }
                    runOnUiThread {
                        result.fold({ report ->
                            if (report.rows.isEmpty()) {
                                val detail = report.issues.take(10).joinToString("\n")
                                AlertDialog.Builder(this)
                                    .setTitle("کارگاه معتبری پیدا نشد")
                                    .setMessage(if (detail.isBlank()) "ردیف داده‌ای در فایل وجود ندارد." else detail)
                                    .setPositiveButton("بستن", null).show()
                                return@fold
                            }
                            val message = buildString {
                                append("کارگاه‌های معتبر: ${report.rows.size}\n")
                                append("ردیف‌های خالی: ${report.emptyRows}\n")
                                append("ردیف‌های دارای خطا: ${report.issues.size}")
                                if (report.issues.isNotEmpty()) {
                                    append("\n\n")
                                    append(report.issues.take(8).joinToString("\n"))
                                    if (report.issues.size > 8) append("\n… و ${report.issues.size - 8} خطای دیگر")
                                }
                                append("\n\nردیف‌های معتبر ثبت شوند؟ موارد تکراری ثبت نخواهند شد.")
                            }
                            AlertDialog.Builder(this)
                                .setTitle("پیش‌نمایش ورود کارگاه‌ها")
                                .setMessage(message)
                                .setPositiveButton("ثبت کارگاه‌ها") { _, _ ->
                                    Thread {
                                        val imported = runCatching {
                                            WorkshopExcel.apply(store.writableDatabase, report.rows)
                                        }
                                        runOnUiThread {
                                            imported.fold({ summary ->
                                                selectedId = null
                                                employerId = null
                                                render()
                                                toast("ورود انجام شد؛ ثبت‌شده: ${summary.inserted}، تکراری: ${summary.duplicates}، خطادار: ${report.issues.size}")
                                            }, { error ->
                                                toast("ثبت کارگاه‌ها ناموفق بود: ${error.message}")
                                            })
                                        }
                                    }.start()
                                }
                                .setNegativeButton("انصراف", null)
                                .show()
                        }, { error ->
                            AlertDialog.Builder(this)
                                .setTitle("خواندن فایل ناموفق بود")
                                .setMessage(error.message ?: "فایل اکسل معتبر نیست.")
                                .setPositiveButton("بستن", null).show()
                        })
                    }
                }.start()
            }
        }
    }

    private fun deleteSelected() {
        val id=selectedId ?: run { toast("ابتدا کارگاه را انتخاب کنید");return }
        val count=store.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM employees WHERE workshop_id=?",arrayOf(id.toString())
        ).use { it.moveToFirst();it.getInt(0) }
        if(count>0) { toast("کارگاه دارای کارمند است و حذف نمی‌شود");return }
        val lists=store.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM insurance_lists WHERE workshop_id=?",arrayOf(id.toString())
        ).use { it.moveToFirst();it.getInt(0) }
        if(lists>0){toast("کارگاه دارای لیست بیمه است و برای حفظ سوابق حذف نمی‌شود");return}
        AlertDialog.Builder(this).setTitle("حذف کارگاه")
            .setMessage("کارگاه انتخاب‌شده حذف شود؟")
            .setPositiveButton("حذف") { _,_->
                val database=store.writableDatabase
                val deleted=database.delete("workshops","id=?",arrayOf(id.toString()))
                if(deleted==1) {
                    AuditLog.write(database,"delete","workshops",id,"کارگاه حذف شد")
                    selectedId=null
                    employerId=null
                    render()
                    toast("کارگاه حذف شد")
                } else {
                    selectedId=null
                    employerId=null
                    toast("کارگاه پیدا نشد؛ فهرست را دوباره بررسی کنید")
                    render()
                }
            }.setNegativeButton("انصراف",null).show()
    }

    private fun toast(message:String) = Toast.makeText(this,message,Toast.LENGTH_LONG).show()
}
