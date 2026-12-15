package ir.saba.insurancedisk

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Minimal .xlsx reader (Office Open XML) with no third-party dependency.
 *
 * Reads the first worksheet, shared strings and inline strings. Column references
 * (A1 style) are expanded so empty cells keep their position. Legacy binary .xls is
 * not supported and is reported as such by the caller.
 */
internal object Xlsx {
    private const val MAX_ENTRY_BYTES = 40 * 1024 * 1024

    fun read(bytes: ByteArray): List<List<String>> = readAll(bytes).firstOrNull().orEmpty()

    /** Reads every worksheet in workbook order by sheet number. */
    fun readAll(bytes: ByteArray): List<List<List<String>>> {
        val entries = unzip(bytes)
        val sheetNames = entries.keys
            .filter { it.matches(Regex("xl/worksheets/sheet[0-9]+\\.xml")) }
            .sortedBy { it.substringAfter("sheet").substringBefore(".").toIntOrNull() ?: Int.MAX_VALUE }
        require(sheetNames.isNotEmpty()) { "برگه‌ای در فایل Excel پیدا نشد؛ فایل معتبر .xlsx انتخاب کنید." }
        val shared = entries["xl/sharedStrings.xml"]?.let { strings(it) } ?: emptyList()
        return sheetNames.map { name -> sheet(entries[name] ?: error(""), shared, name) }
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val result = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = entry.name.removePrefix("/")
                    val buffer = ByteArrayOutputStream()
                    val chunk = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = zip.read(chunk)
                        if (read <= 0) break
                        total += read
                        require(total <= MAX_ENTRY_BYTES) { "حجم محتوای فایل Excel بیش از حد مجاز است." }
                        buffer.write(chunk, 0, read)
                    }
                    result[name] = buffer.toByteArray()
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return result
    }

    private fun document(bytes: ByteArray) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        isExpandEntityReferences = false
    }.newDocumentBuilder().parse(ByteArrayInputStream(bytes))

    private fun children(element: Element, name: String): List<Element> {
        val found = mutableListOf<Element>()
        val nodes = element.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element && (node.localName ?: node.nodeName).substringAfter(':') == name) {
                found.add(node)
            }
        }
        return found
    }

    private fun textContent(element: Element): String {
        val texts = element.getElementsByTagNameNS("*", "t")
        if (texts.length > 0) {
            val builder = StringBuilder()
            for (i in 0 until texts.length) builder.append(texts.item(i).textContent ?: "")
            return builder.toString()
        }
        val docs = element.getElementsByTagNameNS("*", "v")
        return if (docs.length > 0) docs.item(0).textContent ?: "" else ""
    }

    private fun strings(bytes: ByteArray): List<String> {
        val root = document(bytes).documentElement
        return children(root, "si").map { textContent(it) }
    }

    private fun sheet(bytes: ByteArray, shared: List<String>, name: String): List<List<String>> {
        require(bytes.isNotEmpty()) { "برگه $name خالی است." }
        val root = document(bytes).documentElement
        val data = children(root, "sheetData").firstOrNull() ?: root
        val result = mutableListOf<List<String>>()
        children(data, "row").forEach { row ->
            val values = mutableMapOf<Int, String>()
            children(row, "c").forEach { cell ->
                val reference = cell.getAttribute("r")
                val index = column(reference)
                val type = cell.getAttribute("t")
                val value = when (type) {
                    "s" -> shared.getOrNull(
                        cell.getElementsByTagNameNS("*", "v").item(0)?.textContent?.trim()?.toIntOrNull() ?: -1
                    ) ?: ""
                    "inlineStr" -> textContent(cell)
                    else -> raw(cell)
                }
                values[index] = value
            }
            val width = (values.keys.maxOrNull() ?: -1) + 1
            result.add(List(width) { values[it] ?: "" })
        }
        return result
    }

    private fun raw(cell: Element): String {
        val nodes = cell.getElementsByTagNameNS("*", "v")
        if (nodes.length == 0) return ""
        val value = nodes.item(0).textContent?.trim() ?: ""
        if (value.isEmpty()) return ""
        if (!value.matches(Regex("-?[0-9]+([.][0-9]+)?([eE][-+]?[0-9]+)?"))) return value
        return runCatching { BigDecimal(value).stripTrailingZeros().toPlainString() }.getOrDefault(value)
    }

    private fun column(reference: String): Int {
        var index = 0
        for (ch in reference) {
            if (ch in 'A'..'Z') index = index * 26 + (ch - 'A' + 1)
            else if (ch in 'a'..'z') index = index * 26 + (ch - 'a' + 1)
            else break
        }
        return index - 1
    }
}
