// Excel (.xlsx) statements as a table: an .xlsx is a zip of XML parts, so its first sheet's cells are read with Java's
// own zip and a few patterns, with no spreadsheet library. Pure.
package com.jlees.mibudget.statements

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

object Xlsx {
    /** The first sheet as rows of cell texts (numbers as written; dates as Excel's day numbers, which StatementDates reads). */
    fun table(bytes: ByteArray): List<List<String>> {
        val parts = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var total = 0L
            while (true) {
                val e = zip.nextEntry ?: break
                val name = e.name
                if (name == "xl/sharedStrings.xml" || name.matches(Regex("""xl/worksheets/sheet\d+\.xml"""))) {
                    // stopped at the limit as it's read: a small file can unpack to gigabytes (a zip bomb)
                    val out = java.io.ByteArrayOutputStream()
                    total += com.jlees.mibudget.data.copyCapped(zip, out, MAX_UNPACKED - total, "That statement is too big to read")
                    parts[name] = out.toString(Charsets.UTF_8.name())
                }
            }
        }
        val shared = parts["xl/sharedStrings.xml"]?.let { xml ->
            Regex("""(?s)<si>(.*?)</si>""").findAll(xml).map { si -> Regex("""(?s)<t[^>]*>(.*?)</t>""").findAll(si.groupValues[1]).joinToString("") { unescape(it.groupValues[1]) } }.toList()
        }.orEmpty()
        val sheet = parts.keys.filter { it.startsWith("xl/worksheets/") }.minOrNull()?.let { parts[it] } ?: return emptyList()
        return Regex("""(?s)<row[^>]*>(.*?)</row>""").findAll(sheet).map { row ->
            val cells = sortedMapOf<Int, String>()
            Regex("""(?s)<c\s([^>]*?)(?:/>|>(.*?)</c>)""").findAll(row.groupValues[1]).forEach { c ->
                val attrs = c.groupValues[1]; val inner = c.groupValues[2]
                val ref = Regex("""r="([A-Z]+)\d+"""").find(attrs)?.groupValues?.get(1) ?: return@forEach
                val type = Regex("""t="([^"]+)"""").find(attrs)?.groupValues?.get(1)
                val v = Regex("""(?s)<v>(.*?)</v>""").find(inner)?.groupValues?.get(1)
                val text = when (type) {
                    "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) }
                    "inlineStr" -> Regex("""(?s)<t[^>]*>(.*?)</t>""").find(inner)?.groupValues?.get(1)?.let(::unescape)
                    else -> v?.let(::unescape)
                }.orEmpty()
                cells[column(ref)] = text
            }
            val width = (cells.keys.maxOrNull() ?: -1) + 1
            List(width) { cells[it].orEmpty() }
        }.filter { r -> r.any { it.isNotBlank() } }.toList()
    }

    /** All the parts read, unpacked: far above any statement. */
    internal const val MAX_UNPACKED = 50_000_000L

    private fun column(ref: String) = ref.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1
    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
