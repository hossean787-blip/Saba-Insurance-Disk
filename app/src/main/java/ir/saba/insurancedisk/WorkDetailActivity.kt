package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*

/** RTL monthly work-detail editor. Existing SQLite schema and historical rows are retained. */
class WorkDetailActivity : Activity() {
    private data class InsuranceList(val id:Long,val workshopId:Long,val workshop:String,val year:Int,val month:Int,val number:Int)
    private data class Employee(val id:Long,val name:String,val insurance:String)
    private data class Item(
        val id:Long,val employeeId:Long,val name:String,val insurance:String,
        val days:Int,val dailyWage:Long,val benefits:Long,val workshopId:Long?,
        val personnelNumber:String="",
        val seniorityDaily:Long=0L,
        val maritalAllowance:Long=0L,
        val nonSubjectBenefits:Long=0L,
        val completed:Boolean=false,
        val hardshipEligible:Boolean=false,
        val startDate:String="",
        val leaveDate:String="",
        val subjectNonrecurring:Long=0L,
        val jobTitle:String="",
        val jobCode:String=""
    )

    private val store by lazy { MainActivity.Store(this) }
    private val blue=SuraUi.primary
    private val ink=SuraUi.title
    private val muted=SuraUi.muted
    private val pale=SuraUi.pastel
    private val border=SuraUi.line
    private val danger=Color.rgb(164,68,40)

    private lateinit var root:LinearLayout
    private lateinit var listPicker:Spinner
    private lateinit var employeePicker:Spinner
    private lateinit var searchField:EditText
    private lateinit var daysField:EditText
    private lateinit var wageField:EditText
    private lateinit var benefitField:EditText
    private lateinit var seniorityField:EditText
    private lateinit var maritalField:EditText
    private lateinit var nonSubjectField:EditText
    private lateinit var subjectNonrecurringField:EditText
    private lateinit var startDateField:EditText
    private lateinit var leaveDateField:EditText
    private lateinit var jobInfo:TextView
    private lateinit var hardshipField:CheckBox
    private lateinit var preview:TextView
    private lateinit var formStatus:TextView
    private lateinit var table:LinearLayout
    private lateinit var tableScroll:HorizontalScrollView
    private lateinit var rowsCount:TextView
    private lateinit var summary:LinearLayout

    private var lists=listOf<InsuranceList>()
    private var employees=listOf<Employee>()
    private var selectedItemId:Long?=null
    private var selectedEmployeeId:Long?=null
    private var editing=false
    private var query=""

