package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Read-only list of immutable submission packs with hash verification. */
class SubmissionArchiveActivity : Activity() {
    companion object { const val EXTRA_LIST_ID = "list_id" }

    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line
    private val good = SuraUi.good
    private val danger = SuraUi.danger
    private lateinit var body: LinearLayout
    private var onlyList: Long? = null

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
        SuraUi.touch(this@SubmissionArchiveActivity, this)
        setOnClickListener { run() }
    }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = SuraUi.charcoal
        onlyList = intent.getLongExtra(EXTRA_LIST_ID, 0L).takeIf { it > 0L }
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
                this, "آرشیو بسته‌های ارسال",
                "DBF، Excel، PDF و manifest با هش SHA-256", "shield"
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        root.addView(label(
            "هر بسته پس از ایجاد، تغییرناپذیر است. ویرایش بعدی لیست، بسته قبلی را تغییر نمی‌دهد " +
                "و می‌توانید هش فایل‌ها را دوباره کنترل کنید.",
            12f, muted
        ).apply {
            background = bg(Color.WHITE, 12, border)
            setPadding(dp(12), dp(11), dp(12), dp(11))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        root.addView(action("خروج", "⌂") { finish() },
            LinearLayout.LayoutParams(-1, dp(48)))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        refresh()
    }

    private fun refresh() {
        body.removeAllViews()
        val packs = SubmissionArchive.list(store.readableDatabase, onlyList)
        if (packs.isEmpty()) {
            body.addView(label("هنوز بسته ارسالی ثبت نشده است.", 13f, muted))
            return
        }
        packs.forEach { pack ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = bg(Color.WHITE, 13, border)
                setPadding(dp(12), dp(12), dp(12), dp(10))
            }
            card.addView(label(
                "${pack.workshop.ifBlank { "لیست #${pack.listId}" }} • ${pack.period}",
                15f, blue
            ).apply { setTypeface(null, Typeface.BOLD) })
            card.addView(label(
                "${AuditLog.time(pack.createdAt)} • ${pack.files.size} فایل\n" +
                    "جمع مشمول: ${amount(pack.totalSubject)} ریال\n" +
                    "سهم بیمه‌شده: ${amount(pack.totalInsured)} ریال • " +
                    "سهم کارفرما: ${amount(pack.totalEmployer)} ریال\n" +
                    "SHA-256: ${pack.manifestSha256.take(24)}…",
                11.5f, ink
            ).apply { setPadding(0, dp(6), 0, dp(4)) })
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            row.addView(action("کنترل هش", "☑") { verify(pack) },
                LinearLayout.LayoutParams(0, dp(43), 1f).apply { setMargins(dp(2), dp(6), dp(2), 0) })
            row.addView(action("ذخیره در دانلود", "⤓") { export(pack) },
                LinearLayout.LayoutParams(0, dp(43), 1f).apply { setMargins(dp(2), dp(6), dp(2), 0) })
            card.addView(row)
            body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        }
    }

    private fun verify(pack: SubmissionArchive.Pack) {
        Thread {
            val problems = SubmissionArchive.verify(pack)
            runOnUiThread {
                AlertDialog.Builder(this)
                    .setTitle(if (problems.isEmpty()) "آرشیو سالم است" else "مشکل در آرشیو")
                    .setMessage(
                        if (problems.isEmpty())
                            "هش manifest و همه فایل‌ها با مقدار ثبت‌شده یکسان است.\n\n" +
                                "SHA-256:\n${pack.manifestSha256}"
                        else problems.joinToString("\n")
                    )
                    .setPositiveButton("بستن", null)
                    .show()
            }
        }.start()
    }

    private fun export(pack: SubmissionArchive.Pack) {
        toast("در حال کپی بسته به Download/Sura…")
        Thread {
            val result = runCatching { SubmissionArchive.exportToDownloads(this, pack) }
            runOnUiThread {
                result.fold(
                    { paths -> AlertDialog.Builder(this).setTitle("بسته ذخیره شد")
                        .setMessage(paths.joinToString("\n"))
                        .setPositiveButton("بستن", null).show() },
                    { toast("ذخیره بسته انجام نشد: ${it.message}") }
                )
            }
        }.start()
    }

    private fun amount(value: Long) = String.format(java.util.Locale.US, "%,d", value)
}
