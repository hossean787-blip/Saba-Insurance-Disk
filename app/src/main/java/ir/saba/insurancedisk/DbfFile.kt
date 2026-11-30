package ir.saba.insurancedisk

import java.nio.charset.Charset
import java.time.LocalDate

/**
 * dBASE III (.dbf) binary writer/reader with no Android dependency.
 *
 * Field names, types and widths are supplied by the caller, so the layout of the
 * official Social Security disk files lives in [TaminDisk] and not in this file.
 * All money values are written as plain ASCII digits (no separators).
 */
internal class DbfField(
    val name: String,
    val type: Char,
    val length: Int,
    val decimals: Int = 0
) {
    init {
        require(name.matches(Regex("[A-Z0-9_]{1,10}"))) {
            "نام فیلد DBF نامعتبر است: $name"
        }
        require(type == 'C' || type == 'N') { "نوع فیلد DBF پشتیبانی نمی‌شود: $type" }
        require(length in 1..254) { "طول فیلد DBF نامعتبر است: $name($length)" }
        require(decimals in 0 until length) { "تعداد اعشار فیلد DBF نامعتبر است: $name" }
    }
}

internal class DbfTable(val fields: List<DbfField>, val records: List<List<String>>) {
    val recordLength: Int get() = 1 + fields.sumOf { it.length }
}

internal object Dbf {
    /** LDID 0x7E is Arabic (windows-1256), the code page used by the SSA disk files. */
    const val LANGUAGE_DRIVER_1256 = 0x7E

    val arabic1256: Charset = runCatching { Charset.forName("windows-1256") }
        .recoverCatching { Charset.forName("cp1256") }
        .getOrElse { Charsets.ISO_8859_1 }

    private fun le16(value: Int) = byteArrayOf(
        (value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte()
    )

    private fun le32(value: Int) = byteArrayOf(
        (value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(), ((value shr 24) and 0xFF).toByte()
    )

    fun encode(
        table: DbfTable,
        charset: Charset = arabic1256,
        languageDriver: Int = LANGUAGE_DRIVER_1256,
        updated: LocalDate = LocalDate.now()
    ): ByteArray {
        require(table.fields.isNotEmpty()) { "فایل DBF بدون فیلد قابل ساخت نیست" }
        require(table.records.size <= 999_999_999) { "تعداد رکورد برای فایل DBF بیش از حد مجاز است" }
        val headerLength = 32 + 32 * table.fields.size + 1
        val recordLength = table.recordLength
        require(recordLength in 2..65_535) { "طول رکورد DBF نامعتبر است" }
        val total = headerLength + recordLength * table.records.size + 1
        val out = ByteArray(total)

        out[0] = 0x03
        out[1] = (updated.year - 1900).toByte()
        out[2] = updated.monthValue.toByte()
        out[3] = updated.dayOfMonth.toByte()
        le32(table.records.size).copyInto(out, 4)
        le16(headerLength).copyInto(out, 8)
        le16(recordLength).copyInto(out, 10)
        out[29] = languageDriver.toByte()

        var p = 32
        for (field in table.fields) {
            val nameBytes = field.name.toByteArray(Charsets.US_ASCII)
            nameBytes.copyInto(out, p)
            out[p + 11] = field.type.code.toByte()
            out[p + 16] = field.length.toByte()
            out[p + 17] = field.decimals.toByte()
            p += 32
        }
        out[p] = 0x0D
        p = headerLength

        table.records.forEachIndexed { index, values ->
            require(values.size == table.fields.size) {
                "ردیف ${index + 1}: تعداد مقادیر با تعداد فیلدها یکسان نیست"
            }
            out[p] = ' '.code.toByte()
            var offset = p + 1
            table.fields.forEachIndexed { fieldIndex, field ->
                val raw = values[fieldIndex]
                val text = if (field.type == 'C') raw else raw.trim()
                val cells = if (field.type == 'C') charCells(text, field, index, charset)
                else numberCells(text, field, index)
                cells.copyInto(out, offset)
                offset += field.length
            }
            p += recordLength
        }
        out[total - 1] = 0x1A
        return out
    }

    private fun charCells(
        text: String,
        field: DbfField,
        row: Int,
        charset: Charset
    ): ByteArray {
        val encoded = text.toByteArray(charset)
        require(encoded.size <= field.length && String(encoded, charset) == text) {
            "ردیف ${row + 1}: مقدار فیلد ${field.name} در ${field.length} نویسه جا نمی‌شود یا نویسه پشتیبانی‌نشده دارد"
        }
        val cells = ByteArray(field.length) { ' '.code.toByte() }
        encoded.copyInto(cells)
        return cells
    }

    private fun numberCells(text: String, field: DbfField, row: Int): ByteArray {
        val value = text.ifEmpty { "0" }
        require(value.matches(Regex("-?[0-9]+(\\.[0-9]+)?"))) {
            "ردیف ${row + 1}: مقدار عددی فیلد ${field.name} نامعتبر است: $value"
        }
        require(value.length <= field.length) {
            "ردیف ${row + 1}: مقدار ${field.name} ($value) از طول ${field.length} بیشتر است"
        }
        val cells = ByteArray(field.length) { ' '.code.toByte() }
        value.toByteArray(Charsets.US_ASCII).copyInto(cells, field.length - value.length)
        return cells
    }

    fun decode(bytes: ByteArray, charset: Charset = arabic1256): DbfTable {
        require(bytes.size >= 33 && bytes[0].toInt() == 0x03) { "فایل DBF معتبر نیست" }
        val count = (bytes[4].toInt() and 0xFF) or ((bytes[5].toInt() and 0xFF) shl 8) or
            ((bytes[6].toInt() and 0xFF) shl 16) or ((bytes[7].toInt() and 0xFF) shl 24)
        val headerLength = (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8)
        val recordLength = (bytes[10].toInt() and 0xFF) or ((bytes[11].toInt() and 0xFF) shl 8)
        require(headerLength in 65..bytes.size && recordLength >= 2) { "سرآیند DBF معتبر نیست" }
        val fields = mutableListOf<DbfField>()
        var p = 32
        while (p + 32 <= headerLength && (bytes[p].toInt() and 0xFF) != 0x0D) {
            val name = String(bytes, p, 11, Charsets.US_ASCII).trim { it == '\u0000' || it == ' ' }
            val type = (bytes[p + 11].toInt() and 0xFF).toChar()
            val length = bytes[p + 16].toInt() and 0xFF
            val decimals = bytes[p + 17].toInt() and 0xFF
            fields.add(DbfField(name, type, length, decimals))
            p += 32
        }
        require(fields.isNotEmpty()) { "فیلدی در فایل DBF یافت نشد" }
        val records = mutableListOf<List<String>>()
        for (index in 0 until count) {
            val start = headerLength + index * recordLength
            if (start + recordLength > bytes.size) break
            if ((bytes[start].toInt() and 0xFF) == '*'.code) continue
            var offset = start + 1
            val values = fields.map { field ->
                val text = String(bytes, offset, field.length, charset)
                offset += field.length
                if (field.type == 'C') text.trimEnd() else text.trim()
            }
            records.add(values)
        }
        return DbfTable(fields, records)
    }
}
