package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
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

/** Employer as an independent entity, linked to workshops without losing legacy text. */
class EmployerActivity : Activity() {
    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line
    private val danger = SuraUi.danger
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
        SuraUi.touch(this@EmployerActivity, this)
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
        setContentView(SuraUi.mount(this, scroll, "workshops"))
        root.addView(
            SuraUi.banner(this, "کارفرماها", "موجودیت مستقل و اتصال به یک یا چند کارگاه", "users"),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        toolbar.addView(action("کارفرمای جدید", "＋") { edit(null) },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(3), 0, dp(3), dp(10)) })
        toolbar.addView(action("خروج", "⌂") { finish() },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(3), 0, dp(3), dp(10)) })
        root.addView(toolbar)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        refresh()
    }

    private data class Employer(
        val id: Long, val name: String, val nationalId: String,
        val phone: String, val address: String, val workshops: Int
    )

    private fun employers(): List<Employer> {
        val rows = mutableListOf<Employer>()
        store.readableDatabase.rawQuery(
            """SELECT e.id,e.name,e.national_id,e.phone,e.address,COUNT(w.id)
               FROM employers e LEFT JOIN workshops w ON w.employer_id=e.id
               GROUP BY e.id ORDER BY e.name""", null
        ).use { c ->
            while (c.moveToNext()) rows.add(
                Employer(
                    c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "",
                    c.getString(3) ?: "", c.getString(4) ?: "", c.getInt(5)
                )
            )
        }
        return rows
    }

    private fun refresh() {
        body.removeAllViews()
        val rows = employers()
        if (rows.isEmpty()) {
            body.addView(label("هنوز کارفرمایی ثبت نشده است.", 13f, muted))
            return
        }
        rows.forEach { employer ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = bg(Color.WHITE, 13, border)
                setPadding(dp(12), dp(12), dp(12), dp(10))
            }
            card.addView(label(employer.name, 15f, blue).apply {
                setTypeface(null, Typeface.BOLD)
            })
            card.addView(label(
                "کارگاه‌های متصل: ${employer.workshops} • کد ملی: " +
                    employer.nationalId.ifBlank { "—" } + " • تلفن: " +
                    employer.phone.ifBlank { "—" },
                12f, muted
            ).apply { setPadding(0, dp(5), 0, dp(4)) })
            if (employer.address.isNotBlank()) {
                card.addView(label(employer.address, 12f, ink))
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            row.addView(action("ویرایش", "✎") { edit(employer) },
                LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
            row.addView(action("حذف", "×") { delete(employer) },
                LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
            card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
            body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        body.addView(label(
            "نام کارفرما در کارگاه‌های متصل هم به‌روزرسانی می‌شود؛ فایل DBF همچنان نام کارفرمای همان کارگاه را می‌نویسد.",
            11.5f, muted
        ).apply { setPadding(dp(4), dp(8), dp(4), dp(4)) })
    }

    private fun edit(existing: Employer?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        fun input(hint: String, value: String, numeric: Boolean = false) = EditText(this).apply {
            this.hint = hint; setText(value); textSize = 14f; setSingleLine(true)
            if (numeric) inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val name = input("نام کارفرما *", existing?.name ?: "")
        val national = input("کد ملی (اختیاری)", existing?.nationalId ?: "", numeric = true)
        val phone = input("تلفن (اختیاری)", existing?.phone ?: "", numeric = true)
        val address = input("نشانی (اختیاری)", existing?.address ?: "")
        listOf(name, national, phone, address).forEach { box.addView(it) }
        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "کارفرمای جدید" else "ویرایش کارفرما")
            .setView(box)
            .setPositiveButton("ذخیره") { _, _ ->
                val cleanName = name.text.toString().trim()
                if (cleanName.isBlank()) {
                    toast("نام کارفرما الزامی است")
                    return@setPositiveButton
                }
                val duplicate = store.readableDatabase.rawQuery(
                    "SELECT 1 FROM employers WHERE name=? AND id<>?",
                    arrayOf(cleanName, (existing?.id ?: -1L).toString())
                ).use { it.moveToFirst() }
                if (duplicate) {
                    toast("کارفرمایی با این نام قبلاً ثبت شده است")
                    return@setPositiveButton
                }
                val db = store.writableDatabase
                try {
                    db.beginTransaction()
                    try {
                        val values = ContentValues().apply {
                            put("name", cleanName)
                            put("national_id", EmployeeRules.normalizeDigits(national.text.toString()).trim())
                            put("phone", EmployeeRules.normalizeDigits(phone.text.toString()).trim())
                            put("address", address.text.toString().trim())
                        }
                        val id = if (existing == null) {
                            values.put("created_at", System.currentTimeMillis())
                            db.insertOrThrow("employers", null, values)
                        } else {
                            db.update("employers", values, "id=?", arrayOf(existing.id.toString()))
                            db.update(
                                "workshops",
                                ContentValues().apply { put("employer", cleanName) },
                                "employer_id=?",
                                arrayOf(existing.id.toString())
                            )
                            existing.id
                        }
                        AuditLog.write(
                            db,
                            if (existing == null) "create" else "update",
                            "employers", id, "کارفرما: $cleanName"
                        )
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                    refresh()
                    toast("کارفرما ذخیره شد")
                } catch (error: Exception) {
                    toast("ذخیره کارفرما انجام نشد: ${error.message}")
                }
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun delete(employer: Employer) {
        if (employer.workshops > 0) {
            toast("این کارفرما به ${employer.workshops} کارگاه متصل است و قابل حذف نیست")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("حذف کارفرما")
            .setMessage("کارفرمای «${employer.name}» حذف شود؟")
            .setPositiveButton("حذف") { _, _ ->
                store.writableDatabase.delete("employers", "id=?", arrayOf(employer.id.toString()))
                AuditLog.write(
                    store.writableDatabase, "delete", "employers", employer.id,
                    "کارفرما: ${employer.name}"
                )
                refresh()
                toast("کارفرما حذف شد")
            }
            .setNegativeButton("انصراف", null)
            .show()
    }
}
