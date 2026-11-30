package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*

/**
 * Excel import screen (spec §9): pick a .xlsx file, map its columns, review the
 * validated preview and write the rows into the selected monthly list.
 */
class ExcelImportActivity : Activity() {
    private companion object {
        const val PICK_FILE = 91
    }

    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line

    private var listId = 0L
    private var workshopId = 0L
    private var listLabel = ""
    private var period = ""
    private var year = 0
    private var month = 0

    private var sheet: List<List<String>>? = null
    private var headerIndex = 0
    private var mapping = linkedMapOf<ImportField, Int>()
    private var parsed: ParseResult? = null

    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var mappingCard: LinearLayout
    private lateinit var importButton: TextView

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun shape(color: Int, radius: Int = 14, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }
    private fun label(value: String, size: Float = 14f, color: Int = ink) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
    }
    private fun action(name: String, symbol: String, run: () -> Unit) =
        label("$symbol  $name", 13.5f, blue).apply {
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            background = shape(Color.WHITE, 12, border)
            elevation = dp(2).toFloat()
            SuraUi.touch(this@ExcelImportActivity, this)
            setOnClickListener { run() }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = SuraUi.charcoal
        listId = intent.getLongExtra("list_id", 0L)
        loadList()
        render()
    }

    private fun loadList() {
        store.readableDatabase.rawQuery(
            """SELECT l.year,l.month,w.id,w.name,w.code
               FROM insurance_lists l JOIN workshops w ON w.id=l.workshop_id WHERE l.id=?""",
            arrayOf(listId.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                year = c.getInt(0); month = c.getInt(1)
                workshopId = c.getLong(2)
                listLabel = "${c.getString(3)} — ${c.getString(4)}"
                period = "$year/${month.toString().padStart(2, '0')}"
            }
        }
    }

    private fun render() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(15), dp(16), dp(15), dp(30))
            setBackgroundColor(SuraUi.canvas)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        setContentView(SuraUi.mount(this, scroll, "lists"))
        root.addView(
            SuraUi.banner(this, "ورود اطلاعات از Excel", "تطبیق ستون‌ها، پیش‌نمایش و ثبت گروهی", "list"),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        val info = label(
            "لیست هدف: $listLabel\nدوره: $period",
            13f, ink
        ).apply {
            background = shape(Color.WHITE, 13, border)
            setPadding(dp(13), dp(13), dp(13), dp(13))
        }
        root.addView(info, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        root.addView(action("انتخاب فایل Excel (xlsx)", "＋") { pickFile() },
            LinearLayout.LayoutParams(-1, dp(50)))
        status = label("فایلی انتخاب نشده است. قالب: xlsx با یک ردیف عنوان ستون.", 12.5f, muted)
            .apply { setPadding(dp(5), dp(10), dp(5), dp(12)) }
        root.addView(status)

        root.addView(label("تطبیق ستون‌ها", 17f, blue).apply {
            setTypeface(null, Typeface.BOLD); setPadding(0, dp(6), 0, dp(8))
        })
        mappingCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(Color.WHITE, 13, border)
            setPadding(dp(11), dp(11), dp(11), dp(11))
        }
        mappingCard.addView(label("پس از انتخاب فایل، تطبیق خودکار اینجا نمایش داده می‌شود.", 12.5f, muted))
        root.addView(mappingCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        row.addView(action("ویرایش تطبیق", "✎") { editMapping() },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        row.addView(action("پیش‌نمایش و کنترل", "⌕") { preview() },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        root.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        importButton = action("ثبت نهایی در لیست", "✓") { confirmImport() }
        importButton.isEnabled = false
        importButton.alpha = 0.5f
        root.addView(importButton, LinearLayout.LayoutParams(-1, dp(52)))

        root.addView(label(
            "هیچ داده‌ای بدون تأیید شما ثبت نمی‌شود. اطلاعات هویتی کارمندان موجود بازنویسی نمی‌شود و فقط فیلدهای خالی تکمیل می‌گردد.",
            11.5f, muted
        ).apply { setPadding(dp(4), dp(14), dp(4), dp(8)) })
        root.addView(label(
            "قالب‌های پشتیبانی‌شده: xlsx (Excel 2007 به بعد). فایل‌های xls قدیمی پشتیبانی نمی‌شوند.",
            11.5f, muted
        ).apply { setPadding(dp(4), 0, dp(4), dp(8)) })
    }

    private fun pickFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/octet-stream",
                "application/zip"
            ))
        }
        startActivityForResult(intent, PICK_FILE)
    }

    @Deprecated("Activity result API kept for minSdk compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val name = uri.lastPathSegment ?: "file"
        if (name.lowercase().endsWith(".xls")) {
            alert("قالب قدیمی", "فایل‌های xls پشتیبانی نمی‌شوند؛ فایل را در Excel با قالب xlsx ذخیره کنید.")
            return
        }
        status.text = "در حال خواندن فایل…"
        Thread {
            val outcome = runCatching {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("فایل قابل خواندن نیست.")
                Xlsx.read(bytes)
            }
            runOnUiThread {
                outcome.fold({ rows ->
                    if (rows.isEmpty()) {
                        status.text = "برگه‌ای با داده پیدا نشد."
                        return@fold
                    }
                    sheet = rows
                    val header = ExcelImportRules.headerRow(rows)
                    if (header == null) {
                        status.text = "ردیف عنوان ستون‌ها شناسایی نشد؛ «ویرایش تطبیق» را بررسی کنید."
                        headerIndex = 0
                        mapping = linkedMapOf()
                    } else {
                        headerIndex = header
                        mapping = LinkedHashMap(ExcelImportRules.autoMap(rows[header]))
                        status.text = "فایل خوانده شد: ${rows.size} ردیف. ردیف عنوان: ${header + 1}"
                    }
                    parsed = null
                    importButton.isEnabled = false
                    importButton.alpha = 0.5f
                    renderMapping()
                }, { error ->
                    status.text = "خواندن فایل ناموفق بود: ${error.message}"
                })
            }
        }.start()
    }

    private fun renderMapping() {
        mappingCard.removeAllViews()
        val rows = sheet
        if (rows == null) {
            mappingCard.addView(label("پس از انتخاب فایل، تطبیق خودکار اینجا نمایش داده می‌شود.", 12.5f, muted))
            return
        }
        val headers = ExcelImportRules.headers(rows, headerIndex)
        if (headers.isEmpty()) {
            mappingCard.addView(label("عنوان ستون‌ها در دسترس نیست.", 12.5f, SuraUi.danger))
            return
        }
        mapping.forEach { (field, index) ->
            mappingCard.addView(label(
                "${field.label}: ${headers.getOrNull(index) ?: "ستون ${index + 1}"}",
                12.5f, ink
            ).apply { setPadding(dp(2), dp(5), dp(2), dp(5)) })
        }
        val missing = ExcelImportRules.missingRequired(mapping)
        if (missing.isEmpty()) {
            mappingCard.addView(label(
                "همه ستون‌های الزامی شناسایی شدند.",
                12f, SuraUi.good
            ).apply { setPadding(dp(2), dp(6), dp(2), dp(2)) })
        } else {
            mappingCard.addView(label(
                "ستون الزامی شناسایی نشد: ${missing.joinToString("، ") { it.label }} — با «ویرایش تطبیق» مشخص کنید.",
                12f, SuraUi.danger
            ).apply { setPadding(dp(2), dp(6), dp(2), dp(2)) })
        }
    }

    private fun editMapping() {
        val rows = sheet ?: run {
            alert("فایل انتخاب نشده", "ابتدا یک فایل xlsx انتخاب کنید.")
            return
        }
        val headers = ExcelImportRules.headers(rows, headerIndex)
        if (headers.isEmpty()) {
            alert("ستون‌ها نامشخص", "ردیف عنوان ستون‌ها پیدا نشد.")
            return
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }
        val spinners = linkedMapOf<ImportField, Spinner>()
        ImportField.entries.forEach { field ->
            container.addView(label(field.label + if (field.required) " *" else "", 12.5f, ink))
            val options = listOf("—") + headers.indices.map { "$it: ${headers[it]}" }
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(
                    this@ExcelImportActivity,
                    android.R.layout.simple_spinner_dropdown_item,
                    options
                )
                val current = mapping[field]
                setSelection(if (current != null) current + 1 else 0)
            }
            container.addView(spinner, LinearLayout.LayoutParams(-1, -2))
            spinners[field] = spinner
        }
        val scroll = ScrollView(this).apply { addView(container) }
        AlertDialog.Builder(this)
            .setTitle("تطبیق ستون‌ها")
            .setView(scroll)
            .setPositiveButton("تأیید") { _, _ ->
                mapping = linkedMapOf()
                spinners.forEach { (field, spinner) ->
                    val selection = spinner.selectedItemPosition
                    if (selection > 0) mapping[field] = selection - 1
                }
                parsed = null
                importButton.isEnabled = false
                importButton.alpha = 0.5f
                renderMapping()
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun preview() {
        val rows = sheet ?: run {
            alert("فایل انتخاب نشده", "ابتدا یک فایل xlsx انتخاب کنید.")
            return
        }
        val missing = ExcelImportRules.missingRequired(mapping)
        if (missing.isNotEmpty()) {
            alert("تطبیق ناقص", "ستون‌های الزامی مشخص نشده‌اند: ${missing.joinToString("، ") { it.label }}")
            return
        }
        val result = ExcelImportRules.parse(rows, headerIndex, mapping, year, month)
        parsed = result
        importButton.isEnabled = result.rows.isNotEmpty()
        importButton.alpha = if (result.rows.isNotEmpty()) 1f else 0.5f
        val message = StringBuilder()
            .append("ردیف‌های قابل ثبت: ").append(result.rows.size).append("\n")
            .append("ردیف‌های دارای خطا: ")
            .append(result.issues.map { it.rowNumber }.distinct().size).append("\n")
            .append("ردیف‌های خالی: ").append(result.emptyRows)
        if (result.issues.isNotEmpty()) {
            message.append("\n\nخطاها:\n")
            message.append(result.issues.take(12).joinToString("\n\n") { it.format() })
            if (result.issues.size > 12) message.append("\n\n… و ${result.issues.size - 12} خطای دیگر")
        }
        status.text = "${result.rows.size} ردیف آماده ثبت است؛ ${result.issues.size} خطا یافت شد."
        AlertDialog.Builder(this)
            .setTitle("پیش‌نمایش ورود اطلاعات")
            .setMessage(message.toString())
            .setPositiveButton("بستن", null)
            .show()
    }

    private fun confirmImport() {
        val result = parsed ?: run {
            alert("پیش‌نمایش لازم است", "ابتدا «پیش‌نمایش و کنترل» را اجرا کنید.")
            return
        }
        if (result.rows.isEmpty()) {
            alert("داده معتبری نیست", "هیچ ردیف معتبری برای ثبت وجود ندارد.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("ثبت ${result.rows.size} ردیف")
            .setMessage(
                "این ردیف‌ها در لیست $period ثبت می‌شوند.\n" +
                    "کارمندان موجود با کد ملی یکسان شناسایی می‌شوند و اطلاعات هویتی آن‌ها بازنویسی نمی‌شود.\n" +
                    "کارکرد و مبالغ این ردیف‌ها جایگزین مقادیر فعلی همان کارمند در این لیست می‌شود.\n\n" +
                    "ادامه می‌دهید؟"
            )
            .setPositiveButton("ثبت") { _, _ -> runImport(result.rows) }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun runImport(rows: List<ImportRow>) {
        status.text = "در حال ثبت…"
        importButton.isEnabled = false
        Thread {
            val outcome = runCatching { ExcelImporter.apply(store.writableDatabase, listId, rows) }
            runOnUiThread {
                outcome.fold({ report ->
                    status.text = "ثبت انجام شد: ${report.items} ردیف"
                    mappingCard.removeAllViews()
                    mappingCard.addView(label(
                        "ثبت انجام شد.\nکارمند جدید: ${report.created}\nکارمند موجود: ${report.updated}\n" +
                            "ردیف‌های ثبت‌شده: ${report.items}",
                        13f, SuraUi.good
                    ))
                    AlertDialog.Builder(this)
                        .setTitle("ورود اطلاعات کامل شد")
                        .setMessage(
                            "کارمند جدید: ${report.created}\n" +
                                "کارمند موجود (تکمیل/به‌روزرسانی): ${report.updated}\n" +
                                "ردیف‌های لیست: ${report.items}"
                        )
                        .setPositiveButton("بازگشت به لیست") { _, _ -> finish() }
                        .show()
                }, { error ->
                    status.text = "ثبت ناموفق بود."
                    importButton.isEnabled = true
                    alert("ثبت انجام نشد", error.message ?: "خطای نامشخص")
                })
            }
        }.start()
    }

    private fun alert(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton("بستن", null).show()
    }
}
