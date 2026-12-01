package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Pre-flight control screen (spec §11/§12): shows every blocking issue and every
 * warning of one monthly list in a single place, before the official DBF files
 * are produced. The DBF export itself stays in the monthly list screen, which
 * receives the export request back from this screen.
 */
class ListCheckActivity : Activity() {
    companion object {
        const val EXTRA_LIST_ID = "list_id"
        const val EXTRA_EXPORT_LIST_ID = "export_list_id"
    }

    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line
    private val danger = SuraUi.danger
    private val good = SuraUi.good
    private val amber = Color.rgb(151, 88, 37)

    private var listId = 0L
    private var report: ListCheck.Report? = null
    private var checking = false

    private lateinit var body: LinearLayout
    private lateinit var exportAction: TextView

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun shape(color: Int, radius: Int = 13, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }
    private fun label(value: String, size: Float = 14f, color: Int = ink) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
    }
    private fun action(caption: String, symbol: String, run: () -> Unit) =
        label("$symbol  $caption", 13.5f, blue).apply {
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            background = shape(Color.WHITE, 12, border)
            elevation = dp(2).toFloat()
            SuraUi.touch(this@ListCheckActivity, this)
            setOnClickListener { run() }
        }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = SuraUi.charcoal
        listId = intent.getLongExtra(EXTRA_LIST_ID, 0L)
        if (listId <= 0L) {
            toast("لیستی برای بررسی انتخاب نشده است")
            finish()
            return
        }
        draw()
        reload()
    }

    private fun draw() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(15), dp(16), dp(15), dp(30))
            setBackgroundColor(SuraUi.canvas)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false; addView(root) }
        setContentView(SuraUi.mount(this, scroll, "lists"))
        root.addView(
            SuraUi.banner(
                this, "کنترل نهایی پیش از تأیید لیست",
                "همهٔ خطاها و هشدارهای لیست در یک نگاه", "shield"
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        toolbar.addView(action("بررسی مجدد", "↻") { reload() },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        toolbar.addView(action("ریزکارکرد", "↗") {
            startActivity(
                Intent(this, WorkDetailActivity::class.java).putExtra("list_id", listId)
            )
        }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        root.addView(toolbar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        exportAction = action("تهیه فایل دیسکت (DBF)", "⤓") { requestExport() }
        root.addView(exportAction, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(12) })

        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
    }

    private fun reload() {
        if (checking) return
        checking = true
        report = null
        body.removeAllViews()
        body.addView(
            label("در حال بررسی لیست…", 14f, muted).apply { setPadding(dp(6), dp(18), dp(6), dp(18)) }
        )
        Thread {
            val outcome = runCatching { TaminDiskExport.inspect(store.readableDatabase, listId) }
            runOnUiThread {
                checking = false
                outcome.fold({ result ->
                    report = result
                    showReport(result)
                }, { error ->
                    body.removeAllViews()
                    body.addView(
                        label(
                            "بررسی انجام نشد: ${error.message ?: "خطای نامشخص"}",
                            13f, danger
                        ).apply {
                            background = shape(Color.rgb(253, 236, 236), 13, danger)
                            setPadding(dp(12), dp(13), dp(12), dp(13))
                        }
                    )
                })
            }
        }.start()
    }

    private fun showReport(result: ListCheck.Report) {
        body.removeAllViews()
        showSummary(result)
        showStatus(result)
        showIssues(result)
        showPeople(result)
        body.addView(
            label(
                "این بررسی فقط داده‌های برنامه را کنترل می‌کند؛ پذیرش نهایی فایل در سامانهٔ تأمین اجتماعی " +
                    "باید با بارگذاری آزمایشی همان فایل در سامانه انجام شود.",
                11.5f, muted
            ).apply { setPadding(dp(4), dp(14), dp(4), dp(10)) }
        )
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(Color.WHITE, 13, border)
        setPadding(dp(6), dp(6), dp(6), dp(6))
    }

    private fun infoRow(key: String, value: String, emphasis: Boolean = false): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            label(key, 12.5f, muted).apply { setPadding(dp(8), dp(9), dp(4), dp(9)) },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        row.addView(
            label(value, 13f, ink).apply {
                if (emphasis) setTypeface(null, Typeface.BOLD)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(9), dp(8), dp(9))
            },
            LinearLayout.LayoutParams(0, -2, 1.35f)
        )
        return row
    }

    private fun showSummary(result: ListCheck.Report) {
        body.addView(
            label("مشخصات لیست", 16f, blue).apply {
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, dp(8))
            }
        )
        val card = card()
        val rows = listOf(
            "کارگاه" to "${result.workshop} — ${result.workshopCode}",
            "دوره" to result.period,
            "شماره لیست" to result.listNo,
            "تعداد بیمه‌شده" to "${result.people} نفر",
            "جمع روزهای کارکرد" to result.totalDays.toString(),
            "جمع مشمول بیمه" to "${amount(result.totalSubject)} ریال",
            "جمع سهم بیمه‌شده" to "${amount(result.totalInsured)} ریال",
            "سهم کارفرما پس از معافیت" to "${amount(result.totalEmployer)} ریال",
            "جمع حق بیمه قابل پرداخت" to "${amount(result.totalPayable)} ریال"
        )
        rows.forEachIndexed { index, (key, value) ->
            infoRow(key, value, emphasis = index == rows.lastIndex).apply {
                background = shape(if (index % 2 == 0) Color.WHITE else SuraUi.pastel, 6)
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }.also { card.addView(it) }
        }
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }

    private fun showStatus(result: ListCheck.Report) {
        val blocked = !result.ready
        val title = if (blocked)
            "${result.blockers.size} خطای بازدارنده — فایل دیسکت ساخته نمی‌شود"
        else
            "آمادهٔ تهیه فایل دیسکت"
        val note = if (blocked)
            "خطاهای زیر را اصلاح کنید و دوباره «بررسی مجدد» را بزنید."
        else if (result.warnings.isNotEmpty())
            "${result.warnings.size} هشدار برای بررسی وجود دارد؛ هشدار مانع ساخت فایل نیست."
        else
            "هیچ خطا یا هشداری پیدا نشد."
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(
                if (blocked) Color.rgb(253, 236, 236) else Color.rgb(232, 246, 240),
                13, if (blocked) danger else good
            )
            setPadding(dp(14), dp(13), dp(14), dp(13))
        }
        box.addView(label(title, 15f, if (blocked) danger else good).apply {
            setTypeface(null, Typeface.BOLD)
        })
        box.addView(label(note, 12f, if (blocked) danger else good).apply {
            setPadding(0, dp(6), 0, 0)
        })
        body.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        exportAction.background = shape(Color.WHITE, 12, if (result.ready) good else border)
        exportAction.setTextColor(if (result.ready) good else blue)
    }

    private fun showIssues(result: ListCheck.Report) {
        if (result.ready.not()) {
            body.addView(
                label("خطاهای بازدارنده", 16f, danger).apply {
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, dp(2), 0, dp(8))
                }
            )
            result.blockerGroups().forEach { (area, items) ->
                body.addView(
                    label(area, 13f, ink).apply {
                        setTypeface(null, Typeface.BOLD)
                        setPadding(dp(2), dp(10), dp(2), dp(5))
                    }
                )
                val card = card()
                items.forEach { issue ->
                    card.addView(issueRow(issue, danger))
                }
                body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
        }
        if (result.warnings.isNotEmpty()) {
            body.addView(
                label("هشدارها (${result.warnings.size})", 16f, amber).apply {
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, dp(14), 0, dp(8))
                }
            )
            result.warningGroups().forEach { (area, items) ->
                body.addView(
                    label(area, 13f, ink).apply {
                        setTypeface(null, Typeface.BOLD)
                        setPadding(dp(2), dp(10), dp(2), dp(5))
                    }
                )
                val card = card()
                items.forEach { issue ->
                    card.addView(issueRow(issue, amber))
                }
                body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
        }
    }

    private fun issueRow(issue: ListCheck.Issue, color: Int): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.TOP
        }
        val symbol = if (issue.level == ListCheck.Level.BLOCKER) "✕" else "⚠"
        row.addView(
            label(symbol, 13f, color).apply {
                setPadding(dp(8), dp(10), dp(4), dp(10))
                setTypeface(null, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(dp(24), -2)
        )
        row.addView(
            label(issue.message, 12.5f, ink).apply {
                setPadding(dp(2), dp(10), dp(8), dp(10))
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        return row
    }

    private fun cell(value: String, width: Int, header: Boolean, color: Int = ink): TextView =
        label(value, if (header) 11.5f else 12f, color).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(8))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(46)
            if (header) setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(dp(width), -2)
        }

    private fun peopleRow(
        values: List<Pair<String, Int>>,
        header: Boolean = false,
        background: Int = Color.WHITE
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER_VERTICAL
        this.background = shape(background, 6)
        values.forEachIndexed { index, (text, width) ->
            addView(
                cell(
                    text, width, header,
                    if (header) Color.WHITE else if (index == values.lastIndex) statusColor(text) else ink
                )
            )
        }
    }

    private fun statusColor(text: String): Int = when {
        text.startsWith("✓") -> good
        text.startsWith("✕") -> danger
        text.startsWith("⚠") -> amber
        else -> ink
    }

    private fun showPeople(result: ListCheck.Report) {
        body.addView(
            label("جزئیات بیمه‌شدگان (${result.lines.size})", 16f, blue).apply {
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(14), 0, dp(8))
            }
        )
        val horizontal = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
            background = shape(Color.WHITE, 13, border)
        }
        val table = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        table.addView(
            peopleRow(
                listOf(
                    "نام" to 155, "شماره بیمه" to 100, "روز" to 46,
                    "مشمول" to 115, "سهم بیمه‌شده" to 110, "وضعیت" to 60
                ),
                header = true,
                background = blue
            )
        )
        result.lines.forEachIndexed { index, line ->
            val state = when {
                line.blockers > 0 -> "✕ ${line.blockers}"
                line.warnings > 0 -> "⚠ ${line.warnings}"
                else -> "✓"
            }
            table.addView(
                peopleRow(
                    listOf(
                        line.name to 155,
                        line.insuranceNo to 100,
                        line.days.toString() to 46,
                        amount(line.subject) to 115,
                        amount(line.insured) to 110,
                        state to 60
                    ),
                    background = if (index % 2 == 0) Color.WHITE else SuraUi.pastel
                )
            )
        }
        if (result.lines.isEmpty()) {
            table.addView(
                label("بیمه‌شده‌ای در این لیست نیست.", 13f, muted).apply {
                    setPadding(dp(10), dp(14), dp(10), dp(14))
                }
            )
        }
        horizontal.addView(table)
        body.addView(horizontal, LinearLayout.LayoutParams(-1, -2))
        body.addView(
            label("جدول به طرفین قابل پیمایش است؛ ✕ خطای بازدارنده و ⚠ هشدار هر نفر است.",
                11.5f, muted).apply { setPadding(dp(4), dp(7), dp(4), dp(2)) }
        )
    }

    private fun requestExport() {
        val current = report
        if (current == null) {
            toast("بررسی لیست هنوز کامل نشده است")
            return
        }
        if (!current.ready) {
            AlertDialog.Builder(this)
                .setTitle("تهیه فایل دیسکت ممکن نیست")
                .setMessage(
                    "${current.blockers.size} خطای بازدارنده باید اصلاح شود. " +
                        "خطاها در همین صفحه فهرست شده‌اند."
                )
                .setPositiveButton("باشه", null)
                .show()
            return
        }
        setResult(
            RESULT_OK,
            Intent().putExtra(EXTRA_EXPORT_LIST_ID, listId)
        )
        runCatching {
            val db = store.writableDatabase
            db.update(
                "insurance_lists",
                android.content.ContentValues().apply { put("checked_at", System.currentTimeMillis()) },
                "id=?", arrayOf(listId.toString())
            )
            AuditLog.write(db, "check", "insurance_lists", listId, "کنترل نهایی بدون خطای بازدارنده تأیید شد")
        }
        finish()
        toast("لیست تأیید شد؛ ساخت فایل دیسکت آغاز می‌شود")
    }

    private fun amount(value: Long) = String.format(java.util.Locale.US, "%,d", value)
}
