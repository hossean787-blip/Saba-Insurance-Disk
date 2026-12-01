package ir.saba.insurancedisk

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Daily encrypted backup kept inside the app's private files directory. It uses
 * AlarmManager (no extra dependency) and is restored after reboot. The last 14
 * automatic copies are kept; none is deleted silently before that limit.
 */
internal object ScheduledBackup {
    private const val PREFS = "sura_auto_backup"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST_PATH = "last_path"
    private const val KEY_LAST_TIME = "last_time"
    private const val KEY_LAST_ERROR = "last_error"
    private const val FOLDER = "auto-backups"
    private const val KEEP = 14
    private const val REQUEST = 1907

    fun isEnabled(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun lastPath(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_PATH, null)

    fun lastError(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_ERROR, null)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) schedule(context) else cancel(context)
    }

    fun schedule(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = pending(context, PendingIntent.FLAG_UPDATE_CURRENT)
        val first = System.currentTimeMillis() + 10 * 60 * 1000L
        alarm.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            first,
            AlarmManager.INTERVAL_DAY,
            pending
        )
    }

    fun cancel(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.cancel(pending(context, PendingIntent.FLAG_UPDATE_CURRENT))
    }

    private fun pending(context: Context, flags: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST,
            Intent(context, BackupAlarmReceiver::class.java)
                .setAction("ir.saba.insurancedisk.AUTO_BACKUP"),
            flags or PendingIntent.FLAG_IMMUTABLE
        )

    fun runNow(context: Context): File {
        val store = MainActivity.Store(context.applicationContext)
        try {
            val db = store.writableDatabase
            val snapshot = Backup.create(db, MainActivity.Store.VERSION)
            val encrypted = BackupCrypto.encrypt(snapshot.bytes)
            val folder = File(context.filesDir, FOLDER).apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(Date())
            val file = File(folder, "Sura-Auto-$stamp.${Backup.EXTENSION}.enc")
            file.writeBytes(encrypted)
            AuditLog.write(db, "create", "backup", 0L, "پشتیبان خودکار رمزنگاری‌شده ساخته شد")
            prune(folder)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_LAST_PATH, file.absolutePath)
                .putLong(KEY_LAST_TIME, System.currentTimeMillis())
                .remove(KEY_LAST_ERROR)
                .apply()
            return file
        } finally {
            store.close()
        }
    }

    private fun prune(folder: File) {
        val files = folder.listFiles { file ->
            file.isFile && file.name.startsWith("Sura-Auto-")
        }?.sortedByDescending { it.lastModified() } ?: return
        files.drop(KEEP).forEach { it.delete() }
    }

    fun recordError(context: Context, error: Throwable) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_ERROR, error.message ?: error.javaClass.simpleName)
            .apply()
    }
}

class BackupAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!ScheduledBackup.isEnabled(context)) return
        val result = goAsync()
        Thread {
            try {
                ScheduledBackup.runNow(context)
            } catch (error: Exception) {
                ScheduledBackup.recordError(context, error)
            } finally {
                result.finish()
            }
        }.start()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED &&
            ScheduledBackup.isEnabled(context)
        ) {
            ScheduledBackup.schedule(context)
        }
    }
}
