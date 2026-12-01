package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Color
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private lateinit var db: Store
    private lateinit var root: LinearLayout
    private var dashboardShownOnce=false
    private val navy = Color.rgb(14,25,45)

    class Store(context: android.content.Context): SQLiteOpenHelper(context,"insurance.db",null,VERSION) {
        companion object {
            /** Schema version; kept in one place for migrations and backups. */
            const val VERSION = Migrations.SCHEMA_VERSION
        }

        private val appContext = context.applicationContext
        @Volatile private var preMigrationBackup: String? = null
        @Volatile private var backupPrepared = false

        /**
         * A full file copy is made before SQLiteOpenHelper is allowed to upgrade the
         * schema. If the copy cannot be validated, opening the database fails without
         * touching the existing data.
         */
        override fun getWritableDatabase(): SQLiteDatabase {
            prepareMigrationBackup()
            val database = super.getWritableDatabase()
            WageRules.load(database)
            return database
        }

        private fun prepareMigrationBackup() {
            if (backupPrepared) return
            synchronized(this) {
                if (backupPrepared) return
                preMigrationBackup = MigrationBackup.prepareIfNeeded(
                    appContext, databaseName, VERSION
                )?.path
                backupPrepared = true
            }
        }

        private fun appVersion(): String = try {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty()
        } catch (error: Exception) {
            ""
        }
        private fun addPayrollV6(db:SQLiteDatabase){
            db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN seniority_daily INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN marital_allowance INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN non_subject_benefits INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE insurance_lists ADD COLUMN insured_rate_bps INTEGER NOT NULL DEFAULT 700")
            db.execSQL("ALTER TABLE insurance_lists ADD COLUMN employer_rate_bps INTEGER NOT NULL DEFAULT 2000")
            db.execSQL("ALTER TABLE insurance_lists ADD COLUMN unemployment_rate_bps INTEGER NOT NULL DEFAULT 300")
            db.execSQL("ALTER TABLE insurance_lists ADD COLUMN rates_confirmed INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE insurance_lists ADD COLUMN employer_relief_amount INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE insurance_lists ADD COLUMN employer_relief_reference TEXT NOT NULL DEFAULT ''")
        }
        private fun addPayrollV7(db:SQLiteDatabase){
            db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN work_detail_completed INTEGER NOT NULL DEFAULT 0")
            db.execSQL("""UPDATE insurance_list_items SET work_detail_completed=1
                WHERE days>0 OR daily_wage>0 OR benefits>0 OR seniority_daily>0
                   OR marital_allowance>0 OR non_subject_benefits>0""")
        }
        private fun addMonthlyListV8(db:SQLiteDatabase){
            db.execSQL("ALTER TABLE insurance_lists ADD COLUMN contract_row TEXT NOT NULL DEFAULT ''")
        }
        private fun addPayrollV9(db:SQLiteDatabase){
            db.execSQL("ALTER TABLE insurance_list_items ADD COLUMN hardship_eligible INTEGER NOT NULL DEFAULT 0")
        }
        private fun addEmploymentV10(db:SQLiteDatabase){
            db.execSQL("ALTER TABLE employees ADD COLUMN hire_date TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE employees ADD COLUMN end_date TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE employees ADD COLUMN bank_account TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE employees ADD COLUMN active INTEGER NOT NULL DEFAULT 1")
        }
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE workshops (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, code TEXT NOT NULL, contract_row TEXT NOT NULL DEFAULT '000', employer TEXT NOT NULL DEFAULT '', address TEXT NOT NULL DEFAULT '', insurance_rate REAL NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE employees (id INTEGER PRIMARY KEY AUTOINCREMENT, workshop_id INTEGER, name TEXT NOT NULL DEFAULT '', national_id TEXT NOT NULL DEFAULT '', insurance_no TEXT NOT NULL DEFAULT '', personnel_no TEXT NOT NULL DEFAULT '', first_name TEXT NOT NULL DEFAULT '', last_name TEXT NOT NULL DEFAULT '', father_name TEXT NOT NULL DEFAULT '', birth_cert_no TEXT NOT NULL DEFAULT '', birth_date TEXT NOT NULL DEFAULT '', issue_city TEXT NOT NULL DEFAULT '', gender TEXT NOT NULL DEFAULT '', nationality TEXT NOT NULL DEFAULT '', job_title TEXT NOT NULL DEFAULT '', job_code TEXT NOT NULL DEFAULT '')")
            db.execSQL("CREATE TABLE insurance_lists (id INTEGER PRIMARY KEY AUTOINCREMENT, workshop_id INTEGER NOT NULL, year INTEGER NOT NULL, month INTEGER NOT NULL, list_number INTEGER NOT NULL DEFAULT 1, contract_row TEXT NOT NULL DEFAULT '', UNIQUE(workshop_id,year,month))")
            db.execSQL("CREATE TABLE insurance_list_items (id INTEGER PRIMARY KEY AUTOINCREMENT, list_id INTEGER NOT NULL, employee_id INTEGER NOT NULL, days INTEGER NOT NULL, daily_wage INTEGER NOT NULL, benefits INTEGER NOT NULL DEFAULT 0, work_detail_completed INTEGER NOT NULL DEFAULT 0, hardship_eligible INTEGER NOT NULL DEFAULT 0, UNIQUE(list_id,employee_id))")
            addPayrollV6(db)
            addEmploymentV10(db)
            Migrations.onCreate(db)
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if(oldVersion<2) {
                db.execSQL("ALTER TABLE workshops ADD COLUMN contract_row TEXT NOT NULL DEFAULT '000'")
                db.execSQL("ALTER TABLE workshops ADD COLUMN employer TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE workshops ADD COLUMN address TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE workshops ADD COLUMN insurance_rate REAL NOT NULL DEFAULT 0")
            }
            if(oldVersion<3) {
                val additions=listOf("personnel_no","first_name","last_name","father_name","birth_cert_no","birth_date","issue_city","gender","nationality","job_title","job_code")
                additions.forEach { db.execSQL("ALTER TABLE employees ADD COLUMN $it TEXT NOT NULL DEFAULT ''") }
                db.execSQL("UPDATE employees SET personnel_no=printf('%06d',id), first_name=name WHERE personnel_no=''")
            }
            if(oldVersion<4) {
                db.execSQL("CREATE TABLE insurance_lists (id INTEGER PRIMARY KEY AUTOINCREMENT, workshop_id INTEGER NOT NULL, year INTEGER NOT NULL, month INTEGER NOT NULL, UNIQUE(workshop_id,year,month))")
                db.execSQL("CREATE TABLE insurance_list_items (id INTEGER PRIMARY KEY AUTOINCREMENT, list_id INTEGER NOT NULL, employee_id INTEGER NOT NULL, days INTEGER NOT NULL, daily_wage INTEGER NOT NULL, benefits INTEGER NOT NULL DEFAULT 0, UNIQUE(list_id,employee_id))")
            }
            if(oldVersion<5) {
                db.execSQL("ALTER TABLE insurance_lists ADD COLUMN list_number INTEGER NOT NULL DEFAULT 1")
                db.execSQL("UPDATE insurance_lists SET list_number=(SELECT COUNT(*) FROM insurance_lists previous WHERE previous.workshop_id=insurance_lists.workshop_id AND previous.year=insurance_lists.year AND (previous.month<insurance_lists.month OR (previous.month=insurance_lists.month AND previous.id<=insurance_lists.id)))")
            }
            if(oldVersion<6)addPayrollV6(db)
            if(oldVersion<7)addPayrollV7(db)
            if(oldVersion<8)addMonthlyListV8(db)
            if(oldVersion<9)addPayrollV9(db)
            if(oldVersion<10)addEmploymentV10(db)
            // Legacy steps above are kept unchanged. The versioned engine starts at
            // the last legacy version and applies every newer step transactionally.
            Migrations.migrate(
                db,
                fromVersion = maxOf(oldVersion, 10),
                toVersion = newVersion,
                appVersion = appVersion(),
                backupPath = preMigrationBackup
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AppLock.needsUnlock(this)) {
            showLock()
            return
        }
        openHome()
    }

    /** Cold-start PIN screen; no database is opened before the PIN is accepted. */
    private fun showLock() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = android.view.Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setBackgroundColor(SuraUi.canvas)
        }
        content.addView(SuraUi.label(this, "سورا", 30f, SuraUi.primary, true))
        content.addView(SuraUi.label(this, "برنامه قفل است", 16f, SuraUi.title, true).apply {
            setPadding(0, 12, 0, 4)
        })
        content.addView(SuraUi.label(this, "رمز عددی ۴ تا ۸ رقمی را وارد کنید", 12f, SuraUi.muted).apply {
            setPadding(0, 0, 0, 18)
        })
        val pin = EditText(this).apply {
            hint = "رمز ورود"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 22f
            gravity = android.view.Gravity.CENTER
            setSingleLine(true)
        }
        content.addView(pin, LinearLayout.LayoutParams(-1, 56))
        val error = SuraUi.label(this, "", 12f, SuraUi.danger)
        content.addView(error)
        content.addView(Button(this).apply {
            text = "ورود"
            isAllCaps = false
            minHeight = 48
            setOnClickListener {
                if (AppLock.verify(this@MainActivity, pin.text.toString())) {
                    openHome()
                } else {
                    error.text = "رمز نادرست است"
                    pin.setText("")
                }
            }
        }, LinearLayout.LayoutParams(-1, 52).apply { topMargin = 10 })
        setContentView(content)
    }

    private fun openHome() {
        db = Store(this)
        try {
            db.writableDatabase
        } catch (error: Exception) {
            showMigrationFailure(error)
            return
        }
        home()
    }

    /**
     * A failed migration must never crash or show an empty database as if data was
     * lost. The old data is still on disk and the pre-migration backup is reported.
     */
    private fun showMigrationFailure(error: Throwable) {
        page("پایگاه داده باز نشد")
        text("مهاجرت پایگاه داده انجام نشد.", 18f)
        text("اطلاعات قبلی حذف یا جایگزین نشده است. برنامه را نبندید و از پشتیبان تهیه‌شده نگهداری کنید.", 14f)
        text(error.message ?: "خطای نامشخص در باز کردن پایگاه داده", 13f)
        button("بستن") { finish() }
    }

    // Keep the SQL-backed dashboard accurate after returning from the editor screens.
    override fun onResume() {
        super.onResume()
        if(dashboardShownOnce)home() else dashboardShownOnce=true
    }

    private fun page(title:String) {
        root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            setPadding(28,32,28,20)
            setBackgroundColor(navy)
        }
        val scroll=ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
        text(title,25f)
    }

    private fun text(value:String,size:Float=16f) {
        root.addView(TextView(this).apply {
            text=value; textSize=size; setTextColor(Color.WHITE); setPadding(4,12,4,12)
        })
    }

    private fun button(label:String,action:()->Unit) {
        root.addView(Button(this).apply { text=label; isAllCaps=false; setOnClickListener { action() } })
    }

    private fun input(hint:String):EditText = EditText(this).apply {
        this.hint=hint; setSingleLine(true); setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY)
    }

    private fun home() {
        window.statusBarColor=SuraUi.charcoal
        fun dp(v:Int)=(v*resources.displayMetrics.density+0.5f).toInt()
        val content=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16),dp(19),dp(16),dp(27))
            setBackgroundColor(SuraUi.canvas)
        }
        val scroll=ScrollView(this).apply{
            isFillViewport=true
            clipToPadding=false
            addView(content)
            setOnApplyWindowInsetsListener{view,insets->
                val top=if(android.os.Build.VERSION.SDK_INT>=30)
                    insets.getInsets(android.view.WindowInsets.Type.statusBars()).top
                    else insets.systemWindowInsetTop
                view.setPadding(0,top,0,0);insets
            }
        }
        setContentView(SuraUi.mount(this,scroll,"home"))
        val hero=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            background=SuraUi.gradient(this@MainActivity,24)
            elevation=dp(5).toFloat()
            setPadding(dp(20),dp(20),dp(20),dp(19))
        }
        val brand=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            gravity=android.view.Gravity.CENTER_VERTICAL
        }
        val heading=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        heading.addView(SuraUi.label(this,"سورا",30f,Color.WHITE,true))
        heading.addView(SuraUi.label(this,"دستیار لیست بیمه تأمین اجتماعی",12f,
            Color.rgb(226,231,255)).apply{setPadding(0,dp(5),0,0)})
        brand.addView(heading,LinearLayout.LayoutParams(0,-2,1f))
        val logo=ImageView(this).apply{
            setImageResource(R.drawable.sura_launcher)
            scaleType=ImageView.ScaleType.FIT_CENTER
            background=SuraUi.surface(this@MainActivity,Color.rgb(71,76,169),
                15,Color.TRANSPARENT)
            setPadding(dp(5),dp(5),dp(5),dp(5))
        }
        brand.addView(logo,LinearLayout.LayoutParams(dp(60),dp(60)).apply{
            leftMargin=dp(8)
        })
        hero.addView(brand)
        hero.addView(SuraUi.label(this,
            "مدیریت دقیق کارگاه، کارکنان و لیست‌های ماهانه",
            12.5f,Color.rgb(235,238,255)).apply{setPadding(0,dp(19),0,dp(14))})
        val cta=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            gravity=android.view.Gravity.CENTER
            background=SuraUi.surface(this@MainActivity,Color.WHITE,13,Color.TRANSPARENT)
            setOnClickListener{
                startActivity(android.content.Intent(this@MainActivity,InsuranceListActivity::class.java))
            }
        }
        cta.addView(SuraUi.glyph(this,"list",SuraUi.primary,20))
        cta.addView(SuraUi.label(this,"مدیریت لیست ماهانه",
            14f,SuraUi.primary,true).apply{setPadding(dp(9),0,0,0)})
        SuraUi.touch(this,cta,13)
        SuraUi.animateEntrance(this,hero)
        hero.addView(cta,LinearLayout.LayoutParams(-1,dp(48)))
        content.addView(hero,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(15)})

        fun count(table:String):Long=try{
            db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table",null).use{
                if(it.moveToFirst())it.getLong(0) else 0L
            }
        }catch(ex:Exception){0L}
        fun metric(value:Long,title:String,icon:String):View{
            val box=LinearLayout(this).apply{
                orientation=LinearLayout.VERTICAL
                background=SuraUi.surface(this@MainActivity)
                elevation=dp(1).toFloat()
                setPadding(dp(13),dp(14),dp(13),dp(13))
            }
            val row=LinearLayout(this).apply{
                orientation=LinearLayout.HORIZONTAL
                layoutDirection=View.LAYOUT_DIRECTION_RTL
                gravity=android.view.Gravity.CENTER_VERTICAL
            }
            val badge=LinearLayout(this).apply{
                gravity=android.view.Gravity.CENTER
                background=SuraUi.surface(this@MainActivity,SuraUi.pastel,
                    12,Color.TRANSPARENT)
            }
            badge.addView(SuraUi.glyph(this,icon,SuraUi.primary,19))
            row.addView(badge,LinearLayout.LayoutParams(dp(39),dp(39)))
            row.addView(SuraUi.label(this,value.toString(),24f,SuraUi.title,true).apply{
                setPadding(dp(9),0,0,0)
            })
            box.addView(row)
            box.addView(SuraUi.label(this,title,12f,SuraUi.muted).apply{
                setPadding(0,dp(11),0,0)
            })
            return box
        }
        fun pair(right:View,left:View,height:Int=0) {
            val row=LinearLayout(this).apply{
                orientation=LinearLayout.HORIZONTAL
                layoutDirection=View.LAYOUT_DIRECTION_RTL
            }
            if(SuraUi.isCompact(this)) {
                row.orientation=LinearLayout.VERTICAL
                row.addView(right,LinearLayout.LayoutParams(-1,
                    if(height==0)-2 else dp(height)).apply{bottomMargin=dp(9)})
                row.addView(left,LinearLayout.LayoutParams(-1,
                    if(height==0)-2 else dp(height)))
            } else {
                row.addView(right,LinearLayout.LayoutParams(0,
                    if(height==0)-2 else dp(height),1f).apply{leftMargin=dp(5)})
                row.addView(left,LinearLayout.LayoutParams(0,
                    if(height==0)-2 else dp(height),1f).apply{rightMargin=dp(5)})
            }
            content.addView(row,LinearLayout.LayoutParams(-1,-2).apply{
                bottomMargin=dp(10)
            })
        }
        content.addView(SuraUi.section(this,"نمای کلی فعالیت‌ها"))
        pair(
            metric(count("workshops"),"کارگاه ثبت‌شده","building"),
            metric(count("employees"),"کارمند ثبت‌شده","users")
        )
        pair(
            metric(count("insurance_lists"),"لیست ماهانه","list"),
            metric(count("insurance_list_items"),"ریزکارکرد ثبت‌شده","details")
        )
        fun feature(name:String,caption:String,icon:String,
            target:Class<out Activity>,pdf:Boolean=false):View{
            val card=LinearLayout(this).apply{
                orientation=LinearLayout.VERTICAL
                setPadding(dp(13),dp(14),dp(13),dp(12))
                background=SuraUi.surface(this@MainActivity)
                elevation=dp(2).toFloat()
                isClickable=true;isFocusable=true
                SuraUi.touch(this@MainActivity,this,18)
                setOnClickListener{
                    val next=android.content.Intent(this@MainActivity,target)
                    if(pdf)next.putExtra("pdf",true)
                    startActivity(next)
                }
            }
            val mark=LinearLayout(this).apply{
                gravity=android.view.Gravity.CENTER
                background=SuraUi.surface(this@MainActivity,SuraUi.pastel,14,Color.TRANSPARENT)
            }
            mark.addView(SuraUi.glyph(this,icon,SuraUi.primary,24))
            card.addView(mark,LinearLayout.LayoutParams(dp(47),dp(47)))
            card.addView(SuraUi.label(this,name,15.5f,SuraUi.title,true).apply{
                setPadding(0,dp(11),0,0)
            })
            card.addView(SuraUi.label(this,caption,11.5f,SuraUi.muted).apply{
                maxLines=2;setPadding(0,dp(5),0,0)
            })
            return card
        }
        content.addView(SuraUi.section(this,"دسترسی سریع"))
        pair(
            feature("کارگاه‌ها","مدیریت مشخصات کارگاه","building",WorkshopActivity::class.java),
            feature("کارکنان","ثبت و مدیریت پرسنل","users",EmployeeActivity::class.java),155
        )
        pair(
            feature("لیست ماهانه","مدیریت دوره‌های بیمه","list",InsuranceListActivity::class.java),
            feature("ریزکارکرد","کارکرد، مزد و مزایا","details",WorkDetailActivity::class.java),155
        )
        pair(
            feature("نمایش لیست","مشاهده اطلاعات ثبت‌شده","eye",InsurancePreviewActivity::class.java),
            feature("خروجی PDF","گزارش و اشتراک‌گذاری","report",InsuranceReportActivity::class.java,true),155
        )
        pair(
            feature("گزارش سالانه","مقایسه ماه‌ها و کارگاه‌ها","report",AnnualReportActivity::class.java),
            feature("عملیات گروهی","کپی، کنترل و خروجی همه کارگاه‌ها","list",BulkActivity::class.java),155
        )
        content.addView(SuraUi.section(this,"آخرین فعالیت"))
        val latest=try{
            db.readableDatabase.rawQuery(
                """SELECT w.name,l.year,l.month,COUNT(i.id)
                   FROM insurance_lists l JOIN workshops w ON w.id=l.workshop_id
                   LEFT JOIN insurance_list_items i ON i.list_id=l.id
                   GROUP BY l.id ORDER BY l.year DESC,l.month DESC,l.id DESC LIMIT 1""",null
            ).use{c->
                if(c.moveToFirst())
                    "${c.getString(0)} • ${c.getInt(1)}/${c.getInt(2).toString().padStart(2,'0')} • ${c.getInt(3)} نفر"
                else null
            }
        }catch(ex:Exception){null}
        val activity=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            gravity=android.view.Gravity.CENTER_VERTICAL
            background=SuraUi.surface(this@MainActivity)
            setPadding(dp(15),dp(16),dp(15),dp(16))
            isClickable=true
            setOnClickListener{
                startActivity(android.content.Intent(this@MainActivity,InsuranceListActivity::class.java))
            }
        }
        val info=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        info.addView(SuraUi.label(this,latest?:"هنوز لیستی ثبت نشده است",
            13.5f,SuraUi.title,true))
        info.addView(SuraUi.label(this,
            if(latest==null)"برای آغاز، اولین لیست ماهانه را ثبت کنید."
            else "برای مشاهده جزئیات وارد لیست‌ها شوید.",
            11.5f,SuraUi.muted).apply{setPadding(0,dp(5),0,0)})
        activity.addView(info,LinearLayout.LayoutParams(0,-2,1f))
        activity.addView(SuraUi.glyph(this,"list",SuraUi.primary,24))
        content.addView(activity)

        // A single operational snapshot for the current Jalali month. It deliberately
        // avoids inventing a statutory deadline; it shows missing/incomplete work.
        val monthSnapshot = runCatching {
            val today = JalaliDate.today()
            val jy = today.year
            val jm = today.month
            fun count(sql: String): Long = db.readableDatabase.rawQuery(
                sql, arrayOf(jy.toString(), jm.toString())
            ).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            val missing = count(
                """SELECT COUNT(*) FROM workshops w WHERE NOT EXISTS (
                       SELECT 1 FROM insurance_lists l
                       WHERE l.workshop_id=w.id AND l.year=? AND l.month=?) """
            )
            val incomplete = count(
                """SELECT COUNT(*) FROM insurance_list_items i
                   JOIN insurance_lists l ON l.id=i.list_id
                   WHERE l.year=? AND l.month=? AND i.work_detail_completed=0"""
            )
            val unchecked = count(
                "SELECT COUNT(*) FROM insurance_lists WHERE year=? AND month=? AND checked_at=0"
            )
            val submitted = count(
                "SELECT COUNT(*) FROM insurance_lists WHERE year=? AND month=? AND submitted_at>0"
            )
            Triple("$jy/${jm.toString().padStart(2, '0')}", missing to incomplete, unchecked to submitted)
        }.getOrNull()
        if (monthSnapshot != null) {
            val (period, first, second) = monthSnapshot
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = android.view.Gravity.CENTER_VERTICAL
                background = SuraUi.surface(this@MainActivity, SuraUi.pastel, 14, Color.TRANSPARENT)
                setPadding(dp(14), dp(13), dp(14), dp(13))
                isClickable = true
                SuraUi.touch(this@MainActivity, this, 14)
                setOnClickListener {
                    startActivity(android.content.Intent(
                        this@MainActivity, InsuranceListActivity::class.java
                    ))
                }
            }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(SuraUi.label(this, "وضعیت ماه جاری $period", 13.5f,
                SuraUi.title, true))
            texts.addView(SuraUi.label(this,
                "${first.first} کارگاه بدون لیست • ${first.second} ریزکارکرد ناقص\n" +
                    "${second.first} لیست کنترل‌نشده • ${second.second} بسته ارسال‌شده",
                11.5f, SuraUi.muted).apply { setPadding(0, dp(5), 0, 0) })
            box.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(SuraUi.glyph(this, "list", SuraUi.primary, 22))
            content.addView(box, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(14)
            })
        }
        val settingsCard=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            gravity=android.view.Gravity.CENTER_VERTICAL
            background=SuraUi.surface(this@MainActivity)
            setPadding(dp(14),dp(13),dp(14),dp(13))
            isClickable=true
            SuraUi.touch(this@MainActivity,this,15)
            setOnClickListener{
                startActivity(android.content.Intent(this@MainActivity,BackupActivity::class.java))
            }
        }
        settingsCard.addView(SuraUi.glyph(this,"gear",SuraUi.primary,22))
        val settingTexts=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        settingTexts.addView(SuraUi.label(this,"پشتیبان‌گیری و بازیابی",13f,SuraUi.title,true))
        settingTexts.addView(SuraUi.label(this,"نسخهٔ امن داده‌ها با اعتبارسنجی پیش از بازیابی",
            11f,SuraUi.muted).apply{setPadding(0,dp(4),0,0)})
        settingsCard.addView(settingTexts,LinearLayout.LayoutParams(-1,-2).apply{
            rightMargin=dp(11)
        })
        content.addView(settingsCard,LinearLayout.LayoutParams(-1,-2).apply{
            topMargin=dp(16)
        })
        val about=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            gravity=android.view.Gravity.CENTER_VERTICAL
            background=SuraUi.surface(this@MainActivity,SuraUi.pastel,14,Color.TRANSPARENT)
            setPadding(dp(14),dp(13),dp(14),dp(13))
            isClickable=true
            setOnClickListener{
                val v=packageManager.getPackageInfo(packageName,0).versionName
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("درباره سورا")
                    .setMessage("سورا • نسخه $v\n\n" +
                        "مدیریت کارگاه‌ها، کارکنان، لیست ماهانه و ریزکارکرد\n" +
                        "محاسبه حق بیمه، خروجی دیسکت رسمی (DBF)، کپی لیست ماه قبل و ورود Excel\n" +
                        "خروجی فایل‌ها در پوشه Download/Sura ذخیره می‌شود.")
                    .setPositiveButton("بستن",null).show()
            }
        }
        about.addView(SuraUi.glyph(this,"shield",SuraUi.primary,22))
        about.addView(SuraUi.label(this,"درباره سورا و وضعیت نسخه آزمایشی",
            12f,SuraUi.primary,true).apply{setPadding(dp(10),0,0,0)})
        content.addView(about,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(18)})
    }

    private fun notice() = Toast.makeText(this,"این قابلیت هنوز آماده نیست",Toast.LENGTH_LONG).show()

    private fun workshops() {
        page("کارگاه‌ها")
        button("افزودن کارگاه") {
            val layout=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,12,24,12) }
            val name=input("نام کارگاه")
            val code=input("کد کارگاه")
            layout.addView(name); layout.addView(code)
            AlertDialog.Builder(this).setTitle("کارگاه جدید").setView(layout)
                .setPositiveButton("ذخیره") { _,_ ->
                    if(name.text.isBlank() || code.text.isBlank()) { noticeInvalid(); return@setPositiveButton }
                    val values=ContentValues().apply { put("name",name.text.toString().trim());put("code",code.text.toString().trim()) }
                    db.writableDatabase.insertOrThrow("workshops",null,values)
                    workshops()
                }.setNegativeButton("انصراف",null).show()
        }
        val c=db.readableDatabase.rawQuery("SELECT id,name,code FROM workshops ORDER BY id DESC",null)
        c.use {
            while(it.moveToNext()) {
                val id=it.getLong(0)
                text("${it.getString(1)} • ${it.getString(2)}")
                button("کارکنان این کارگاه") { employees(id) }
            }
        }
        button("بازگشت") { home() }
    }

    private fun noticeInvalid() = Toast.makeText(this,"تمام فیلدها را تکمیل کنید",Toast.LENGTH_SHORT).show()

    private fun employees(workshopId:Long?=null) {
        page("کارکنان")
        button("افزودن کارمند") {
            val workshops=mutableListOf<Pair<Long,String>>()
            db.readableDatabase.rawQuery("SELECT id,name FROM workshops ORDER BY name",null).use { c ->
                while(c.moveToNext()) workshops.add(c.getLong(0) to c.getString(1))
            }
            if(workshops.isEmpty()) {
                Toast.makeText(this,"ابتدا یک کارگاه ثبت کنید",Toast.LENGTH_LONG).show()
                return@button
            }
            val layout=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(24,12,24,12) }
            val spinner=Spinner(this)
            spinner.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,workshops.map { it.second })
            val selected=workshops.indexOfFirst { it.first==workshopId }
            if(selected>=0) spinner.setSelection(selected)
            layout.addView(spinner)
            val name=input("نام و نام خانوادگی")
            val national=input("کد ملی ۱۰ رقمی")
            val insurance=input("شماره بیمه")
            layout.addView(name);layout.addView(national);layout.addView(insurance)
            AlertDialog.Builder(this).setTitle("کارمند جدید").setView(layout)
                .setPositiveButton("ذخیره") { _,_ ->
                    val nationalId=national.text.toString().trim()
                    if(name.text.isBlank() || !nationalId.matches(Regex("[0-9]{10}")) || insurance.text.isBlank()) {
                        Toast.makeText(this,"نام، کد ملی ۱۰ رقمی و شماره بیمه الزامی است",Toast.LENGTH_LONG).show()
                        return@setPositiveButton
                    }
                    val values=ContentValues().apply {
                        put("workshop_id",workshops[spinner.selectedItemPosition].first)
                        put("name",name.text.toString().trim())
                        put("national_id",nationalId)
                        put("insurance_no",insurance.text.toString().trim())
                    }
                    db.writableDatabase.insertOrThrow("employees",null,values)
                    employees(workshopId)
                }.setNegativeButton("انصراف",null).show()
        }
        val sql=if(workshopId==null)
            "SELECT e.name,e.national_id,w.name FROM employees e JOIN workshops w ON w.id=e.workshop_id ORDER BY e.id DESC"
        else "SELECT e.name,e.national_id,w.name FROM employees e JOIN workshops w ON w.id=e.workshop_id WHERE w.id=? ORDER BY e.id DESC"
        val args=if(workshopId==null) null else arrayOf(workshopId.toString())
        db.readableDatabase.rawQuery(sql,args).use { c ->
            while(c.moveToNext()) text("${c.getString(0)} | ${c.getString(1)} | ${c.getString(2)}")
        }
        button("بازگشت") { home() }
    }
}
