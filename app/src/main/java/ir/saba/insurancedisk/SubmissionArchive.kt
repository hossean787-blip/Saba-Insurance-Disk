package ir.saba.insurancedisk

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Immutable submission pack: the exact DBF pair, Excel sheet, PDF and a manifest
 * containing SHA-256 hashes are written into app-private storage. Later edits to
 * the monthly list do not change an archived pack, so what was sent can be proven.
 */
internal object SubmissionArchive {
    const val DIRECTORY = "submissions"

    data class Pack(
        val id: Long,
        val listId: Long,
        val createdAt: Long,
        val directory: String,
        val manifestSha256: String,
        val totalSubject: Long,
        val totalInsured: Long,
        val totalEmployer: Long,
        val totalPayable: Long,
        val files: List<String>,
        val workshop: String = "",
        val period: String = ""
    )

    fun root(context: Context): File =
        File(context.filesDir, DIRECTORY).apply { mkdirs() }

    fun create(
        context: Context,
        db: SQLiteDatabase,
        listId: Long,
        includePdf: Boolean = true
    ): Pack {
        val export = TaminDiskExport.build(db, listId).getOrElse {
            throw IllegalArgumentException("ساخت فایل دیسکت برای آرشیو انجام نشد: ${it.message}")
        }
        val excel = ExcelExport.monthlyList(db, listId)
        val pdf = if (!includePdf) ByteArray(0) else ByteArrayOutputStream().also { stream ->
            InsurancePdfWriter.write(InsuranceReportRepository(db).load(listId), stream)
        }.toByteArray()
        val report = TaminDiskExport.inspect(db, listId)
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))
        var folder = File(root(context), "$stamp-list$listId")
        var suffix = 2
        while (folder.exists()) {
            folder = File(root(context), "$stamp-list$listId-${suffix++}")
        }
        require(folder.mkdirs()) { "ساخت پوشه آرشیو ارسال ممکن نشد." }

        val files = linkedMapOf(
            TaminDisk.WORKSHOP_FILE to export.workshopFile,
            TaminDisk.INSURED_FILE to export.insuredFile,
            excel.fileName to excel.bytes
        )
        if (includePdf) files["Sura-List-$listId.pdf"] = pdf
        val fileEntries = JSONArray()
        files.forEach { (name, bytes) ->
            File(folder, name).writeBytes(bytes)
            fileEntries.put(
                JSONObject()
                    .put("name", name)
                    .put("size", bytes.size)
                    .put("sha256", sha256(bytes))
            )
        }
        val manifest = JSONObject().apply {
            put("app", "sura-insurance-disk")
            put("format", 1)
            put("listId", listId)
            put("createdAt", now)
            put("workshop", report.workshop)
            put("workshopCode", report.workshopCode)
            put("period", report.period)
            put("people", report.people)
            put("totalDays", report.totalDays)
            put("totalSubject", report.totalSubject)
            put("totalInsured", report.totalInsured)
            put("totalEmployer", report.totalEmployer)
            put("totalPayable", report.totalPayable)
            put("warnings", JSONArray(report.warnings.map { it.message }))
            put("files", fileEntries)
            put("note", "این بسته پس از ایجاد تغییرناپذیر است و مبنای ارسال همان دوره است.")
        }
        val manifestBytes = manifest.toString(2).toByteArray(Charsets.UTF_8)
        File(folder, "manifest.json").writeBytes(manifestBytes)
        val manifestHash = sha256(manifestBytes)

        val id = db.insertOrThrow(
            "submissions",
            null,
            ContentValues().apply {
                put("list_id", listId)
                put("created_at", now)
                put("directory", folder.absolutePath)
                put("manifest_sha256", manifestHash)
                put("total_subject", report.totalSubject)
                put("total_insured", report.totalInsured)
                put("total_employer", report.totalEmployer)
                put("total_payable", report.totalPayable)
                put("files", files.keys.joinToString("|"))
            }
        )
        db.update(
            "insurance_lists",
            ContentValues().apply { put("submitted_at", now) },
            "id=?",
            arrayOf(listId.toString())
        )
        AuditLog.write(
            db, "submit", "submissions", id,
            "بسته ارسال ${report.period} برای ${report.workshop} با ${report.people} نفر ثبت شد؛ " +
                "SHA-256: ${manifestHash.take(16)}…"
        )
        return Pack(
            id, listId, now, folder.absolutePath, manifestHash,
            report.totalSubject, report.totalInsured, report.totalEmployer,
            report.totalPayable, files.keys.toList(), report.workshop, report.period
        )
    }

    fun list(db: SQLiteDatabase, listId: Long? = null): List<Pack> {
        if (!Migrations.tableExists(db, "submissions")) return emptyList()
        val result = mutableListOf<Pack>()
        val sql = StringBuilder(
            """SELECT s.id,s.list_id,s.created_at,s.directory,s.manifest_sha256,
                      s.total_subject,s.total_insured,s.total_employer,s.total_payable,s.files,
                      w.name,l.year,l.month
               FROM submissions s
               LEFT JOIN insurance_lists l ON l.id=s.list_id
               LEFT JOIN workshops w ON w.id=l.workshop_id"""
        )
        val args = if (listId != null) arrayOf(listId.toString()) else null
        if (listId != null) sql.append(" WHERE s.list_id=?")
        sql.append(" ORDER BY s.created_at DESC,s.id DESC")
        db.rawQuery(sql.toString(), args).use { c ->
            while (c.moveToNext()) {
                val year = c.getInt(11)
                val month = c.getInt(12)
                result.add(
                    Pack(
                        c.getLong(0), c.getLong(1), c.getLong(2),
                        c.getString(3) ?: "", c.getString(4) ?: "",
                        c.getLong(5), c.getLong(6), c.getLong(7), c.getLong(8),
                        (c.getString(9) ?: "").split('|').filter { it.isNotBlank() },
                        c.getString(10) ?: "",
                        if (year > 0) "$year/${month.toString().padStart(2, '0')}" else ""
                    )
                )
            }
        }
        return result
    }

    /** Copies an archived pack to Download/Sura with a unique timestamp prefix. */
    fun exportToDownloads(context: Context, pack: Pack): List<String> {
        val folder = File(pack.directory)
        require(folder.isDirectory) { "پوشه آرشیو پیدا نشد." }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
            .format(Date(pack.createdAt))
        val saved = mutableListOf<String>()
        folder.listFiles()?.sortedBy { it.name }?.forEach { file ->
            if (file.isFile) {
                saved.add(
                    DiskSaver.save(
                        context,
                        "Sura-Submission-$stamp-${file.name}",
                        file.readBytes(),
                        when (file.extension.lowercase(Locale.US)) {
                            "pdf" -> "application/pdf"
                            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                            else -> "application/octet-stream"
                        }
                    )
                )
            }
        }
        return saved
    }

    fun verify(pack: Pack): List<String> {
        val folder = File(pack.directory)
        if (!folder.isDirectory) return listOf("پوشه آرشیو پیدا نشد.")
        val manifestFile = File(folder, "manifest.json")
        if (!manifestFile.isFile) return listOf("فایل manifest.json پیدا نشد.")
        val manifestBytes = manifestFile.readBytes()
        if (sha256(manifestBytes) != pack.manifestSha256) {
            return listOf("هش manifest با مقدار ثبت‌شده یکسان نیست؛ آرشیو تغییر کرده است.")
        }
        val problems = mutableListOf<String>()
        runCatching {
            val json = JSONObject(manifestBytes.toString(Charsets.UTF_8))
            val files = json.getJSONArray("files")
            for (index in 0 until files.length()) {
                val entry = files.getJSONObject(index)
                val file = File(folder, entry.getString("name"))
                if (!file.isFile) {
                    problems.add("فایل ${entry.getString("name")} موجود نیست.")
                } else if (sha256(file.readBytes()) != entry.getString("sha256")) {
                    problems.add("هش فایل ${entry.getString("name")} تغییر کرده است.")
                }
            }
        }.onFailure { problems.add("خواندن manifest ممکن نشد: ${it.message}") }
        return problems
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
