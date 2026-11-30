package ir.saba.insurancedisk

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Saves exported files into the shared Downloads folder so they can be uploaded to the SSA portal. */
internal object DiskSaver {
    private const val FOLDER = "Sura"

    fun save(
        context: Context,
        fileName: String,
        bytes: ByteArray,
        mimeType: String = "application/octet-stream"
    ): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("ساخت فایل در پوشه دانلود ممکن نشد")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("نوشتن فایل خروجی ممکن نشد")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "Download/$FOLDER/$fileName"
        }
        @Suppress("DEPRECATION")
        val folder = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            FOLDER
        )
        if (!folder.exists() && !folder.mkdirs()) {
            throw IllegalStateException("ساخت پوشه دانلود ممکن نشد؛ دسترسی ذخیره‌سازی را بررسی کنید")
        }
        val target = File(folder, fileName)
        target.writeBytes(bytes)
        return target.absolutePath
    }
}
