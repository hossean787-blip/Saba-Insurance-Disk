package ir.saba.insurancedisk

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Completes a full file-level copy of the SQLite database *before* the first write
 * that can trigger a schema migration.
 *
 * A copy is made next to the app's private files (not Download) so no storage
 * permission is needed. The main `.db` file and its WAL/journal side files are copied
 * together; the copy is then opened read-only and checked with `PRAGMA integrity_check`
 * and the expected row counts before the migration is allowed to start. A sidecar JSON
 * report records the source version, target version and counts.
 *
 * Backup files are never deleted automatically: a migration must always be recoverable.
 */
internal object MigrationBackup {
    const val DIRECTORY = "migration-backups"

    data class Result(
        val path: String,
        val fromVersion: Int,
        val targetVersion: Int,
        val counts: Map<String, Int>,
        val reportPath: String
    )

    fun backupDirectory(context: Context): File =
        File(context.filesDir, DIRECTORY)

    /**
     * Returns null for a fresh install or when the database is already current.
     * Throws [Migrations.MigrationException] when the copy cannot be created or does
     * not pass validation, so the caller never migrates without a usable backup.
     */
    @Synchronized
    fun prepareIfNeeded(
        context: Context,
        databaseName: String,
        targetVersion: Int,
        now: Long = System.currentTimeMillis()
    ): Result? {
        val source = context.getDatabasePath(databaseName)
        if (!source.exists() || source.length() == 0L) return null
        val fromVersion = readVersion(source)
        if (fromVersion <= 0 || fromVersion >= targetVersion) return null

        val directory = backupDirectory(context)
        if (!directory.exists() && !directory.mkdirs()) {
            throw Migrations.MigrationException(
                "ساخت پوشهٔ پشتیبان پیش از مهاجرت ممکن نشد: ${directory.path}"
            )
        }

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date(now))
        val baseName = "$databaseName-v$fromVersion-to-v$targetVersion-$stamp"
        val target = uniqueFile(directory, "$baseName.db")
        val temporary = File(directory, target.name + ".tmp")

        try {
            copyDatabase(source, temporary)
            val counts = readDatabase(temporary, fromVersion)
            if (!temporary.renameTo(target)) {
                throw IllegalStateException("تغییر نام فایل پشتیبان انجام نشد.")
            }
            moveSideFiles(temporary, target)
            val report = File(directory, target.nameWithoutExtension + ".json")
            report.writeText(
                JSONObject().apply {
                    put("app", "sura-insurance-disk")
                    put("kind", "pre-migration")
                    put("createdAt", now)
                    put("fromVersion", fromVersion)
                    put("targetVersion", targetVersion)
                    put("database", target.name)
                    put("integrityCheck", "ok")
                    put("counts", JSONObject().apply {
                        counts.forEach { (table, value) -> put(table, value) }
                    })
                }.toString(),
                Charsets.UTF_8
            )
            return Result(target.path, fromVersion, targetVersion, counts, report.path)
        } catch (error: Migrations.MigrationException) {
            temporary.delete()
            throw error
        } catch (error: Exception) {
            temporary.delete()
            throw Migrations.MigrationException(
                "پشتیبان‌گیری کامل پیش از مهاجرت انجام نشد؛ برای حفظ اطلاعات، " +
                    "هیچ تغییری در پایگاه داده اعمال نشد.\nعلت: " +
                    (error.message ?: error.javaClass.simpleName),
                error
            )
        }
    }

    private fun uniqueFile(directory: File, name: String): File {
        var candidate = File(directory, name)
        var suffix = 1
        val stem = candidate.nameWithoutExtension
        while (candidate.exists()) {
            candidate = File(directory, "$stem-$suffix.db")
            suffix++
        }
        return candidate
    }

    private fun copyDatabase(source: File, target: File) {
        source.copyTo(target, overwrite = true)
        // A WAL-mode database can hold committed rows in -wal. Copy every side file
        // with the same base name so the copy is complete on its own.
        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            val side = File(source.path + suffix)
            if (side.exists()) side.copyTo(File(target.path + suffix), overwrite = true)
        }
    }

    private fun moveSideFiles(from: File, to: File) {
        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            val side = File(from.path + suffix)
            if (side.exists() && !side.renameTo(File(to.path + suffix))) {
                throw IllegalStateException("انتقال فایل جانبی پشتیبان انجام نشد: $suffix")
            }
        }
    }

    private fun readVersion(file: File): Int = try {
        SQLiteDatabase.openDatabase(
            file.path, null, SQLiteDatabase.OPEN_READONLY
        ).use { it.version }
    } catch (error: Exception) {
        throw Migrations.MigrationException(
            "نسخهٔ پایگاه دادهٔ فعلی خوانده نشد؛ مهاجرت بدون پشتیبان انجام نمی‌شود.\n" +
                "علت: ${error.message ?: error.javaClass.simpleName}",
            error
        )
    }

    /** Opens the copy read-only, verifies it and returns its row counts. */
    private fun readDatabase(file: File, expectedVersion: Int): Map<String, Int> {
        val database = SQLiteDatabase.openDatabase(
            file.path, null, SQLiteDatabase.OPEN_READONLY
        )
        try {
            val integrity = database.rawQuery("PRAGMA integrity_check", null).use {
                if (it.moveToFirst()) it.getString(0) else "unknown"
            }
            if (integrity != "ok") {
                throw IllegalStateException("بررسی یکپارچگی پشتیبان ناموفق بود: $integrity")
            }
            if (database.version != expectedVersion) {
                throw IllegalStateException(
                    "نسخهٔ فایل پشتیبان (${database.version}) با نسخهٔ مبدأ ($expectedVersion) یکی نیست."
                )
            }
            return Migrations.DATA_TABLES.associateWith { table ->
                if (!Migrations.tableExists(database, table)) 0
                else database.rawQuery("SELECT COUNT(*) FROM $table", null).use {
                    if (it.moveToFirst()) it.getInt(0) else 0
                }
            }
        } finally {
            database.close()
        }
    }
}
