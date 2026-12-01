package ir.saba.insurancedisk

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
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
import java.io.ByteArrayOutputStream

/**
 * Compares the two official DBF files (for example a branch-accepted sample) with
 * SURA's generated pair for one list. This is the practical acceptance check that
 * does not require uploading anything or modifying user records.
 */
class DbfReconcileActivity : Activity() {
    companion object {
        const val EXTRA_LIST_ID = "list_id"
        private const val PICK_WORKSHOP = 911
        private const val PICK_INSURED = 912
        private const val MAX_FILE = 16 * 1024 * 1024
    }

    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line
    private val good = SuraUi.good
    private val danger = SuraUi.danger
    private lateinit var workshopSpinner: Spinner
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private val lists = mutableListOf<Pair<Long, String>>()
    private var workshopBytes: ByteArray? = null
    private var insuredBytes: ByteArray? = null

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
        SuraUi.touch(this@DbfReconcileActivity, this)
        setOnClickListener { run() }
    }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = SuraUi.charcoal
        loadLists()
        draw()
    }

    private fun loadLists() {
        store.readableDatabase.rawQuery(
            """SELECT l.id,w.name,w.code,l.year,l.month,l.list_number
               FROM insurance_lists l JOIN workshops w ON w.id=l.workshop_id
               ORDER BY l.year DESC,l.month DESC,l.id DESC""", null
        ).use { c ->
            while (c.moveToNext()) lists.add(
                c.getLong(0) to "${c.getString(1)} • ${c.getString(2)} • " +
                    "${c.getInt(3)}/${c.getInt(4).toString().padStart(2, '0')} • " +
                    c.getInt(5).toString().padStart(2, '0')
            )
        }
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
                this, "تطبیق با DBF رسمی",
                "مقایسه ساختار و مبالغ با نمونه پذیرفته‌شده شعبه", "report"
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        root.addView(label(
            "دو فایل DSKKAR00.DBF و DSKWOR00.DBF را انتخاب کنید. برنامه فایل‌های تولیدی همان لیست را " +
                "با آن‌ها مقایسه می‌کند؛ هیچ داده‌ای تغییر نمی‌کند.",
            12f, muted
        ).apply {
            background = bg(Color.WHITE, 12, border)
            setPadding(dp(12), dp(11), dp(12), dp(11))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        if (lists.isEmpty()) {
            root.addView(label("هیچ لیست ماهانه‌ای برای مقایسه وجود ندارد.", 13f, danger))
            root.addView(action("خروج", "⌂") { finish() },
                LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })
            return
        }
        workshopSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@DbfReconcileActivity,
                android.R.layout.simple_spinner_dropdown_item,
                lists.map { it.second }
            )
        }
        val requested = intent.getLongExtra(EXTRA_LIST_ID, 0L)
        val index = lists.indexOfFirst { it.first == requested }
        if (index >= 0) workshopSpinner.setSelection(index)
        root.addView(label("لیست تولیدی مبنا", 12f, muted))
        root.addView(workshopSpinner, LinearLayout.LayoutParams(-1, dp(52)))
        workshopSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {}
        }

        val files = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        files.addView(action("۱) DSKKAR00.DBF", "⇧") { pick(PICK_WORKSHOP) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(10), dp(3), dp(4)) })
        files.addView(action("۲) DSKWOR00.DBF", "⇧") { pick(PICK_INSURED) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(10), dp(3), dp(4)) })
        root.addView(files)
        status = label("هر دو فایل انتخاب نشده‌اند.", 12f, muted).apply {
            setPadding(0, dp(4), 0, dp(7))
        }
        root.addView(status)
        root.addView(action("مقایسه فایل‌ها", "↔") { compare() },
            LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
        root.addView(action("خروج", "⌂") { finish() },
            LinearLayout.LayoutParams(-1, dp(46)))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun pick(request: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, request)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val bytes = runCatching { read(uri) }.getOrElse {
            toast("خواندن فایل ممکن نشد: ${it.message}")
            return
        }
        if (requestCode == PICK_WORKSHOP) workshopBytes = bytes
        if (requestCode == PICK_INSURED) insuredBytes = bytes
        status.text = buildString {
            append("فایل کارگاه: ")
            append(if (workshopBytes == null) "انتخاب نشده" else "${workshopBytes!!.size / 1024} کیلوبایت")
            append("  •  فایل بیمه‌شدگان: ")
            append(if (insuredBytes == null) "انتخاب نشده" else "${insuredBytes!!.size / 1024} کیلوبایت")
        }
    }

    private fun compare() {
        val workshop = workshopBytes ?: run { toast("فایل DSKKAR00.DBF را انتخاب کنید"); return }
        val insured = insuredBytes ?: run { toast("فایل DSKWOR00.DBF را انتخاب کنید"); return }
        val listId = lists.getOrNull(workshopSpinner.selectedItemPosition)?.first ?: return
        body.removeAllViews()
        body.addView(label("در حال مقایسه…", 13f, muted))
        Thread {
            val outcome = runCatching {
                val generated = TaminDiskExport.build(store.readableDatabase, listId)
                    .getOrElse { throw IllegalArgumentException(it.message) }
                DbfReconcile.compare(generated, workshop, insured)
            }
            runOnUiThread {
                body.removeAllViews()
                outcome.fold({ report -> show(report) }, { error ->
                    body.addView(label(
                        "مقایسه انجام نشد: ${error.message ?: "خطای نامشخص"}",
                        13f, danger
                    ).apply {
                        background = bg(Color.rgb(253, 236, 236), 12, danger)
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                    })
                })
            }
        }.start()
    }

    private fun show(report: DbfReconcile.Report) {
        body.addView(label(
            if (report.ready) "ساختار و مبالغ منطبق است" else "اختلاف بازدارنده پیدا شد",
            16f, if (report.ready) good else danger
        ).apply {
            setTypeface(null, Typeface.BOLD)
            background = bg(
                if (report.ready) Color.rgb(232, 246, 240) else Color.rgb(253, 236, 236),
                12, if (report.ready) good else danger
            )
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        body.addView(label(
            "رکوردهای تولیدشده: ${report.generatedPeople}  •  رکوردهای رسمی: ${report.officialPeople}",
            12f, ink
        ).apply { setPadding(0, dp(4), 0, dp(8)) })

        val group = report.differences.groupBy { it.area }
        group.forEach { (area, items) ->
            body.addView(label(area, 13.5f, blue).apply {
                setTypeface(null, Typeface.BOLD); setPadding(0, dp(10), 0, dp(5))
            })
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = bg(Color.WHITE, 12, border)
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }
            items.forEach { difference ->
                card.addView(label(
                    (if (difference.level == DbfReconcile.Level.ERROR) "✕ " else "⚠ ") +
                        difference.message,
                    12f,
                    if (difference.level == DbfReconcile.Level.ERROR) danger else Color.rgb(151, 88, 37)
                ).apply { setPadding(dp(7), dp(8), dp(7), dp(8)) })
            }
            body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        body.addView(label(
            "مقایسه فقط شاهد ساختاری است؛ پذیرش نهایی همچنان باید با بارگذاری همان فایل در سامانه/شعبه ثبت شود.",
            11.5f, muted
        ).apply { setPadding(dp(4), dp(10), dp(4), dp(4)) })
    }

    private fun read(uri: Uri): ByteArray {
        val output = ByteArrayOutputStream()
        contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count <= 0) break
                total += count
                require(total <= MAX_FILE) { "حجم فایل بیش از حد مجاز است." }
                output.write(buffer, 0, count)
            }
        } ?: throw IllegalArgumentException("فایل قابل خواندن نیست.")
        return output.toByteArray()
    }
}
