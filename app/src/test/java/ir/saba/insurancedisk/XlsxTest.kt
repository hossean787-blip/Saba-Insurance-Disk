package ir.saba.insurancedisk

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class XlsxTest {
    private fun workbook(sheet: String, shared: String? = null): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                   <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"/>"""
            )
            if (shared != null) put("xl/sharedStrings.xml", shared)
            put("xl/worksheets/sheet1.xml", sheet)
        }
        return out.toByteArray()
    }

    @Test fun readsSharedInlineAndNumericCells() {
        val shared = """<?xml version="1.0" encoding="UTF-8"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="3" uniqueCount="3">
              <si><t>کد ملی</t></si>
              <si><t>0499370899</t></si>
              <si><t>زهرا</t></si>
            </sst>"""
        val sheet = """<?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
              <row r="1">
                <c r="A1" t="s"><v>0</v></c>
                <c r="B1" t="inlineStr"><is><t>روزهای کارکرد</t></is></c>
                <c r="C1"><v>1.662555E8</v></c>
              </row>
              <row r="2">
                <c r="A2" t="s"><v>1</v></c>
                <c r="C2"><v>5541850</v></c>
              </row>
            </sheetData></worksheet>"""
        val rows = Xlsx.read(workbook(sheet, shared))
        assertEquals(2, rows.size)
        assertEquals(listOf("کد ملی", "روزهای کارکرد", "166255500"), rows[0])
        assertEquals(listOf("0499370899", "", "5541850"), rows[1])
    }

    @Test fun rejectsFilesWithoutWorksheet() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("docProps/app.xml"))
            zip.write("<Properties/>".toByteArray())
            zip.closeEntry()
        }
        assertThrows(IllegalArgumentException::class.java) { Xlsx.read(out.toByteArray()) }
    }

    @Test fun rejectsNonZipBytes() {
        assertThrows(Exception::class.java) { Xlsx.read("not an excel file".toByteArray()) }
    }
}
