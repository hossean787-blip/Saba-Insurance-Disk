package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/**
 * Batch operations for one period: copy the previous month for every workshop that
 * is missing it, run the pre-flight check on all lists, and export all DBF pairs.
 * Every workshop is handled independently; one failure never stops the rest.
 */
class BulkActivity : Activity() {
    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line
    private val good = SuraUi.good
    private val danger = SuraUi.danger
    private lateinit var yearField: EditText
    private lateinit var monthField: Spinner
    private lateinit var body: LinearLayout
    private var busy = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun bg(color: Int, radius: Int = 13, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }
    private fun label(text: String, size: Float = 14f, color: Int = ink) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
    }
    private fun action(text: String, symbol: String, run: () -> Unit) = label(
        "$symbol  $text", 13f, blue
    ).apply {
        gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
        background = bg(Color.WHITE, 11, border)
        SuraUi.touch(this@BulkActivity, this)
        setOnClickListener { if (!busy) run() }
    }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = SuraUi.charcoal
        draw()
    }

    private fun draw() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(15), dp(16), dp(15), dp(30))
            setBackgroundColor(SuraUi.canvas)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        setContentView(SuraUi.mount(this, scroll, "lists"))
        root.addView(
            SuraUi.banner(
                this, "عملیات گروهی دوره",
                "کپی ماه قبل، کنترل و خروجی همه کارگاه‌ها در یک اجرا", "list"
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        val latest = store.readableDatabase.rawQuery(
            "SELECT year,month FROM insurance_lists ORDER BY year DESC,month DESC LIMIT 1", null
        ).use { c -> if (c.moveToFirst()) c.getInt(0) to c.getInt(1) else 1405 to 9 }
        val period = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        yearField = EditText(this).apply {
            hint = "سال"; inputType = InputType.TYPE_CLASS_NUMBER
            setText(latest.first.toString()); textSize = 14f; setSingleLine(true)
            gravity = Gravity.CENTER
        }
        monthField = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@BulkActivity, android.R.layout.simple_spinner_dropdown_item,
                (1..12).map { "ماه ${it.toString().padStart(2, '0')}" })
            setSelection((latest.second - 1).coerceIn(0, 11))
        }
        period.addView(yearField, LinearLayout.LayoutParams(0, dp(52), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        period.addView(monthField, LinearLayout.LayoutParams(0, dp(52), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        root.addView(period)

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        toolbar.addView(action("کپی ماه قبل", "⎘") { copyPrevious() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(8), dp(3), dp(4)) })
        toolbar.addView(action("کنترل همه", "☑") { checkAll() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(8), dp(3), dp(4)) })
        root.addView(toolbar)
        val toolbar2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        toolbar2.addView(action("خروجی همه DBF", "⤓") { exportAll() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(8)) })
        toolbar2.addView(action("خروج", "⌂") { finish() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(8)) })
        root.addView(toolbar2)
        root.addView(label(
            "کپی گروهی فقط برای کارگاه‌هایی اجرا می‌شود که لیست دوره انتخاب‌شده را ندارند و ماه قبل آن‌ها " +
                "لیست دارد. هیچ داده‌ای حذف یا بازنویسی نمی‌شود.",
            11.5f, muted
        ).apply { setPadding(dp(4), dp(2), dp(4), dp(8)) })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
    }

    private fun period(): Pair<Int, Int>? {
        val year = EmployeeRules.normalizeDigits(yearField.text.toString()).toIntOrNull()
        if (year == null || year !in 1400..1500) {
            toast("سال دوره را چهاررقمی وارد کنید")
            return null
        }
        return year to (monthField.selectedItemPosition + 1)
    }

    private fun previous(year: Int, month: Int): Pair<Int, Int> =
        if (month == 1) year - 1 to 12 else year to month - 1

    private fun listsOf(year: Int, month: Int): List<Triple<Long, String, String>> {
        val rows = mutableListOf<Triple<Long, String, String>>()
        store.readableDatabase.rawQuery(
            """SELECT l.id,w.name,w.code FROM insurance_lists l
               JOIN workshops w ON w.id=l.workshop_id
               WHERE l.year=? AND l.month=? ORDER BY w.name,w.code""",
            arrayOf(year.toString(), month.toString())
        ).use { c ->
            while (c.moveToNext()) rows.add(Triple(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: ""))
        }
        return rows
    }

    private fun runBusy(title: String, task: () -> String) {
        busy = true
        body.removeAllViews()
        body.addView(label("$title…", 13f, muted))
        Thread {
            val result = runCatching(task)
            runOnUiThread {
                busy = false
                body.removeAllViews()
                result.fold(
                    { report ->
                        body.addView(label(report, 12f, ink).apply {
                            background = bg(Color.WHITE, 12, border)
                            setPadding(dp(12), dp(12), dp(12), dp(12))
                        })
                        AlertDialog.Builder(this).setTitle(title)
                            .setMessage(report).setPositiveButton("بستن", null).show()
                    },
                    { error ->
                        body.addView(label("اجرا انجام نشد: ${error.message}", 13f, danger))
                    }
                )
            }
        }.start()
    }

    private fun copyPrevious() {
        val (year, month) = period() ?: return
        val (previousYear, previousMonth) = previous(year, month)
        runBusy("کپی گروهی") {
            val targetWorkshops = store.readableDatabase.rawQuery(
                """SELECT w.id,w.name FROM workshops w
                   WHERE EXISTS (SELECT 1 FROM insurance_lists p
                                 WHERE p.workshop_id=w.id AND p.year=? AND p.month=?)
                     AND NOT EXISTS (SELECT 1 FROM insurance_lists c
                                     WHERE c.workshop_id=w.id AND c.year=? AND c.month=?)
                   ORDER BY w.name""",
                arrayOf(
                    previousYear.toString(), previousMonth.toString(),
                    year.toString(), month.toString()
                )
            ).use { c ->
                val found = mutableListOf<Pair<Long, String>>()
                while (c.moveToNext()) found.add(c.getLong(0) to (c.getString(1) ?: ""))
                found
            }
            if (targetWorkshops.isEmpty()) {
                return@runBusy "کارگاه واجد شرایطی پیدا نشد؛ یا لیست دوره وجود دارد یا لیست ماه قبل ثبت نشده است."
            }
            val report = StringBuilder("دوره ${year}/${month.toString().padStart(2, '0')}\n\n")
            var copied = 0
            var skipped = 0
            targetWorkshops.forEach { (workshopId, name) ->
                val sourceId = store.readableDatabase.rawQuery(
                    "SELECT id FROM insurance_lists WHERE workshop_id=? AND year=? AND month=? LIMIT 1",
                    arrayOf(workshopId.toString(), previousYear.toString(), previousMonth.toString())
                ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                if (sourceId == null) {
                    skipped++
                    report.append("— $name: لیست ماه قبل پیدا نشد.\n")
                    return@forEach
                }
                runCatching { MonthlyCopy.copy(store.writableDatabase, sourceId, MonthlyCopy.Options()) }
                    .onSuccess {
                        copied++
                        report.append("✓ $name: ${it.plan.copied} نفر منتقل شد.\n")
                    }
                    .onFailure {
                        skipped++
                        report.append("✕ $name: ${it.message}\n")
                    }
            }
            report.append("\nنتیجه: $copied کارگاه کپی شد، $skipped مورد رد شد.")
            report.toString()
        }
    }

    private fun checkAll() {
        val (year, month) = period() ?: return
        val lists = listsOf(year, month)
        if (lists.isEmpty()) {
            toast("برای این دوره لیستی ثبت نشده است")
            return
        }
        runBusy("کنترل گروهی") {
            val report = StringBuilder("کنترل ${lists.size} لیست دوره ${year}/${month.toString().padStart(2, '0')}\n\n")
            var ready = 0
            var blocked = 0
            lists.forEach { (id, name, code) ->
                runCatching { TaminDiskExport.inspect(store.readableDatabase, id) }
                    .onSuccess { result ->
                        if (result.ready) {
                            ready++
                            report.append("✓ $name ($code): ${result.people} نفر")
                            if (result.warnings.isNotEmpty()) report.append("، ${result.warnings.size} هشدار")
                            report.append("\n")
                        } else {
                            blocked++
                            report.append("✕ $name ($code): ${result.blockers.size} خطای بازدارنده\n")
                            result.blockers.take(3).forEach { report.append("   • ${it.message}\n") }
                        }
                    }
                    .onFailure {
                        blocked++
                        report.append("✕ $name ($code): ${it.message}\n")
                    }
            }
            report.append("\nآماده: $ready • دارای خطا: $blocked")
            report.toString()
        }
    }

    private fun exportAll() {
        val (year, month) = period() ?: return
        val lists = listsOf(year, month)
        if (lists.isEmpty()) {
            toast("برای این دوره لیستی ثبت نشده است")
            return
        }
        runBusy("خروجی گروهی DBF") {
            val report = StringBuilder("خروجی ${lists.size} لیست دوره ${year}/${month.toString().padStart(2, '0')}\n\n")
            var saved = 0
            var failed = 0
            lists.forEach { (id, name, code) ->
                TaminDiskExport.build(store.readableDatabase, id)
                    .onSuccess { export ->
                        DiskSaver.save(this, "$code-${TaminDisk.WORKSHOP_FILE}", export.workshopFile)
                        DiskSaver.save(this, "$code-${TaminDisk.INSURED_FILE}", export.insuredFile)
                        saved++
                        report.append("✓ $name ($code)\n")
                    }
                    .onFailure {
                        failed++
                        report.append("✕ $name ($code): ${it.message?.lineSequence()?.firstOrNull()}\n")
                    }
            }
            report.append("\nذخیره‌شده: $saved • ناموفق: $failed\nمسیر: Download/Sura")
            report.toString()
        }
    }

    private fun amount(value: Long) = String.format(java.util.Locale.US, "%,d", value)
}
