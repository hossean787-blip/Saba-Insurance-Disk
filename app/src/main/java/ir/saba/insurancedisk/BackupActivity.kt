package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import android.widget.EditText
import android.text.InputType
import java.io.ByteArrayOutputStream

/**
 * Manual backup and restore screen (spec §13).
 *
 * A backup file is validated completely before the current data is touched, the
 * restore runs in one transaction, and a safety copy of the previous data is saved
 * automatically so a wrong file can never erase the working database.
 */
class BackupActivity : Activity() {
    private companion object {
        const val PICK_BACKUP = 81
        const val STORAGE_PERMISSION = 82
        const val MAX_BACKUP_BYTES = 25 * 1024 * 1024
        const val PREFS = "sura_backup"
        const val KEY_LAST_PATH = "last_path"
        const val KEY_LAST_TIME = "last_time"
    }

    private val store by lazy { MainActivity.Store(this) }
    private val blue = SuraUi.primary
    private val ink = SuraUi.title
    private val muted = SuraUi.muted
    private val border = SuraUi.line
    private val good = SuraUi.good
    private val danger = SuraUi.danger

    private lateinit var body: LinearLayout
    private var busy = false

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
            SuraUi.touch(this@BackupActivity, this)
            setOnClickListener { run() }
        }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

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
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false; addView(root) }
        setContentView(SuraUi.mount(this, scroll, "home"))
        root.addView(
            SuraUi.banner(this, "پشتیبان‌گیری و بازیابی", "نسخهٔ امن داده‌ها با اعتبارسنجی پیش از بازیابی", "shield"),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        refresh()
    }

    private fun refresh() {
        body.removeAllViews()
        body.addView(
            label("داده‌های فعلی", 16f, blue).apply {
                setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(8))
            }
        )
        val counts = currentCounts()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(Color.WHITE, 13, border)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        listOf(
            "کارگاه" to counts[0],
            "کارمند" to counts[1],
            "لیست ماهانه" to counts[2],
            "ریزکارکرد" to counts[3]
        ).forEachIndexed { index, (key, value) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                background = shape(if (index % 2 == 0) Color.WHITE else SuraUi.pastel, 6)
            }
            row.addView(label(key, 12.5f, muted).apply { setPadding(dp(9), dp(9), dp(6), dp(9)) },
                LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(value.toString(), 13f, ink).apply {
                setPadding(dp(6), dp(9), dp(9), dp(9))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(row)
        }
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        body.addView(
            label("وضعیت ساختار و مهاجرت", 16f, blue).apply {
                setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(8))
            }
        )
        body.addView(
            migrationStatusCard(),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        )

        body.addView(securitySection())
        body.addView(autoBackupSection())
        body.addView(toolsSection())

        body.addView(
            label("ساخت نسخهٔ پشتیبان", 16f, blue).apply {
                setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(8))
            }
        )
        body.addView(
            label(
                "یک فایل .${Backup.EXTENSION} از تمام اطلاعات ساخته و در Download/Sura ذخیره می‌شود. " +
                    "این فایل برای انتقال یا نگهداری در فضای امن مناسب است.",
                12f, muted
            ).apply { setPadding(dp(3), 0, dp(3), dp(9)) }
        )
        body.addView(action("ساخت و ذخیرهٔ پشتیبان", "⤓") { createBackup() },
            LinearLayout.LayoutParams(-1, dp(50)))
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val lastPath = prefs.getString(KEY_LAST_PATH, null)
        body.addView(
            label(
                if (lastPath == null) "هنوز پشتیبانی ساخته نشده است."
                else "آخرین پشتیبان: $lastPath",
                11.5f, muted
            ).apply { setPadding(dp(4), dp(9), dp(4), dp(20)) }
        )

        body.addView(
            label("بازیابی از فایل پشتیبان", 16f, blue).apply {
                setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(8))
            }
        )
        body.addView(
            label(
                "پیش از بازیابی، فایل کامل بررسی می‌شود و از اطلاعات فعلی یک نسخهٔ امن خودکار ساخته می‌شود. " +
                    "بازیابی در یک تراکنش انجام می‌شود؛ اگر خطایی رخ دهد اطلاعات فعلی دست‌نخورده می‌ماند.",
                12f, muted
            ).apply { setPadding(dp(3), 0, dp(3), dp(9)) }
        )
        body.addView(action("انتخاب فایل پشتیبان", "⇧") { pickBackup() },
            LinearLayout.LayoutParams(-1, dp(50)))
        body.addView(
            label(
                "بازیابی همهٔ اطلاعات فعلی را با محتوای فایل جایگزین می‌کند. پیش از تأیید، خلاصهٔ فایل نمایش داده می‌شود.",
                11.5f, SuraUi.muted
            ).apply { setPadding(dp(4), dp(9), dp(4), dp(4)) }
        )
    }

    private fun securitySection(): View {
        val enabled = AppLock.isEnabled(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(Color.WHITE, 13, border)
            setPadding(dp(12), dp(12), dp(12), dp(9))
        }
        box.addView(label("قفل برنامه", 16f, blue).apply { setTypeface(null, Typeface.BOLD) })
        box.addView(label(
            if (enabled) "قفل فعال است و در شروع بعدی برنامه رمز خواسته می‌شود."
            else "قفل غیرفعال است. برای حفاظت از کد ملی و شماره حساب، یک رمز محلی تعیین کنید.",
            12f, muted
        ).apply { setPadding(0, dp(5), 0, dp(8)) })
        if (!enabled) {
            box.addView(action("فعال‌سازی قفل با رمز عددی", "⌂") { changePin(enabled = false) },
                LinearLayout.LayoutParams(-1, dp(48)))
        } else {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            row.addView(action("تغییر رمز", "✎") { changePin(enabled = true) },
                LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
            row.addView(action("غیرفعال‌سازی", "×") { disableLock() },
                LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
            box.addView(row)
        }
        return box
    }

    private fun autoBackupSection(): View {
        val enabled = ScheduledBackup.isEnabled(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(Color.WHITE, 13, border)
            setPadding(dp(12), dp(12), dp(12), dp(9))
        }
        box.addView(label("پشتیبان خودکار روزانه", 16f, blue).apply { setTypeface(null, Typeface.BOLD) })
        box.addView(label(
            if (enabled)
                "فعال است؛ نسخه رمزنگاری‌شده در حافظه خصوصی برنامه نگهداری می‌شود (۱۴ نسخه آخر).\n" +
                    "آخرین: ${ScheduledBackup.lastPath(this) ?: "هنوز اجرا نشده"}" +
                    (ScheduledBackup.lastError(this)?.let { "\nآخرین خطا: $it" } ?: "")
            else "غیرفعال است. پشتیبان خودکار با کلید Android Keystore رمز می‌شود.",
            12f, if (ScheduledBackup.lastError(this) != null) danger else muted
        ).apply { setPadding(0, dp(5), 0, dp(8)) })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        row.addView(action(if (enabled) "غیرفعال‌سازی" else "فعال‌سازی", if (enabled) "×" else "✓") {
            ScheduledBackup.setEnabled(this, !enabled)
            if (!enabled) {
                toast("پشتیبان خودکار فعال شد؛ اولین نسخه تا ۱۰ دقیقه دیگر ساخته می‌شود")
            } else {
                toast("پشتیبان خودکار غیرفعال شد")
            }
            refresh()
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        if (enabled) {
            row.addView(action("اجرای فوری", "⤓") {
                toast("در حال ساخت پشتیبان خودکار…")
                Thread {
                    val result = runCatching { ScheduledBackup.runNow(this) }
                    runOnUiThread {
                        result.fold({ refresh(); toast("پشتیبان ساخته شد: ${it.absolutePath}") },
                            { toast("پشتیبان خودکار انجام نشد: ${it.message}") })
                    }
                }.start()
            }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        box.addView(row)
        return box
    }

    private fun toolsSection(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label("ابزارهای داده و گزارش", 16f, blue).apply {
            setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(8))
        })
        fun link(text: String, symbol: String, target: Class<out Activity>) =
            action(text, symbol) { startActivity(Intent(this, target)) }
        listOf(
            listOf(
                link("قواعد سالانه", "⚙", RulesActivity::class.java),
                link("لاگ حسابرسی", "☷", AuditActivity::class.java)
            ),
            listOf(
                link("آرشیو ارسال‌ها", "▣", SubmissionArchiveActivity::class.java),
                link("کارفرماها", "♟", EmployerActivity::class.java)
            ),
            listOf(
                link("گزارش سالانه", "▤", AnnualReportActivity::class.java),
                link("عملیات گروهی", "⎘", BulkActivity::class.java)
            )
        ).forEach { rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            rowItems.forEach { item ->
                row.addView(item, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                })
            }
            box.addView(row)
        }
        return box
    }

    private fun changePin(enabled: Boolean) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        fun pinInput(hint: String) = EditText(this).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 16f
            setSingleLine(true)
        }
        val current = if (enabled) pinInput("رمز فعلی") else null
        val first = pinInput("رمز جدید ۴ تا ۸ رقم")
        val second = pinInput("تکرار رمز جدید")
        current?.let { box.addView(it) }
        box.addView(first); box.addView(second)
        AlertDialog.Builder(this)
            .setTitle(if (enabled) "تغییر رمز برنامه" else "فعال‌سازی قفل برنامه")
            .setView(box)
            .setPositiveButton("ذخیره") { _, _ ->
                if (enabled && !AppLock.verify(this, current?.text.toString())) {
                    toast("رمز فعلی نادرست است")
                    return@setPositiveButton
                }
                if (first.text.toString() != second.text.toString()) {
                    toast("تکرار رمز یکسان نیست")
                    return@setPositiveButton
                }
                runCatching { AppLock.setPin(this, first.text.toString()) }
                    .onSuccess { refresh(); toast("قفل برنامه فعال شد") }
                    .onFailure { toast(it.message ?: "تعیین رمز انجام نشد") }
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun disableLock() {
        val input = EditText(this).apply {
            hint = "رمز فعلی"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("غیرفعال‌سازی قفل")
            .setMessage("برای غیرفعال‌سازی، رمز فعلی را وارد کنید.")
            .setView(input)
            .setPositiveButton("غیرفعال") { _, _ ->
                if (AppLock.disable(this, input.text.toString())) {
                    refresh()
                    toast("قفل برنامه غیرفعال شد")
                } else toast("رمز نادرست است")
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun migrationStatusCard(): View {
        val status = runCatching { Migrations.status(store.readableDatabase) }.getOrNull()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(Color.WHITE, 13, border)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        fun row(key: String, value: String, color: Int = ink) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(9), dp(8), dp(9), dp(8))
            }
            line.addView(label(key, 12f, muted), LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(label(value, 12f, color), LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(line)
        }
        row("نسخهٔ ساختار", MainActivity.Store.VERSION.toString())
        row(
            "آخرین مهاجرت",
            status?.let { "v${it.version} • ${migrationTime(it.appliedAt)}" } ?: "ثبت نشده"
        )
        row(
            "پشتیبان پیش از مهاجرت",
            status?.backupPath?.takeIf { it.isNotBlank() } ?: "—"
        )
        row(
            "مغایرت‌های شناسایی‌شده",
            (status?.issues?.size ?: 0).toString(),
            if ((status?.issues?.size ?: 0) > 0) danger else good
        )
        status?.issues?.forEach { issue ->
            card.addView(
                label("• ${issue.message}: ${issue.rows} ردیف", 11f, danger).apply {
                    setPadding(dp(11), dp(5), dp(11), dp(5))
                }
            )
        }
        return card
    }

    private fun migrationTime(value: Long): String =
        java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US)
            .format(java.util.Date(value))

    private fun currentCounts(): IntArray {
        fun count(table: String): Int = runCatching {
            store.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use {
                if (it.moveToFirst()) it.getInt(0) else 0
            }
        }.getOrDefault(0)
        return intArrayOf(
            count("workshops"), count("employees"),
            count("insurance_lists"), count("insurance_list_items")
        )
    }

    private fun needsStoragePermission(): Boolean =
        Build.VERSION.SDK_INT < 29 && checkSelfPermission(
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) != android.content.pm.PackageManager.PERMISSION_GRANTED

    private var pending: (() -> Unit)? = null

    private fun withStoragePermission(run: () -> Unit) {
        if (!needsStoragePermission()) {
            run()
            return
        }
        pending = run
        requestPermissions(
            arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE),
            STORAGE_PERMISSION
        )
    }

    private fun createBackup() = withStoragePermission {
        if (busy) return@withStoragePermission
        busy = true
        toast("در حال ساخت پشتیبان…")
        Thread {
            val outcome = runCatching {
                val snapshot = Backup.create(store.readableDatabase, MainActivity.Store.VERSION)
                val name = Backup.fileName()
                val path = DiskSaver.save(this, name, snapshot.bytes)
                Triple(name, path, snapshot.bytes.size)
            }
            runOnUiThread {
                busy = false
                outcome.fold({ (name, path, size) ->
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_LAST_PATH, path)
                        .putLong(KEY_LAST_TIME, System.currentTimeMillis())
                        .apply()
                    refresh()
                    AlertDialog.Builder(this)
                        .setTitle("پشتیبان ساخته شد")
                        .setMessage(
                            "فایل: $name\nمسیر: $path\nحجم: ${size / 1024} کیلوبایت\n\n" +
                                "این فایل را در جای امن نگه دارید."
                        )
                        .setPositiveButton("بستن", null)
                        .show()
                }, { error ->
                    AlertDialog.Builder(this)
                        .setTitle("ساخت پشتیبان انجام نشد")
                        .setMessage(error.message ?: "خطای نامشخص")
                        .setPositiveButton("بستن", null)
                        .show()
                })
            }
        }.start()
    }

    private fun pickBackup() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, PICK_BACKUP)
    }

    @Deprecated("Android activity result API used for the file picker.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_BACKUP || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        readAndConfirm(uri)
    }

    private fun readAndConfirm(uri: Uri) {
        if (busy) return
        busy = true
        toast("در حال بررسی فایل پشتیبان…")
        Thread {
            val outcome = runCatching {
                val bytes = readBytes(uri).let {
                    if (BackupCrypto.isEncrypted(it)) BackupCrypto.decrypt(it) else it
                }
                val meta = Backup.validate(bytes)
                bytes to meta
            }
            runOnUiThread {
                busy = false
                outcome.fold({ (bytes, meta) ->
                    val capacity = meta.counts
                    val message = StringBuilder()
                        .append("فایل معتبر است و با این نسخه از برنامه سازگار است.\n\n")
                        .append("کارگاه: ").append(capacity["workshops"] ?: 0)
                        .append("\nکارمند: ").append(capacity["employees"] ?: 0)
                        .append("\nلیست ماهانه: ").append(capacity["insurance_lists"] ?: 0)
                        .append("\nریزکارکرد: ").append(capacity["insurance_list_items"] ?: 0)
                        .append("\nنسخهٔ پایگاه داده پشتیبان: ").append(meta.dbVersion)
                        .append("\n\nتمام اطلاعات فعلی با این فایل جایگزین می‌شود. " +
                            "از اطلاعات فعلی یک نسخهٔ امن خودکار ذخیره خواهد شد. ادامه می‌دهید؟")
                    AlertDialog.Builder(this)
                        .setTitle("بازیابی اطلاعات")
                        .setMessage(message.toString())
                        .setPositiveButton("بازیابی") { _, _ -> restore(bytes) }
                        .setNegativeButton("انصراف", null)
                        .show()
                }, { error ->
                    AlertDialog.Builder(this)
                        .setTitle("فایل پشتیبان پذیرفته نشد")
                        .setMessage(error.message ?: "فایل قابل بازیابی نیست")
                        .setPositiveButton("بستن", null)
                        .show()
                })
            }
        }.start()
    }

    private fun readBytes(uri: Uri): ByteArray {
        val output = ByteArrayOutputStream()
        contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                require(total <= MAX_BACKUP_BYTES) { "حجم فایل پشتیبان بیش از حد مجاز است." }
                output.write(buffer, 0, read)
            }
        } ?: throw IllegalArgumentException("خواندن فایل انتخاب‌شده ممکن نشد.")
        return output.toByteArray()
    }

    private fun restore(bytes: ByteArray) {
        if (busy) return
        busy = true
        toast("در حال بازیابی اطلاعات…")
        Thread {
            val outcome = runCatching {
                val report = Backup.restore(store.writableDatabase, bytes, MainActivity.Store.VERSION)
                WageRules.load(store.writableDatabase)
                AuditLog.write(
                    store.writableDatabase, "restore", "backup", 0L,
                    "بازیابی کامل از فایل پشتیبان انجام شد"
                )
                report
            }
            runOnUiThread {
                busy = false
                outcome.fold({ report ->
                    val safetyName = "Sura-Before-Restore-${System.currentTimeMillis()}.${Backup.EXTENSION}"
                    val saved = runCatching {
                        DiskSaver.save(this, safetyName, report.safetyCopy)
                    }
                    refresh()
                    AlertDialog.Builder(this)
                        .setTitle("بازیابی انجام شد")
                        .setMessage(
                            "کارگاه: ${report.counts["workshops"] ?: 0}\n" +
                                "کارمند: ${report.counts["employees"] ?: 0}\n" +
                                "لیست ماهانه: ${report.counts["insurance_lists"] ?: 0}\n" +
                                "ریزکارکرد: ${report.counts["insurance_list_items"] ?: 0}\n\n" +
                                "نسخهٔ امن اطلاعات قبلی: " +
                                saved.getOrElse { "ذخیره نشد (${it.message ?: "خطای دسترسی"})" }
                        )
                        .setPositiveButton("بستن", null)
                        .show()
                }, { error ->
                    AlertDialog.Builder(this)
                        .setTitle("بازیابی انجام نشد")
                        .setMessage(error.message ?: "خطای نامشخص")
                        .setPositiveButton("بستن", null)
                        .show()
                })
            }
        }.start()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != STORAGE_PERMISSION) return
        val action = pending
        pending = null
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            action?.invoke()
        } else {
            toast("برای ذخیرهٔ فایل پشتیبان، اجازهٔ ذخیره‌سازی لازم است")
        }
    }
}
