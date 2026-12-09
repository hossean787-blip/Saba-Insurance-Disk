package ir.saba.insurancedisk

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/** Annual totals, month comparison and workshop ranking for one Jalali year. */
class AnnualReportActivity : Activity() {
    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line
    private val good = SuraUi.good
    private lateinit var yearSpinner: Spinner
    private lateinit var body: LinearLayout
    private val years = mutableListOf<Int>()
    private var shownYear = 0

    private data class MonthRow(
        val month: Int, val lists: Int, val people: Int,
        val days: Long, val subject: Long
    )
    private data class WorkshopRow(
        val name: String, val code: String, val lists: Int,
        val people: Int, val days: Long, val subject: Long
    )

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
        SuraUi.touch(this@AnnualReportActivity, this)
        setOnClickListener { run() }
    }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = SuraUi.charcoal
        loadYears()
        draw()
    }

    private fun loadYears() {
        store.readableDatabase.rawQuery(
            "SELECT DISTINCT year FROM insurance_lists ORDER BY year DESC", null
        ).use { c ->
            while (c.moveToNext()) years.add(c.getInt(0))
        }
        if (years.isEmpty()) years.add(1405)
    }

    private fun draw() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(15), dp(16), dp(15), dp(30))
            setBackgroundColor(SuraUi.canvas)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        setContentView(SuraUi.mount(this, scroll, "reports"))
        root.addView(
            SuraUi.banner(
                this, "گزارش سالانه و مقایسه دوره‌ها",
                "جمع ماهانه، کارگاه‌ها و مقایسه با سال قبل", "report"
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        yearSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@AnnualReportActivity,
                android.R.layout.simple_spinner_dropdown_item,
                years.map { "سال $it" })
        }
        yearSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                refresh()
            }
        }
        root.addView(yearSpinner, LinearLayout.LayoutParams(-1, dp(52)))
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        toolbar.addView(action("خروجی Excel", "⤓") { export() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(8), dp(3), dp(8)) })
        toolbar.addView(action("خروج", "⌂") { finish() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(8), dp(3), dp(8)) })
        root.addView(toolbar)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        refresh()
    }

    private fun refresh() {
        if (!::body.isInitialized) return
        shownYear = years.getOrNull(yearSpinner.selectedItemPosition) ?: return
        body.removeAllViews()
        val monthly = monthly(shownYear)
        val workshops = workshops(shownYear)
        val previous = monthly(shownYear - 1)
        val totalSubject = monthly.sumOf { it.subject }
        val previousSubject = previous.sumOf { it.subject }
        val totalPeople = monthly.sumOf { it.people }
        val totalDays = monthly.sumOf { it.days }

        val summary = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg(Color.WHITE, 13, border)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        summary.addView(label("جمع سال $shownYear", 15f, blue).apply {
            setTypeface(null, Typeface.BOLD)
        })
        summary.addView(label(
            "لیست‌ها: ${monthly.sumOf { it.lists }} • ردیف‌های کارکرد: $totalPeople\n" +
                "جمع روزها: ${amount(totalDays)} • جمع مشمول: ${amount(totalSubject)} ریال\n" +
                "سال قبل: ${amount(previousSubject)} ریال" +
                if (previousSubject > 0L) {
                    val delta = ((totalSubject - previousSubject) * 100.0 / previousSubject)
                    String.format(java.util.Locale.US, " (%+.1f%%)", delta)
                } else "",
            12f, ink
        ).apply { setPadding(0, dp(7), 0, 0) })
        body.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        body.addView(section("جمع ماهانه"))
        body.addView(table(
            listOf("ماه", "لیست", "نفر", "روز", "جمع مشمول"),
            monthly.map {
                listOf(
                    it.month.toString().padStart(2, '0'), it.lists.toString(),
                    it.people.toString(), it.days.toString(), amount(it.subject)
                )
            }
        ))
        body.addView(section("کارگاه‌ها"))
        body.addView(table(
            listOf("کارگاه", "کد", "لیست", "نفر", "جمع مشمول"),
            workshops.map {
                listOf(it.name, it.code, it.lists.toString(), it.people.toString(), amount(it.subject))
            }
        ))
        if (monthly.all { it.lists == 0 }) {
            body.addView(label("برای این سال لیستی ثبت نشده است.", 13f, muted))
        }
    }

    private fun section(text: String) = label(text, 16f, blue).apply {
        setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(14), 0, dp(7))
    }

    private fun table(headers: List<String>, rows: List<List<String>>): View {
        val scroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
            background = bg(Color.WHITE, 12, border)
        }
        val table = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val widths = listOf(170, 70, 60, 65, 135)
        fun row(values: List<String>, header: Boolean, index: Int) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                background = bg(if (header) blue else if (index % 2 == 0) Color.WHITE else SuraUi.pastel, 5)
            }
            values.forEachIndexed { i, value ->
                line.addView(
                    label(value, if (header) 11.5f else 12f, if (header) Color.WHITE else ink).apply {
                        gravity = Gravity.CENTER
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(dp(4), dp(9), dp(4), dp(9))
                        if (header) setTypeface(null, Typeface.BOLD)
                    },
                    LinearLayout.LayoutParams(dp(widths.getOrElse(i) { 100 }), -2)
                )
            }
            table.addView(line)
        }
        row(headers, true, 0)
        rows.forEachIndexed { index, values -> row(values, false, index) }
        if (rows.isEmpty()) {
            table.addView(label("داده‌ای نیست.", 12f, muted).apply {
                setPadding(dp(9), dp(12), dp(9), dp(12))
            })
        }
        scroll.addView(table)
        return scroll
    }

    private fun monthly(year: Int): List<MonthRow> {
        val result = mutableListOf<MonthRow>()
        store.readableDatabase.rawQuery(
            """SELECT l.month,COUNT(DISTINCT l.id),COUNT(i.id),COALESCE(SUM(i.days),0),
                      COALESCE(SUM(i.days*i.daily_wage+i.benefits+i.days*i.seniority_daily+i.marital_allowance+i.subject_nonrecurring_benefits),0)
               FROM insurance_lists l LEFT JOIN insurance_list_items i ON i.list_id=l.id
               WHERE l.year=? GROUP BY l.month ORDER BY l.month""",
            arrayOf(year.toString())
        ).use { c ->
            while (c.moveToNext()) result.add(
                MonthRow(c.getInt(0), c.getInt(1), c.getInt(2), c.getLong(3), c.getLong(4))
            )
        }
        return result
    }

    private fun workshops(year: Int): List<WorkshopRow> {
        val result = mutableListOf<WorkshopRow>()
        store.readableDatabase.rawQuery(
            """SELECT w.name,w.code,COUNT(DISTINCT l.id),COUNT(i.id),
                      COALESCE(SUM(i.days),0),
                      COALESCE(SUM(i.days*i.daily_wage+i.benefits+i.days*i.seniority_daily+i.marital_allowance+i.subject_nonrecurring_benefits),0)
               FROM workshops w
               JOIN insurance_lists l ON l.workshop_id=w.id AND l.year=?
               LEFT JOIN insurance_list_items i ON i.list_id=l.id
               GROUP BY w.id ORDER BY 6 DESC""",
            arrayOf(year.toString())
        ).use { c ->
            while (c.moveToNext()) result.add(
                WorkshopRow(
                    c.getString(0) ?: "", c.getString(1) ?: "",
                    c.getInt(2), c.getInt(3), c.getLong(4), c.getLong(5)
                )
            )
        }
        return result
    }

    private fun export() {
        if (shownYear == 0) return
        val monthly = monthly(shownYear)
        val workshops = workshops(shownYear)
        Thread {
            val outcome = runCatching {
                fun text(value: String) = XlsxWriter.Cell.Text(value)
                fun number(value: Long) = XlsxWriter.Cell.Number(value)
                val monthSheet = mutableListOf<List<XlsxWriter.Cell>>()
                monthSheet.add(listOf(text("جمع ماهانه سال $shownYear")))
                monthSheet.add(listOf(text("ماه"), text("لیست"), text("نفر"), text("روز"), text("جمع مشمول")))
                monthly.forEach {
                    monthSheet.add(
                        listOf(
                            number(it.month.toLong()), number(it.lists.toLong()),
                            number(it.people.toLong()), number(it.days), number(it.subject)
                        )
                    )
                }
                val workshopSheet = mutableListOf<List<XlsxWriter.Cell>>()
                workshopSheet.add(listOf(text("کارگاه‌های سال $shownYear")))
                workshopSheet.add(listOf(text("کارگاه"), text("کد"), text("لیست"), text("نفر"), text("جمع مشمول")))
                workshops.forEach {
                    workshopSheet.add(
                        listOf(
                            text(it.name), text(it.code), number(it.lists.toLong()),
                            number(it.people.toLong()), number(it.subject)
                        )
                    )
                }
                val bytes = XlsxWriter.write(
                    listOf(
                        XlsxWriter.Sheet("ماهانه", monthSheet),
                        XlsxWriter.Sheet("کارگاه‌ها", workshopSheet)
                    )
                )
                DiskSaver.save(
                    this, "Sura-Annual-$shownYear.xlsx", bytes,
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                )
            }
            runOnUiThread {
                outcome.fold({ toast("گزارش ذخیره شد: $it") }, {
                    toast("خروجی انجام نشد: ${it.message}")
                })
            }
        }.start()
    }

    private fun amount(value: Long) = String.format(java.util.Locale.US, "%,d", value)
}
