package ir.saba.insurancedisk

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Read-only audit trail of financial, identity and archive changes. */
class AuditActivity : Activity() {
    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line
    private val good = SuraUi.good
    private val danger = SuraUi.danger
    private lateinit var body: LinearLayout
    private var query = ""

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
        "$symbol  $text", 13.5f, blue
    ).apply {
        gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
        background = bg(Color.WHITE, 12, border); elevation = dp(2).toFloat()
        SuraUi.touch(this@AuditActivity, this)
        setOnClickListener { run() }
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
        setContentView(SuraUi.mount(this, scroll, "home"))
        root.addView(
            SuraUi.banner(
                this, "لاگ حسابرسی",
                "چه کسی، چه زمانی و چه چیزی را تغییر داده است", "shield"
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            background = bg(Color.WHITE, 13, border)
            setPadding(dp(9), dp(5), dp(9), dp(5))
        }
        val search = EditText(this).apply {
            hint = "جست‌وجو در شرح، نوع رکورد یا شناسه"
            setSingleLine(true); textSize = 13f; setTextColor(ink)
            setText(query); setSelection(query.length)
        }
        searchRow.addView(search, LinearLayout.LayoutParams(0, dp(47), 1f))
        searchRow.addView(action(if (SuraUi.isCompact(this)) "" else "جست‌وجو", "⌕") {
            query = search.text.toString().trim(); refresh()
        }, LinearLayout.LayoutParams(dp(if (SuraUi.isCompact(this)) 54 else 105), dp(48)))
        root.addView(searchRow, LinearLayout.LayoutParams(-1, -2))

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        toolbar.addView(action("ذخیره گزارش", "⤓") { export() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(8), dp(3), dp(8)) })
        toolbar.addView(action("خروج", "⌂") { finish() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(8), dp(3), dp(8)) })
        root.addView(toolbar)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        refresh()
    }

    private fun refresh() {
        body.removeAllViews()
        val entries = AuditLog.entries(store.readableDatabase, 500, query)
        body.addView(label("${entries.size} رکورد", 12f, muted).apply {
            setPadding(0, 0, 0, dp(7))
        })
        if (entries.isEmpty()) {
            body.addView(label("رکوردی برای نمایش نیست.", 13f, muted))
            return
        }
        entries.forEachIndexed { index, entry ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = bg(if (index % 2 == 0) Color.WHITE else SuraUi.pastel, 11, border)
                setPadding(dp(11), dp(10), dp(11), dp(10))
            }
            card.addView(label(
                "${AuditLog.actionName(entry.action)} • ${AuditLog.entityName(entry.entity)}" +
                    if (entry.entityId > 0) " #${entry.entityId}" else "",
                13.5f, blue
            ).apply { setTypeface(null, Typeface.BOLD) })
            card.addView(label(entry.detail.ifBlank { "—" }, 12.5f, ink).apply {
                setPadding(0, dp(5), 0, dp(4))
            })
            card.addView(label(AuditLog.time(entry.createdAt), 10.5f, muted))
            body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        body.addView(label(
            "این لاگ فقط افزودنی است و از صفحه حذف نمی‌شود. برای پاک‌سازی کامل، فقط از بازیابی پشتیبان استفاده کنید.",
            11f, muted
        ).apply { setPadding(dp(4), dp(9), dp(4), dp(4)) })
    }

    private fun export() {
        Thread {
            val outcome = runCatching {
                DiskSaver.save(
                    this,
                    "Sura-Audit-${System.currentTimeMillis()}.txt",
                    AuditLog.asText(store.readableDatabase).toByteArray(Charsets.UTF_8),
                    "text/plain"
                )
            }
            runOnUiThread {
                outcome.fold({ toast("گزارش ذخیره شد: $it") }, {
                    toast("ذخیره گزارش انجام نشد: ${it.message}")
                })
            }
        }.start()
    }
}
