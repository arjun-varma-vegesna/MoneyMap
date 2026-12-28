// Excel (.xlsx) statements as a table: an .xlsx is a zip of XML parts, so its first sheet's cells are read with Java's
// own zip and bounded streaming XML parsing, with no spreadsheet library. Pure.
package com.jlees.mibudget.statements

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

object Xlsx {
    private val sheetRegex = Regex("""xl/worksheets/sheet(\d+)\.xml""")
    private val sheetNameRegex = Regex("""<(?:\w+:)?sheet\b[^>]*\bname=["']([^"']+)["'][^>]*/>""")

    /** Reads ALL sheets in an .xlsx workbook as (sheetName, rows) pairs in workbook order. */
    fun allSheets(bytes: ByteArray): List<Pair<String, List<List<String>>>> {
        val parts = HashMap<String, String>()
        val sheets = sortedMapOf<Int, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var total = 0L
            var entries = 0
            while (true) {
                val e = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) error("That file has too many entries to read")
                val name = e.name
                val sheetNum = sheetRegex.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()
                val want = name == "xl/sharedStrings.xml" || name == "xl/workbook.xml" || sheetNum != null
                if (want) {
                    val out = ByteArrayOutputStream()
                    total += com.jlees.mibudget.data.copyCapped(zip, out, MAX_UNPACKED - total, "That file is too big to read")
                    parts[name] = out.toString(Charsets.UTF_8.name())
                    if (sheetNum != null) sheets[sheetNum] = name
                }
            }
        }
        val wbXml = parts["xl/workbook.xml"].orEmpty()
        val use1904 = date1904Regex.containsMatchIn(wbXml)
        val sheetNames = sheetNameRegex.findAll(wbXml).map { unescapeXml(it.groupValues[1]) }.toList()
        val shared = parts["xl/sharedStrings.xml"]?.let { xml ->
            siRegex.findAll(xml).map { si ->
                val body = rPhRegex.replace(si.groupValues[1], "")
                textTagRegex.findAll(body).joinToString("") { unescapeXml(it.groupValues[1]) }
            }.toList()
        }.orEmpty()
        return sheets.entries.mapIndexed { idx, (_, partName) ->
            val xml = parts[partName].orEmpty()
            val label = sheetNames.getOrNull(idx) ?: "Sheet${idx + 1}"
            label to parseSheetRows(xml, shared, use1904)
        }
    }

    private fun parseSheetRows(sheet: String, shared: List<String>, use1904: Boolean): List<List<String>> {
        val rows = ArrayList<List<String>>()
        for (row in rowRegex.findAll(sheet)) {
            if (rows.size >= MAX_ROWS) break
            val cells = sortedMapOf<Int, String>()
            var nextCol = 0
            for (c in cellRegex.findAll(row.groupValues[1])) {
                val attrs = c.groupValues[1]
                val inner = c.groupValues[2]
                val ref = refAttrRegex.find(attrs)?.groupValues?.get(1)
                val col = if (ref != null) column(ref) else nextCol
                if (col !in 0 until MAX_COLS) continue
                nextCol = col + 1
                val type = typeAttrRegex.find(attrs)?.groupValues?.get(1)
                val v = valTagRegex.find(inner)?.groupValues?.get(1)
                var text = when (type) {
                    "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) }
                    "inlineStr" -> textTagRegex.findAll(inner).joinToString("") { unescapeXml(it.groupValues[1]) }
                    else -> v?.let(::unescapeXml)
                }.orEmpty()
                if (use1904 && (type == null || type == "n")) {
                    text.toLongOrNull()?.takeIf { it in 28_538L..78_538L }?.let { text = (it + 1462L).toString() }
                }
                cells[col] = text
            }
            val width = (cells.keys.maxOrNull() ?: -1) + 1
            if (width > 0) {
                val list = List(width) { cells[it].orEmpty() }
                if (list.any { it.isNotBlank() }) rows += list
            }
        }
        return rows
    }
    private val siRegex = Regex("""(?s)<(?:\w+:)?si(?:\s[^>]*)?>(.*?)</(?:\w+:)?si>""")
    private val rPhRegex = Regex("""(?s)<(?:\w+:)?rPh(?:\s[^>]*)?>.*?</(?:\w+:)?rPh>""")
    private val textTagRegex = Regex("""(?s)<(?:\w+:)?t(?:\s[^>]*)?>(.*?)</(?:\w+:)?t>""")
    private val rowRegex = Regex("""(?s)<(?:\w+:)?row(?:\s[^>]*)?>(.*?)</(?:\w+:)?row>""")
    private val cellRegex = Regex("""(?s)<(?:\w+:)?c(?:\s([^>]*?))?(?:/>|>(.*?)</(?:\w+:)?c>)""")
    private val refAttrRegex = Regex("""\br=["']([A-Z]{1,3})\d+["']""")
    private val typeAttrRegex = Regex("""\bt=["']([^"']+)["']""")
    private val valTagRegex = Regex("""(?s)<(?:\w+:)?v(?:\s[^>]*)?>(.*?)</(?:\w+:)?v>""")
    private val date1904Regex = Regex("""\bdate1904=["'](1|true)["']""", RegexOption.IGNORE_CASE)
    private val xmlEntityRegex = Regex("""&(#x[0-9a-fA-F]+|#\d+|lt|gt|quot|apos|amp);""")

    /** The first sheet as rows of cell texts (numbers as written; dates as Excel's day numbers, which StatementDates reads). */
    fun table(bytes: ByteArray): List<List<String>> {
        val parts = HashMap<String, String>()
        var firstSheetName: String? = null
        var firstSheetNum = Int.MAX_VALUE
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var total = 0L
            var entries = 0
            while (true) {
                val e = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) error("That statement has too many entries to read")
                val name = e.name
                val sheetMatch = sheetRegex.matchEntire(name)
                val sheetNum = sheetMatch?.groupValues?.get(1)?.toIntOrNull()
                val want = name == "xl/sharedStrings.xml" || name == "xl/workbook.xml" ||
                    (sheetNum != null && sheetNum < firstSheetNum)
                if (want) {
                    // stopped at the limit as it's read: a small file can unpack to gigabytes (a zip bomb)
                    val out = ByteArrayOutputStream()
                    total += com.jlees.mibudget.data.copyCapped(zip, out, MAX_UNPACKED - total, "That statement is too big to read")
                    if (sheetNum != null) {
                        firstSheetName?.let { parts.remove(it) }
                        firstSheetName = name
                        firstSheetNum = sheetNum
                    }
                    parts[name] = out.toString(Charsets.UTF_8.name())
                }
            }
        }
        val use1904 = parts["xl/workbook.xml"]?.let { date1904Regex.containsMatchIn(it) } == true
        val shared = parts["xl/sharedStrings.xml"]?.let { xml ->
            siRegex.findAll(xml).map { si ->
                val body = rPhRegex.replace(si.groupValues[1], "")
                textTagRegex.findAll(body).joinToString("") { unescapeXml(it.groupValues[1]) }
            }.toList()
        }.orEmpty()
        val sheet = firstSheetName?.let { parts[it] } ?: return emptyList()
        val rows = ArrayList<List<String>>()
        for (row in rowRegex.findAll(sheet)) {
            if (rows.size >= MAX_ROWS) break
            val cells = sortedMapOf<Int, String>()
            var nextCol = 0
            for (c in cellRegex.findAll(row.groupValues[1])) {
                val attrs = c.groupValues[1]
                val inner = c.groupValues[2]
                val ref = refAttrRegex.find(attrs)?.groupValues?.get(1)
                val col = if (ref != null) column(ref) else nextCol
                if (col !in 0 until MAX_COLS) continue
                nextCol = col + 1
                val type = typeAttrRegex.find(attrs)?.groupValues?.get(1)
                val v = valTagRegex.find(inner)?.groupValues?.get(1)
                var text = when (type) {
                    "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) }
                    "inlineStr" -> textTagRegex.findAll(inner).joinToString("") { unescapeXml(it.groupValues[1]) }
                    else -> v?.let(::unescapeXml)
                }.orEmpty()
                // Shift Mac 1904-epoch Excel serial dates to the standard 1900 epoch (+1462 days) so StatementDates reads them cleanly.
                if (use1904 && (type == null || type == "n")) {
                    text.toLongOrNull()?.takeIf { it in 28_538L..78_538L }?.let { text = (it + 1462L).toString() }
                }
                cells[col] = text
            }
            val width = (cells.keys.maxOrNull() ?: -1) + 1
            if (width > 0) {
                val list = List(width) { cells[it].orEmpty() }
                if (list.any { it.isNotBlank() }) rows += list
            }
        }
        return rows
    }

    /** All the parts read, unpacked: far above any statement. */
    internal const val MAX_UNPACKED = 50_000_000L
    private const val MAX_ENTRIES = 2_000
    private const val MAX_COLS = 256
    private const val MAX_ROWS = 50_000

    private fun column(ref: String): Int {
        if (ref.isEmpty() || ref.length > 3) return -1
        return ref.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1
    }

    /** Unescapes named (&amp;, &lt;, …) and numeric (&#163;, &#x20AC;) XML entities safely. */
    internal fun unescapeXml(s: String): String {
        if ('&' !in s) return s
        return xmlEntityRegex.replace(s) { m ->
            when (val ent = m.groupValues[1]) {
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "amp" -> "&"
                else -> {
                    val cp = if (ent.startsWith("#x", ignoreCase = true)) ent.drop(2).toIntOrNull(16) else ent.drop(1).toIntOrNull(10)
                    if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
                }
            }
        }
    }
}
