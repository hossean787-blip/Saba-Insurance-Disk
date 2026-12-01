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
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Yearly minimum wage rules, editable without shipping a new APK. */
class RulesActivity : Activity() {
    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line
    private val danger = SuraUi.danger
    private val good = SuraUi.good

    private lateinit var body: LinearLayout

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
        SuraUi.touch(this@RulesActivity, this)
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
                this, "قواعد سالانه دستمزد",
                "حداقل مزد روزانه، پایه سنوات و حق تأهل هر سال", "gear"
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        toolbar.addView(action("افزودن / ویرایش سال", "＋") { editRule(null) },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        toolbar.addView(action("خروج", "⌂") { finish() },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        root.addView(toolbar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        root.addView(
            label(
                "قواعد ۱۴۰۴ و ۱۴۰۵ از پیش ثبت شده‌اند. برای ۱۴۰۶ یا هر سال بعد، پس از اعلام رسمی " +
                    "حداقل دستمزد، همان عدد را اینجا ثبت کنید؛ محاسبه، کنترل پیش از ارسال و خروجی DBF " +
                    "بلافاصله از همین قاعده استفاده می‌کنند. عددی به‌صورت حدسی ثبت نشده است.",
                12f, muted
            ).apply {
                background = bg(Color.WHITE, 12, border)
                setPadding(dp(12), dp(11), dp(12), dp(11))
            },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        )

        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        refresh()
    }

    private fun refresh() {
        body.removeAllViews()
        val rules = WageRules.rules(store.readableDatabase)
        if (rules.isEmpty()) {
            body.addView(label("قاعده‌ای ثبت نشده است.", 13f, muted))
            return
        }
        rules.forEach { rule ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = bg(Color.WHITE, 13, border)
                setPadding(dp(12), dp(12), dp(12), dp(10))
            }
            val head = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(label("سال ${rule.year}", 16f, blue).apply {
                setTypeface(null, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (rule.year !in 1404..1405) {
                head.addView(action("حذف", "×") {
                    AlertDialog.Builder(this)
                        .setTitle("حذف قاعده سال ${rule.year}")
                        .setMessage("این قاعده حذف شود؟ محاسبات دوره‌های این سال پس از حذف متوقف می‌شود.")
                        .setPositiveButton("حذف") { _, _ ->
                            runCatching { WageRules.delete(store.writableDatabase, rule.year) }
                                .onSuccess { refresh(); toast("قاعده حذف شد") }
                                .onFailure { toast(it.message ?: "حذف انجام نشد") }
                        }
                        .setNegativeButton("انصراف", null).show()
                }, LinearLayout.LayoutParams(dp(66), dp(38)))
            }
            card.addView(head)
            card.addView(
                label(
                    "حداقل دستمزد روزانه: ${amount(rule.minimumDailyWage)} ریال\n" +
                        "پایه سنوات روزانه: ${amount(rule.seniorityDaily)} ریال\n" +
                        "حق تأهل ماهانه: ${amount(rule.maritalAllowance)} ریال",
                    12.5f, ink
                ).apply { setPadding(0, dp(7), 0, dp(5)) }
            )
            if (rule.note.isNotBlank()) {
                card.addView(label(rule.note, 11.5f, muted))
            }
            card.addView(action("ویرایش", "✎") { editRule(rule) },
                LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(7) })
            body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        }
    }

    private fun editRule(existing: WageRules.Rule?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        fun input(hint: String, value: String, numeric: Boolean = true): EditText =
            EditText(this).apply {
                this.hint = hint
                setText(value)
                textSize = 14f
                setSingleLine(true)
                if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
            }
        val year = input("سال شمسی، مثلاً 1406", existing?.year?.toString() ?: "1406")
        val minimum = input("حداقل دستمزد روزانه (ریال)", existing?.minimumDailyWage?.toString() ?: "")
        val seniority = input("پایه سنوات روزانه (ریال)", existing?.seniorityDaily?.toString() ?: "0")
        val marital = input("حق تأهل ماهانه (ریال)", existing?.maritalAllowance?.toString() ?: "0")
        val note = input("توضیح/منبع ابلاغ", existing?.note ?: "", numeric = false)
        listOf(year, minimum, seniority, marital, note).forEach { box.addView(it) }
        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "قاعده سالانه جدید" else "ویرایش قاعده ${existing.year}")
            .setView(box)
            .setPositiveButton("ذخیره") { _, _ ->
                val y = EmployeeRules.normalizeDigits(year.text.toString()).toIntOrNull()
                val min = EmployeeRules.normalizeDigits(minimum.text.toString()).toLongOrNull()
                val sen = EmployeeRules.normalizeDigits(seniority.text.toString()).toLongOrNull()
                val mar = EmployeeRules.normalizeDigits(marital.text.toString()).toLongOrNull()
                if (y == null || min == null || sen == null || mar == null) {
                    toast("سال و مبالغ را با عدد معتبر وارد کنید")
                    return@setPositiveButton
                }
                runCatching {
                    WageRules.save(store.writableDatabase, y, min, sen, mar, note.text.toString())
                }.onSuccess {
                    refresh()
                    toast("قاعده سال $y ذخیره شد")
                }.onFailure { toast(it.message ?: "ذخیره انجام نشد") }
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun amount(value: Long) = String.format(java.util.Locale.US, "%,d", value)
}
