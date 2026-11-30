package ir.saba.insurancedisk

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Minimal .xlsx writer (Office Open XML) with no third-party dependency.
 * Supports several worksheets, inline strings and numeric cells; numbers are
 * written unformatted so the receiving spreadsheet keeps them as numbers.
 */
internal object XlsxWriter {
    data class Sheet(val name: String, val rows: List<List<Cell>>)

    sealed class Cell {
        data class Text(val value: String) : Cell()
        data class Number(val value: Long) : Cell()
        object Empty : Cell()
    }

    private fun escape(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            append(
                when (ch) {
                    '&' -> "&amp;"
                    '<' -> "&lt;"
                    '>' -> "&gt;"
                    '"' -> "&quot;"
                    '\'' -> "&apos;"
                    else -> ch
                }
            )
        }
    }

    private fun column(index: Int): String {
        var value = index + 1
        val letters = StringBuilder()
        while (value > 0) {
            val remainder = (value - 1) % 26
            letters.append(('A'.code + remainder).toChar())
            value = (value - 1) / 26
        }
        return letters.reverse().toString()
    }

    private fun sheetXml(sheet: Sheet): String {
        val body = StringBuilder()
        sheet.rows.forEachIndexed { rowIndex, cells ->
            body.append("<row r=\"").append(rowIndex + 1).append("\">")
            cells.forEachIndexed { cellIndex, cell ->
                val reference = column(cellIndex) + (rowIndex + 1)
                when (cell) {
                    is Cell.Text -> body.append("<c r=\"").append(reference)
                        .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        .append(escape(cell.value)).append("</t></is></c>")
                    is Cell.Number -> body.append("<c r=\"").append(reference)
                        .append("\"><v>").append(cell.value).append("</v></c>")
                    Cell.Empty -> Unit
                }
            }
            body.append("</row>")
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheetData>$body</sheetData></worksheet>"""
    }

    private fun safeName(raw: String, index: Int): String {
        val cleaned = raw.replace(Regex("[\\\\/*?\\[\\]:]"), " ").trim().take(31)
        return cleaned.ifEmpty { "Sheet${index + 1}" }
    }

    fun write(sheets: List<Sheet>): ByteArray {
        require(sheets.isNotEmpty()) { "دست‌کم یک برگه برای خروجی لازم است" }
        val workbookSheets = StringBuilder()
        val workbookRels = StringBuilder()
        sheets.forEachIndexed { index, sheet ->
            val id = index + 1
            workbookSheets.append("<sheet name=\"").append(escape(safeName(sheet.name, index)))
                .append("\" sheetId=\"").append(id)
                .append("\" r:id=\"rId").append(id).append("\"/>")
            workbookRels.append(
                "<Relationship Id=\"rId$id\" " +
                    "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" " +
                    "Target=\"worksheets/sheet$id.xml\"/>"
            )
        }
        val styleId = sheets.size + 1
        workbookRels.append(
            "<Relationship Id=\"rId$styleId\" " +
                "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" " +
                "Target=\"styles.xml\"/>"
        )
        val overrides = StringBuilder()
        sheets.indices.forEach { index ->
            overrides.append(
                "<Override PartName=\"/xl/worksheets/sheet${index + 1}.xml\" " +
                    "ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
            )
        }

        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun entry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>$overrides</Types>"""
            )
            entry(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""
            )
            entry(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>$workbookSheets</sheets></workbook>"""
            )
            entry(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">$workbookRels</Relationships>"""
            )
            entry(
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="1"><fill><patternFill patternType="none"/></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/></cellXfs></styleSheet>"""
            )
            sheets.forEachIndexed { index, sheet ->
                entry("xl/worksheets/sheet${index + 1}.xml", sheetXml(sheet))
            }
        }
        return output.toByteArray()
    }
}