    private fun dp(n:Int)=(n*resources.displayMetrics.density+0.5f).toInt()
    private fun shape(color:Int,radius:Int=12,stroke:Int=0)=GradientDrawable().apply {
        setColor(color);cornerRadius=dp(radius).toFloat()
        if(stroke!=0)setStroke(dp(1),stroke)
    }
    private fun label(value:String,size:Float=14f,color:Int=ink)=TextView(this).apply {
        text=value;textSize=size;setTextColor(color);gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
    }
    private fun title(value:String)=label(value,17f,blue).apply {
        setTypeface(null,Typeface.BOLD)
        setPadding(0,dp(9),0,dp(8))
    }
    private fun amount(n:Long)=String.format(java.util.Locale.US,"%,d",n)
    private fun two(n:Int)=n.toString().padStart(2,'0')
    private fun toast(message:String)=Toast.makeText(this,message,Toast.LENGTH_LONG).show()
    private fun action(name:String,symbol:String,callback:()->Unit)=
        label("$symbol  $name",13.5f,blue).apply {
            gravity=Gravity.CENTER
            setTypeface(null,Typeface.BOLD)
            background=shape(Color.WHITE,12,border)
            elevation=dp(2).toFloat()
            SuraUi.touch(this@WorkDetailActivity,this)
            setOnClickListener { callback() }
        }
    private fun toolbar(vararg actions:Triple<String,String,()->Unit>) {
        val row=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
        }
        actions.forEach { (name,icon,callback) ->
            row.addView(action(name,icon,callback),
                LinearLayout.LayoutParams(0,dp(52),1f).apply {
                    setMargins(dp(3),dp(4),dp(3),dp(4))
                })
        }
        root.addView(row)
    }
    private fun frame(title:String,view:View)=LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL
        background=shape(Color.rgb(251,253,255),11,border)
        setPadding(dp(9),dp(8),dp(9),dp(4))
        addView(label(title,12f,muted))
        addView(view,LinearLayout.LayoutParams(-1,dp(45)))
    }
    private fun numberInput(hintText:String)=EditText(this).apply {
        hint=hintText
        inputType=InputType.TYPE_CLASS_NUMBER
        textSize=15f
        setTextColor(ink)
        setHintTextColor(muted)
        gravity=Gravity.CENTER
        setSingleLine(true)
    }
    private fun currentList():InsuranceList?=lists.getOrNull(listPicker.selectedItemPosition)
    // Spinner position 0 is the label "انتخاب کارمند", not an employee.
    private fun selectedEmployee():Employee?=
        WorkDetailRules.fromPlaceholder(employees,employeePicker.selectedItemPosition)

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor=SuraUi.charcoal
        loadLists()
        render()
    }
    private fun loadLists() {
        val found=mutableListOf<InsuranceList>()
        store.readableDatabase.rawQuery(
            """SELECT l.id,l.workshop_id,w.name,l.year,l.month,l.list_number
               FROM insurance_lists l JOIN workshops w ON w.id=l.workshop_id
               ORDER BY l.year DESC,l.month DESC,l.id DESC""",null
        ).use { c ->
            while(c.moveToNext())found.add(InsuranceList(
                c.getLong(0),c.getLong(1),c.getString(2),
                c.getInt(3),c.getInt(4),c.getInt(5)
            ))
        }
        lists=found
    }
    private fun render() {
        root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            setPadding(dp(15),dp(16),dp(15),dp(27))
            setBackgroundColor(SuraUi.canvas)
        }
        val scroll=ScrollView(this).apply {
            isFillViewport=true;clipToPadding=false;addView(root)
        }
        scroll.setOnApplyWindowInsetsListener { view,insets ->
            val top=if(android.os.Build.VERSION.SDK_INT>=30)
                insets.getInsets(android.view.WindowInsets.Type.statusBars()).top
                else insets.systemWindowInsetTop
            val bottom=if(android.os.Build.VERSION.SDK_INT>=30)
                insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
                else insets.systemWindowInsetBottom
            view.setPadding(0,top,0,bottom+dp(12))
            insets
        }
        setContentView(SuraUi.mount(this,scroll,"details"))
        root.addView(SuraUi.banner(this,"ریزکارکرد کارکنان","روزهای کارکرد، دستمزد و مزایای مشمول","details"),
            LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(14)})

        toolbar(
            Triple("جدید","＋",{newItem()}),
            Triple("ویرایش","✎",{editItem()}),
            Triple("حذف","×",{deleteItem()})
        )
        toolbar(
            Triple("ثبت","✓",{saveItem()}),
            Triple("لغو","↶",{resetForm()}),
            Triple("خروج","⌂",{finish()})
        )

        if(lists.isEmpty()) {
            root.addView(label(
                "هنوز لیست بیمه ماهانه‌ای ثبت نشده است. ابتدا در بخش «لیست بیمه» یک لیست ایجاد کنید.",
                14f,muted
            ).apply {setPadding(dp(10),dp(24),dp(10),dp(24))})
            return
        }

        root.addView(title("انتخاب لیست ماهانه"))
        listPicker=Spinner(this).apply {
            adapter=ArrayAdapter(this@WorkDetailActivity,
                android.R.layout.simple_spinner_dropdown_item,
                lists.map { "${it.workshop}  •  ${two(it.year%100)}/${two(it.month)}  •  ${two(it.number)}" }
            )
        }
        val requestedListId=intent.getLongExtra("list_id",-1L)
        val requestedIndex=lists.indexOfFirst{it.id==requestedListId}
        if(requestedIndex>=0)listPicker.setSelection(requestedIndex)
        root.addView(frame("کارگاه، دوره و شماره لیست",listPicker),
            LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(14)})

        val searchRow=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            gravity=Gravity.CENTER_VERTICAL
            background=shape(Color.WHITE,14,border)
            setPadding(dp(9),dp(5),dp(9),dp(5))
        }
        searchField=EditText(this).apply {
            hint="جست‌وجوی نام، شماره بیمه یا پرسنلی"
            textSize=13f
            setSingleLine(true)
            setTextColor(ink)
            setHintTextColor(muted)
        }
        searchRow.addView(searchField,LinearLayout.LayoutParams(0,dp(47),1f))
        searchRow.addView(action(if(SuraUi.isCompact(this)) "" else "جست‌وجو","⌕") {
            query=searchField.text.toString().trim()
            refreshRows()
        }.apply { contentDescription="جست‌وجوی ریزکارکرد" },LinearLayout.LayoutParams(dp(if(SuraUi.isCompact(this)) 54 else 107),dp(48)))
        root.addView(searchRow,LinearLayout.LayoutParams(-1,-2).apply {
            bottomMargin=dp(12)
        })

        root.addView(title("فهرست ریزکارکرد این لیست"))
        rowsCount=label("",12f,muted).apply {
            setPadding(0,0,0,dp(8))
        }
        root.addView(rowsCount)
        tableScroll=HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=true
            background=shape(Color.WHITE,14,border)
        }
        table=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(4),dp(4),dp(4),dp(4))
        }
        tableScroll.addView(table)
        root.addView(tableScroll,LinearLayout.LayoutParams(-1,-2))
        root.addView(label("برای ویرایش، یک ردیف انتخاب کنید؛ جدول افقی پیمایش می‌شود.",
            12f,muted).apply {
            setPadding(0,dp(6),0,dp(12))
        })

        root.addView(title("ثبت و ویرایش کارکرد"))
        formStatus=label("",12f,muted).apply {
            setPadding(0,0,0,dp(8))
        }
        root.addView(formStatus)
        val editor=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=shape(Color.WHITE,14,border)
            setPadding(dp(12),dp(12),dp(12),dp(3))
        }
        employeePicker=Spinner(this)
        editor.addView(frame("انتخاب کارمند *",employeePicker),
            LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(10)})
        daysField=numberInput("۰ تا ۳۱")
        wageField=numberInput("ریال")
        benefitField=numberInput("ریال")
        seniorityField=numberInput("مبلغ روزانه به ریال")
        maritalField=numberInput("مبلغ ماهانه به ریال")
        nonSubjectField=numberInput("مبلغ غیرمشمول به ریال")
        subjectNonrecurringField=numberInput("مبلغ مشمول غیرمستمر به ریال")
        startDateField=EditText(this).apply { hint="مثلاً ۱۴۰۵/۰۱/۰۱";textSize=15f;setTextColor(ink);gravity=Gravity.CENTER;setSingleLine(true) }
        leaveDateField=EditText(this).apply { hint="در صورت ترک کار";textSize=15f;setTextColor(ink);gravity=Gravity.CENTER;setSingleLine(true) }
        jobInfo=label("عنوان شغل: —  |  کد شغل: —",13f,blue).apply { background=shape(pale,10);setPadding(dp(10),dp(11),dp(10),dp(11)) }
        val formRow=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
        }
        listOf(
            frame("روزهای کارکرد *",daysField),
            frame("مزد روزانه *",wageField)
        ).forEach { frame ->
            if(SuraUi.isCompact(this)) {
                formRow.orientation=LinearLayout.VERTICAL
                formRow.addView(frame,LinearLayout.LayoutParams(-1,-2).apply {
                    bottomMargin=dp(8)
                })
            }else{
                formRow.addView(frame,LinearLayout.LayoutParams(0,-2,1f).apply {
                    leftMargin=dp(3);rightMargin=dp(3)
                })
            }
        }
        editor.addView(formRow,LinearLayout.LayoutParams(-1,-2).apply {
            bottomMargin=dp(10)
        })
        editor.addView(frame("مزایای ماهانه مشمول (۵۲٬۰۰۰٬۰۰۰ ریال برای ماه کامل)",benefitField),
            LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(9)})
        editor.addView(frame("پایه سنوات روزانه (ریال)",seniorityField),
            LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(9)})
        editor.addView(frame("حق تأهل (۵٬۰۰۰٬۰۰۰ ریال برای ماه کامل)",maritalField),
            LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(9)})
        editor.addView(frame("مزایای ماهانه مشمول (غیرمستمر) ریال",subjectNonrecurringField),LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(8)})
        editor.addView(frame("مزایای غیرمشمول (ریال)",nonSubjectField),
            LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(8)})
        editor.addView(title("اطلاعات تکمیلی کارمند"))
        editor.addView(frame("تاریخ شروع به کار",startDateField),LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(8)})
        editor.addView(frame("تاریخ ترک کار (در صورت وجود)",leaveDateField),LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(8)})
        editor.addView(jobInfo,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(8)})
        hardshipField=CheckBox(this).apply {
            text="این کارمند در این ماه مشمول مشاغل سخت و زیان‌آور است (با تأیید مرجع قانونی)"
            textSize=12.5f;setTextColor(ink)
        }
        editor.addView(hardshipField,LinearLayout.LayoutParams(-1,-2).apply {
            bottomMargin=dp(8)
        })
        editor.addView(label(
            "مزایای ماهانه مشمول و حق تأهل با واردکردن روزکارکرد، متناسب با تعداد روزهای همان ماه (۳۰ یا ۳۱ روز و اسفند) محاسبه می‌شوند. برای فرد غیرمشمول، مبلغ مربوط را صفر کنید.",
            11.5f,muted).apply{setPadding(dp(6),0,dp(6),dp(13))})
        preview=label("جمع دستمزد و مزایا: —",14f,blue).apply {
            setTypeface(null,Typeface.BOLD)
            setPadding(dp(9),dp(12),dp(9),dp(12))
            background=shape(pale,9)
        }
        editor.addView(preview,LinearLayout.LayoutParams(-1,-2).apply {
            bottomMargin=dp(11)
        })
        root.addView(editor)

        root.addView(title("خلاصه ریزکارکرد ماهانه"))
        summary=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        root.addView(summary)
        root.addView(label(
            "مزایای مشمول در مبنای بیمه لحاظ می‌شوند؛ مزایای غیرمشمول تنها در جمع پرداختی وارد می‌شوند. محاسبه حق بیمه در لیست ماهانه است.",
            12f,muted
        ).apply {setPadding(dp(5),dp(11),dp(5),dp(14))})

        val watcher=object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
            override fun afterTextChanged(s:Editable?){updatePreview()}
        }
        daysField.addTextChangedListener(watcher)
        daysField.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
            override fun afterTextChanged(s:Editable?){updateMonthlyAllowances()}
        })
        wageField.addTextChangedListener(watcher)
        benefitField.addTextChangedListener(watcher)
        seniorityField.addTextChangedListener(watcher)
        maritalField.addTextChangedListener(watcher)
        nonSubjectField.addTextChangedListener(watcher)
        subjectNonrecurringField.addTextChangedListener(watcher)

        listPicker.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?){}
            override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:View?,position:Int,id:Long){
                changeList()
            }
        }
        changeList()
    }
    private fun insuredRate(listId:Long):Int = store.readableDatabase.rawQuery(
        "SELECT insured_rate_bps FROM insurance_lists WHERE id=?",arrayOf(listId.toString())
    ).use{if(it.moveToFirst())it.getInt(0) else 700}

    private fun findEmployee(){
        val options=arrayOf("جست‌وجو با شماره بیمه","جست‌وجو با نام خانوادگی")
        AlertDialog.Builder(this).setTitle("روش پیدا کردن کارمند").setItems(options){_,which->
            val input=EditText(this).apply{hint=if(which==0)"شماره بیمه" else "نام خانوادگی";setSingleLine(true)}
            AlertDialog.Builder(this).setTitle(options[which]).setView(input)
                .setPositiveButton("جست‌وجو"){_,_->
                    val key=EmployeeRules.normalizeDigits(input.text.toString().trim())
                    if(key.isBlank()){toast("عبارت جست‌وجو را وارد کنید");return@setPositiveButton}
                    val matches=employees.filter{e->if(which==0)EmployeeRules.normalizeDigits(e.insurance).contains(key) else e.name.substringAfterLast(" ").contains(key,true)}
                    if(matches.isEmpty()){toast("کارمندی پیدا نشد");return@setPositiveButton}
                    AlertDialog.Builder(this).setTitle("انتخاب کارمند")
                        .setItems(matches.map{"${it.name} • ${it.insurance}"}.toTypedArray()){_,index->
                            val employee=matches[index]
                            employeePicker.setSelection(employees.indexOfFirst{it.id==employee.id}+1)
                            selectedEmployeeId=employee.id
                            store.readableDatabase.rawQuery("SELECT COALESCE(job_title,''),COALESCE(job_code,'') FROM employees WHERE id=?",arrayOf(employee.id.toString())).use{c->
                                if(c.moveToFirst())jobInfo.text="عنوان شغل: ${c.getString(0)}  |  کد شغل: ${c.getString(1)}"
                            }
                            formStatus.text="کارمند انتخاب شد؛ اطلاعات کارکرد را وارد کنید."
                        }.setNegativeButton("انصراف",null).show()
                }.setNegativeButton("انصراف",null).show()
        }.setNegativeButton("انصراف",null).show()
    }
    private fun changeList() {
        selectedItemId=null
        selectedEmployeeId=null
        employees=mutableListOf<Employee>().also { found ->
            val list=currentList()
            if(list!=null)store.readableDatabase.rawQuery(
                """SELECT id,first_name,last_name,insurance_no FROM employees
                   ORDER BY last_name,first_name""",null
            ).use { c->
                while(c.moveToNext())found.add(Employee(
                    c.getLong(0),"${c.getString(1)} ${c.getString(2)}",c.getString(3)
                ))
            }
        }
        employeePicker.adapter=ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("انتخاب کارمند")+employees.map {"${it.name}  •  ${it.insurance}"}
        )
        resetForm()
        refreshRows()
    }
    private fun enableEdit(value:Boolean,isNew:Boolean=false) {
        editing=value
        employeePicker.isEnabled=value && isNew
        daysField.isEnabled=value
        wageField.isEnabled=value
        benefitField.isEnabled=value
        seniorityField.isEnabled=value
        maritalField.isEnabled=value
        nonSubjectField.isEnabled=value
        subjectNonrecurringField.isEnabled=value
        startDateField.isEnabled=value
        leaveDateField.isEnabled=value
        hardshipField.isEnabled=value
        updatePreview()
    }
    private fun resetForm() {
        if(!::employeePicker.isInitialized)return
        selectedItemId=null
        selectedEmployeeId=null
        employeePicker.setSelection(0)
        daysField.setText("")
        wageField.setText("")
        benefitField.setText("")
        seniorityField.setText("")
        maritalField.setText("")
        nonSubjectField.setText("")
        subjectNonrecurringField.setText("")
        startDateField.setText("")
        leaveDateField.setText("")
        jobInfo.text="عنوان شغل: —  |  کد شغل: —"
        hardshipField.isChecked=false
        enableEdit(false)
        formStatus.text=if(employees.isEmpty())
            "هنوز کارمندی ثبت نشده است؛ ابتدا اطلاعات فرد را در بخش کارکنان ثبت کنید."
            else "برای ثبت کارکرد جدید «جدید» و برای اصلاح یک سطر را انتخاب کنید."
        refreshRows()
    }
    private fun newItem() {
        if(!::employeePicker.isInitialized){toast("ابتدا لیست ماهانه ثبت کنید");return}
        resetForm()
        if(employees.isEmpty()){toast("کارمند مرتبط با این کارگاه پیدا نشد");return}
        enableEdit(true,isNew=true)
        benefitField.setText("52000000")
        seniorityField.setText("0")
        maritalField.setText("5000000")
        nonSubjectField.setText("0")
        subjectNonrecurringField.setText("0")
        hardshipField.isChecked=false
        findEmployee()
    }
    private fun editItem() {
        if(!::employeePicker.isInitialized){toast("لیست ماهانه‌ای موجود نیست");return}
        if(selectedItemId==null){toast("ابتدا یک ردیف را از جدول انتخاب کنید");return}
        val selected=selectedEmployeeId
        if(selected==null || employees.none{it.id==selected}){
            toast("کارمند این ردیف در فهرست کارکنان پیدا نشد")
            return
        }
        enableEdit(true,isNew=false)
        formStatus.text="ویرایش کارکرد فعال است؛ بعد از اصلاح، «ثبت» را بزنید."
    }
    private fun selectItem(item:Item) {
        selectedItemId=item.id
        selectedEmployeeId=item.employeeId
        daysField.setText(item.days.toString())
        wageField.setText(item.dailyWage.toString())
        benefitField.setText(item.benefits.toString())
        seniorityField.setText(item.seniorityDaily.toString())
        maritalField.setText(item.maritalAllowance.toString())
        nonSubjectField.setText(item.nonSubjectBenefits.toString())
        hardshipField.isChecked=item.hardshipEligible
        val index=employees.indexOfFirst{it.id==item.employeeId}
        employeePicker.setSelection(index+1)
        enableEdit(false)
        startDateField.setText(item.startDate)
        leaveDateField.setText(item.leaveDate)
        subjectNonrecurringField.setText(item.subjectNonrecurring.toString())
        jobInfo.text="عنوان شغل: ${item.jobTitle}  |  کد شغل: ${item.jobCode}"
        formStatus.text=if(index<0)
            "کارمند این ردیف در فهرست کارکنان موجود نیست؛ اطلاعات سابقه حفظ شده است."
            else "ردیف انتخاب شد؛ برای تغییر مقادیر، دکمه «ویرایش» را بزنید."
        refreshRows()
    }
    private fun updateMonthlyAllowances() {
        if(!editing || !::daysField.isInitialized)return
        val list=currentList() ?: return
        val days=WorkDetailRules.parseNonnegative(daysField.text.toString())?.toInt() ?: return
        if(days>WorkDetailRules.maxDays(list.month,list.year))return
        val benefitEnabled=(WorkDetailRules.parseNonnegative(benefitField.text.toString()) ?: 0L)>0L
        val maritalEnabled=(WorkDetailRules.parseNonnegative(maritalField.text.toString()) ?: 0L)>0L
        if(benefitEnabled){
            val value=WorkDetailRules.prorateMonthlyAmount(52_000_000L,days,list.month,list.year) ?: return
            if(benefitField.text.toString()!=value.toString())benefitField.setText(value.toString())
        }
        if(maritalEnabled){
            val value=WorkDetailRules.prorateMonthlyAmount(5_000_000L,days,list.month,list.year) ?: return
            if(maritalField.text.toString()!=value.toString())maritalField.setText(value.toString())
        }
    }

    private fun updatePreview() {
        if(!::preview.isInitialized || !::daysField.isInitialized)return
        val d=daysField.text.toString()
        val w=wageField.text.toString()
        val b=benefitField.text.toString()
        val month=currentList()?.month ?: 0
        val list=currentList()
        val result=WorkDetailRules.calculateExtended(d,w,b,seniorityField.text.toString(),maritalField.text.toString(),nonSubjectField.text.toString(),subjectNonrecurringField.text.toString(),month,list?.year,list?.let{insuredRate(it.id)} ?: 700)
        preview.text=if(result==null)"مقادیر را برای محاسبه تکمیل کنید" else "دستمزد ماهانه مشمول: ${amount(result.wageMonthly)} ریال\nجمع مزایای مشمول و حق تأهل: ${amount(result.subjectAllowances)} ریال\nجمع دستمزد و مزایای مشمول: ${amount(result.subjectTotal)} ریال\nجمع دستمزد و مزایای مشمول و غیرمشمول: ${amount(result.grossTotal)} ریال\nحق بیمه سهم بیمه‌شده: ${amount(result.insuredShare)} ریال"
    }
    private fun saveItem() {
        if(!::employeePicker.isInitialized || !editing){
            toast("ابتدا «جدید» یا «ویرایش» را انتخاب کنید")
            return
        }
        val list=currentList() ?: run{toast("لیست ماهانه موجود نیست");return}
        val employee=selectedEmployee() ?: run{toast("کارمند را انتخاب کنید");return}
        val computed=WorkDetailRules.calculateExtended(
            daysField.text.toString(),wageField.text.toString(),
            benefitField.text.toString(),seniorityField.text.toString(),
            maritalField.text.toString(),nonSubjectField.text.toString(),subjectNonrecurringField.text.toString(),list.month,list.year,insuredRate(list.id)
        ) ?: run{toast("روز کارکرد یا مبالغ معتبر نیستند؛ سقف روزها را بررسی کنید");return}
        if(selectedItemId!=null && employee.id!=selectedEmployeeId){
            toast("کارمند ردیف ثبت‌شده قابل تغییر نیست");return
        }
        val db=store.writableDatabase
        val valid=db.rawQuery(
            "SELECT 1 FROM employees WHERE id=? LIMIT 1",
            arrayOf(employee.id.toString())
        ).use{it.moveToFirst()}
        if(!valid){toast("کارمند انتخاب‌شده دیگر در فهرست کارکنان وجود ندارد");return}
        val id=selectedItemId
        val duplicate=db.rawQuery(
            "SELECT 1 FROM insurance_list_items WHERE list_id=? AND employee_id=? AND id<>? LIMIT 1",
            arrayOf(list.id.toString(),employee.id.toString(),(id?:-1L).toString())
        ).use{it.moveToFirst()}
        if(duplicate){toast("برای این کارمند قبلاً کارکرد ثبت شده است؛ سطر او را ویرایش کنید");return}

        val startDate=EmployeeRules.normalizeDigits(startDateField.text.toString().trim())
        val leaveDate=EmployeeRules.normalizeDigits(leaveDateField.text.toString().trim())
        if(startDate.isNotEmpty() && !EmployeeRules.validSolarDate(startDate)){toast("تاریخ شروع به کار معتبر نیست");return}
        if(leaveDate.isNotEmpty() && !EmployeeRules.validSolarDate(leaveDate)){toast("تاریخ ترک کار معتبر نیست");return}
        if(startDate.isNotEmpty() && leaveDate.isNotEmpty() && leaveDate<startDate){toast("تاریخ ترک کار نمی‌تواند قبل از شروع به کار باشد");return}
        val data=ContentValues().apply {
            put("list_id",list.id)
            put("employee_id",employee.id)
            put("days",computed.days)
            put("daily_wage",computed.dailyWage)
            put("benefits",computed.benefits)
            put("seniority_daily",computed.seniorityDaily)
            put("marital_allowance",computed.maritalAllowance)
            put("non_subject_benefits",computed.nonSubjectBenefits)
            put("subject_nonrecurring_benefits",computed.subjectNonrecurringBenefits)
            put("work_start_date",startDate)
            put("work_leave_date",leaveDate)
            put("work_detail_completed",1)
            put("hardship_eligible",if(hardshipField.isChecked)1 else 0)
        }
        try {
            db.beginTransaction()
            var savedId:Long?=null
            try {
                savedId=if(id==null)db.insertOrThrow("insurance_list_items",null,data)
                else {
                    if(db.update("insurance_list_items",data,
                        "id=? AND list_id=?",arrayOf(id.toString(),list.id.toString()))!=1)
                        throw IllegalStateException("ردیف انتخاب‌شده یافت نشد")
                    id
                }
                db.setTransactionSuccessful()
            }finally{db.endTransaction()}
            val rowId=savedId
            resetForm()
            if(rowId!=null)loadItemById(rowId)
            refreshRows()
            toast("ریزکارکرد با موفقیت ذخیره شد")
        }catch(ex:Exception){
            toast("خطا در ثبت ریزکارکرد؛ اطلاعات تکراری یا نامعتبر است")
        }
    }
    private fun loadItemById(id:Long){
        val list=currentList() ?:return
        store.readableDatabase.rawQuery(
            """SELECT i.id,i.employee_id,COALESCE(e.first_name,''),
                      COALESCE(e.last_name,''),COALESCE(e.insurance_no,''),
                      i.days,i.daily_wage,i.benefits,e.workshop_id,
                      i.seniority_daily,i.marital_allowance,i.non_subject_benefits,
                      i.work_detail_completed,i.hardship_eligible,
                      i.work_start_date,i.work_leave_date,i.subject_nonrecurring_benefits,
                      COALESCE(e.job_title,''),COALESCE(e.job_code,'')
               FROM insurance_list_items i LEFT JOIN employees e ON e.id=i.employee_id
               WHERE i.id=? AND i.list_id=?""",
            arrayOf(id.toString(),list.id.toString())
        ).use{c->
            if(c.moveToFirst())selectItem(Item(
                c.getLong(0),c.getLong(1),
                "${c.getString(2)} ${c.getString(3)}",
                c.getString(4),c.getInt(5),c.getLong(6),c.getLong(7),
                if(c.isNull(8))null else c.getLong(8),"",
                c.getLong(9),c.getLong(10),c.getLong(11),c.getInt(12)==1,c.getInt(13)==1,
                c.getString(14) ?: "",c.getString(15) ?: "",c.getLong(16),
                c.getString(17) ?: "",c.getString(18) ?: ""
            ))
        }
    }
    private fun deleteItem() {
        if(!::employeePicker.isInitialized){toast("لیستی وجود ندارد");return}
        val itemId=selectedItemId ?: run{toast("ابتدا یک ردیف از جدول انتخاب کنید");return}
        val listId=currentList()?.id ?:return
        AlertDialog.Builder(this)
            .setTitle("حذف ریزکارکرد")
            .setMessage("این ردیف کارکرد از لیست ماهانه حذف خواهد شد. ادامه می‌دهید؟")
            .setPositiveButton("حذف"){_,_->
                try {
                    val removed=store.writableDatabase.delete("insurance_list_items",
                        "id=? AND list_id=?",arrayOf(itemId.toString(),listId.toString()))
                    if(removed==1){resetForm();toast("ریزکارکرد حذف شد")}
                    else toast("ردیف پیدا نشد")
                }catch(ex:Exception){toast("حذف ریزکارکرد انجام نشد")}
            }.setNegativeButton("انصراف",null).show()
    }
    private fun cell(s:String,width:Int,header:Boolean)=
        label(s,if(header)12f else 12.5f,if(header)Color.WHITE else ink).apply {
            gravity=Gravity.CENTER
            maxLines=2
            ellipsize=TextUtils.TruncateAt.END
            minHeight=dp(53)
            setPadding(dp(5),dp(9),dp(5),dp(9))
            if(header)setTypeface(null,Typeface.BOLD)
            layoutParams=LinearLayout.LayoutParams(dp(width),-2)
        }
    private fun tableRow(columns:List<String>,header:Boolean=false,chosen:Boolean=false,
        index:Int=0,invalid:Boolean=false,callback:(()->Unit)?=null)=
        LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            gravity=Gravity.CENTER_VERTICAL
            val background=when {
                header->blue
                invalid->Color.rgb(255,240,229)
                chosen->Color.rgb(210,231,255)
                index%2==0->Color.WHITE
                else->SuraUi.pastel
            }
            this.background=shape(background,7,if(chosen)Color.rgb(55,128,210) else 0)
            val widths=listOf(58,148,105,65,132,132,147,120,112,135)
            columns.forEachIndexed { n,value->addView(cell(value,widths[n],header)) }
            if(callback!=null){
                SuraUi.touch(this@WorkDetailActivity,this,7)
                setOnClickListener{callback()}
                isFocusable=true
                contentDescription="انتخاب کارکرد ${columns.joinToString("، ")}"
            }
        }
    private fun infoRows(pairs:List<Pair<String,String>>):LinearLayout {
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=shape(Color.WHITE,13,border)
            setPadding(dp(5),dp(5),dp(5),dp(5))
        }
        pairs.forEachIndexed { index,(key,value)->
            val line=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL
                layoutDirection=View.LAYOUT_DIRECTION_RTL
                gravity=Gravity.CENTER_VERTICAL
                background=shape(if(index%2==0)Color.WHITE else pale,7)
            }
            line.addView(label(key,13f,muted).apply{
                setPadding(dp(10),dp(10),dp(5),dp(10))
            },LinearLayout.LayoutParams(0,-2,1f))
            line.addView(label(value,13f,ink).apply{
                if(key=="جمع دستمزد و مزایا")setTypeface(null,Typeface.BOLD)
                setPadding(dp(5),dp(10),dp(10),dp(10))
            },LinearLayout.LayoutParams(0,-2,1.25f))
            box.addView(line)
        }
        return box
    }
    private fun refreshRows() {
        if(!::table.isInitialized)return
        val list=currentList() ?:return
        val sx=tableScroll.scrollX
        table.removeAllViews()
        table.addView(tableRow(
            listOf("ردیف","کارمند","شماره بیمه","روز","مزد روزانه","مزایای مشمول","جمع مشمول","غیرمشمول","وضعیت","سخت و زیان‌آور"),header=true))
        var visible=0
        var people=0L
        var completedPeople=0L
        var daysTotal=0L
        var wagesTotal=0L
        var benefitsTotal=0L
        var seniorityTotal=0L
        var maritalTotal=0L
        var nonSubjectTotal=0L
        var subjectNonrecurringTotal=0L
        var grandTotal=0L
        var grossTotal=0L
        var rowNumber=0
        var overflow=false
        val needle=EmployeeRules.normalizeDigits(query.trim())
        store.readableDatabase.rawQuery(
            """SELECT i.id,i.employee_id,COALESCE(e.first_name,''),
                      COALESCE(e.last_name,''),COALESCE(e.insurance_no,''),
                      i.days,i.daily_wage,i.benefits,e.workshop_id,
                      COALESCE(e.personnel_no,''),
                      i.seniority_daily,i.marital_allowance,i.non_subject_benefits,
                      i.work_detail_completed,i.hardship_eligible,
                      i.work_start_date,i.work_leave_date,i.subject_nonrecurring_benefits,
                      COALESCE(e.job_title,''),COALESCE(e.job_code,'')
               FROM insurance_list_items i
               LEFT JOIN employees e ON e.id=i.employee_id
               WHERE i.list_id=? ORDER BY e.last_name,e.first_name,i.id""",
            arrayOf(list.id.toString())
        ).use{c->
            while(c.moveToNext()){
                rowNumber++
                val item=Item(c.getLong(0),c.getLong(1),
                    "${c.getString(2)} ${c.getString(3)}".trim(),
                    c.getString(4),c.getInt(5),c.getLong(6),c.getLong(7),
                    if(c.isNull(8))null else c.getLong(8),c.getString(9),
                    c.getLong(10),c.getLong(11),c.getLong(12),c.getInt(13)==1,c.getInt(14)==1,
                    c.getString(15) ?: "",c.getString(16) ?: "",c.getLong(17),
                    c.getString(18) ?: "",c.getString(19) ?: "")
                try {
                    people=Math.addExact(people,1L)
                    if(item.completed)completedPeople=Math.addExact(completedPeople,1L)
                    daysTotal=Math.addExact(daysTotal,item.days.toLong())
                    wagesTotal=Math.addExact(wagesTotal,
                        Math.multiplyExact(item.days.toLong(),item.dailyWage))
                    benefitsTotal=Math.addExact(benefitsTotal,item.benefits)
                    seniorityTotal=Math.addExact(seniorityTotal,
                        Math.multiplyExact(item.days.toLong(),item.seniorityDaily))
                    maritalTotal=Math.addExact(maritalTotal,item.maritalAllowance)
                    nonSubjectTotal=Math.addExact(nonSubjectTotal,item.nonSubjectBenefits)
                    subjectNonrecurringTotal=Math.addExact(subjectNonrecurringTotal,item.subjectNonrecurring)
                    grandTotal=Math.addExact(Math.addExact(
                        Math.addExact(Math.addExact(wagesTotal,benefitsTotal),seniorityTotal),maritalTotal),subjectNonrecurringTotal)
                    grossTotal=Math.addExact(grandTotal,nonSubjectTotal)
                }catch(ex:ArithmeticException){overflow=true}
                val name=item.name.ifEmpty{"کارمند ناموجود"}
                if(!WorkDetailRules.matchesSearch(
                    name,item.insurance,item.personnelNumber,item.employeeId,needle
                ))continue
                val totals=try{
                    val extra=Math.addExact(item.benefits,
                        Math.addExact(Math.multiplyExact(item.days.toLong(),item.seniorityDaily),
                            Math.addExact(item.maritalAllowance,item.subjectNonrecurring)))
                    Pair(amount(extra),amount(Math.addExact(
                        Math.multiplyExact(item.days.toLong(),Math.addExact(item.dailyWage,item.seniorityDaily)),extra)))
                }catch(ex:ArithmeticException){Pair("خطای محاسبه","خطای محاسبه")}
                table.addView(tableRow(listOf(
                    rowNumber.toString(),
                    name,
                    item.insurance,
                    item.days.toString(),
                    amount(item.dailyWage),
                    totals.first,
                    totals.second,
                    amount(item.nonSubjectBenefits),
                    if(item.completed)"تکمیل‌شده" else "نیازمند تکمیل",
                    if(item.hardshipEligible)"بله" else "خیر"
                ),chosen=selectedItemId==item.id,index=visible,
                    callback={selectItem(item)}))
                visible++
            }
        }
        if(visible==0)table.addView(label(
            if(needle.isEmpty())"برای این لیست هنوز ریزکارکردی ثبت نشده است."
                else "نتیجه‌ای مطابق جست‌وجو پیدا نشد.",
            13f,muted).apply {setPadding(dp(10),dp(19),dp(10),dp(19))})
        rowsCount.text="${visible} ردیف نمایش داده‌شده  •  ${people} کارمند  •  ${completedPeople} تکمیل‌شده"
        tableScroll.post {tableScroll.scrollTo(sx,0)}
        summary.removeAllViews()
        summary.addView(infoRows(listOf(
            "تعداد کارکنان لیست" to people.toString(),
            "وضعیت تکمیل ریزکارکرد" to "$completedPeople از $people نفر",
            "جمع روزهای کارکرد" to daysTotal.toString(),
            "جمع دستمزد ماهانه مشمول" to (if(overflow)"خطای محاسبات" else "${amount(wagesTotal+seniorityTotal)} ریال"),
            "سایر مزایای مشمول" to (if(overflow)"خطای محاسبات" else "${amount(benefitsTotal)} ریال"),
            "جمع پایه سنوات" to (if(overflow)"خطای محاسبات" else "${amount(seniorityTotal)} ریال"),
            "جمع حق تأهل" to (if(overflow)"خطای محاسبات" else "${amount(maritalTotal)} ریال"),
            "مزایای مشمول غیرمستمر" to (if(overflow)"خطای محاسبات" else "${amount(subjectNonrecurringTotal)} ریال"),
            "جمع دستمزد و مزایای مشمول" to (if(overflow)"خطای محاسبات" else "${amount(grandTotal)} ریال"),
            "جمع پرداختی با مزایای غیرمشمول" to (if(overflow)"خطای محاسبات" else "${amount(grossTotal)} ریال")
        )))
        if(overflow)summary.addView(label(
            "جمع مبالغ از محدوده عددی مجاز بیشتر است؛ داده‌ها باید بررسی شوند.",
            12f,danger))
    }
}
