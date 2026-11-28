package ir.saba.insurancedisk

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal object UpdateManager {
    private const val RELEASE_API = "https://api.github.com/repos/hossean787-blip/Saba-Insurance-Disk/releases/latest"
    private const val APK_NAME = "Saba-Insurance-Disk-release.apk"
    private const val MAX_APK_BYTES = 100L * 1024L * 1024L

    private data class Release(val version: String, val downloadUrl: String, val digest: String?)

    fun checkAndInstall(activity: Activity) {
        val progress = AlertDialog.Builder(activity)
            .setTitle("بررسی بروزرسانی")
            .setMessage("در حال بررسی نسخه رسمی سورا…")
            .setCancelable(false)
            .create()
        progress.show()

        Thread {
            try {
                val release = fetchLatestRelease()
                val current = currentVersionCode(activity)
                val apk = File(activity.cacheDir, "sura-update-check.apk")
                activity.runOnUiThread { progress.dismiss() }
                downloadAndInspect(activity, release, current, apk)
            } catch (e: Exception) {
                activity.runOnUiThread {
                    progress.dismiss()
                    AlertDialog.Builder(activity)
                        .setTitle("بررسی بروزرسانی ناموفق بود")
                        .setMessage(e.message ?: "ارتباط با سرور بروزرسانی برقرار نشد.")
                        .setPositiveButton("باشه", null).show()
                }
            }
        }.start()
    }

    private fun fetchLatestRelease(): Release {
        val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Saba-Insurance-Disk-Android-Updater")
        }
        try {
            val responseCode = connection.responseCode
            if (responseCode == 404)
                throw IllegalStateException("هنوز نسخه پایدار در کانال رسمی بروزرسانی منتشر نشده است.")
            if (responseCode !in 200..299)
                throw IllegalStateException("سرور نسخه‌ها پاسخ مناسب نداد ($responseCode).")
            val json = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            if (json.optBoolean("draft") || json.optBoolean("prerelease"))
                throw IllegalStateException("نسخه پایدار منتشرشده‌ای پیدا نشد.")
            val assets = json.optJSONArray("assets")
                ?: throw IllegalStateException("فایل نصب در انتشار رسمی وجود ندارد.")
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                if (asset.optString("name") == APK_NAME) {
                    val url = asset.optString("browser_download_url")
                    if (!url.startsWith("https://github.com/"))
                        throw IllegalStateException("نشانی دانلود نسخه معتبر نیست.")
                    val digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }
                    return Release(json.optString("tag_name", "نسخه جدید"), url, digest)
                }
            }
            throw IllegalStateException("فایل $APK_NAME هنوز در آخرین انتشار رسمی قرار نگرفته است.")
        } finally {
            connection.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun currentVersionCode(context: Context): Long {
        val info = if (Build.VERSION.SDK_INT >= 33)
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        else context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }

    @Suppress("DEPRECATION")
    private fun archiveVersionCode(activity: Activity, file: File): Long {
        val info = if (Build.VERSION.SDK_INT >= 33)
            activity.packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0))
        else activity.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        if (info == null || info.packageName != activity.packageName)
            throw IllegalStateException("فایل دریافت‌شده متعلق به برنامه سورا نیست.")
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }

    private fun downloadAndInspect(activity: Activity, release: Release, installedCode: Long, file: File) {
        val connection = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Saba-Insurance-Disk-Android-Updater")
        }
        try {
            if (connection.responseCode !in 200..299)
                throw IllegalStateException("دانلود نسخه جدید ناموفق بود.")
            if (connection.contentLengthLong > MAX_APK_BYTES)
                throw IllegalStateException("حجم فایل بروزرسانی غیرعادی است.")
            val digest = MessageDigest.getInstance("SHA-256")
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_APK_BYTES) throw IllegalStateException("حجم فایل از حد مجاز بیشتر است.")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            val actualDigest = digest.digest().joinToString("") { "%02x".format(it) }
            release.digest?.let {
                if (!actualDigest.equals(it.removePrefix("sha256:"), ignoreCase = true))
                    throw IllegalStateException("اعتبارسنجی فایل بروزرسانی انجام نشد؛ نصب متوقف شد.")
            }

            val newCode = archiveVersionCode(activity, file)
            if (newCode <= installedCode) {
                file.delete()
                activity.runOnUiThread {
                    AlertDialog.Builder(activity)
                        .setTitle("سورا به‌روز است")
                        .setMessage("نسخه نصب‌شده شما جدیدترین نسخه منتشرشده است.")
                        .setPositiveButton("باشه", null).show()
                }
                return
            }
            activity.runOnUiThread {
                AlertDialog.Builder(activity)
                    .setTitle("نسخه جدید سورا آماده است")
                    .setMessage("نسخه: ${release.version}\n\nفایل معتبر است. برای نصب، ادامه دهید. اطلاعات ذخیره‌شده برنامه حفظ می‌شود.")
                    .setPositiveButton("دانلود و نصب") { _, _ ->
                        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
                            AlertDialog.Builder(activity)
                                .setTitle("اجازه نصب بروزرسانی")
                                .setMessage("برای نصب نسخه جدید، اجازه «نصب برنامه‌های ناشناس» را برای سورا فعال کنید؛ سپس دوباره بروزرسانی را بررسی کنید.")
                                .setPositiveButton("رفتن به تنظیمات") { _, _ ->
                                    file.delete()
                                    activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:${activity.packageName}")))
                                }
                                .setNegativeButton("انصراف", null)
                                .show()
                        } else {
                            Thread {
                                try {
                                    installApk(activity, file)
                                } catch (e: Exception) {
                                    file.delete()
                                    activity.runOnUiThread {
                                        AlertDialog.Builder(activity)
                                            .setTitle("نصب بروزرسانی انجام نشد")
                                            .setMessage(e.message ?: "خطای نصب رخ داد.")
                                            .setPositiveButton("باشه", null).show()
                                    }
                                }
                            }.start()
                        }
                    }
                    .setNegativeButton("بعداً") { _, _ -> file.delete() }
                    .show()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun installApk(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("sura-update.apk", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val callback = Intent(context, UpdateInstallReceiver::class.java)
                .setAction("ir.saba.insurancedisk.UPDATE_STATUS")
            val pending = PendingIntent.getBroadcast(
                context, sessionId, callback,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            session.commit(pending.intentSender)
        }
        apk.delete()
    }
}

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmation = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
                confirmation?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
            }
            PackageInstaller.STATUS_SUCCESS ->
                Toast.makeText(context, "بروزرسانی سورا با موفقیت نصب شد.", Toast.LENGTH_LONG).show()
            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?: "نصب بروزرسانی ناموفق بود."
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }
}
