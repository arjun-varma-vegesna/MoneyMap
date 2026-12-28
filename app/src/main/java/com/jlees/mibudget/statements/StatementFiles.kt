// Reading bank statements: which kind of file it is, and the rows in it. CSV (and Excel, as a table), OFX/QFX and QIF
// are read exactly; statement lines read from a PDF page or a screenshot by the text reader are read by layout. Pure
// (no Android), tested in StatementsTest. Everything happens on the phone.
package com.jlees.mibudget.statements

import com.jlees.mibudget.scan.unshouted
import com.jlees.mibudget.domain.Money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/** One transaction in a statement. [out]: money that left (a purchase); otherwise money in. [byAi]: read by Gemini Nano. */
data class StatementRow(val date: LocalDate, val description: String, val amountCents: Long, val out: Boolean, val byAi: Boolean = false)

enum class StatementKind { CSV, OFX, QIF, XLSX, XLS, PDF, IMAGE, UNKNOWN }

object StatementKinds {
    private val ftypImageBrands = setOf("heic", "heix", "hevc", "hevx", "mif1", "msf1", "avif", "avis")

    /** What a file is, from its first bytes (and its name when they don't say). */
    fun detect(name: String?, head: ByteArray): StatementKind {
        fun starts(vararg b: Int) = head.size >= b.size && b.indices.all { head[it] == b[it].toByte() }
        val n = name.orEmpty().lowercase()
        val text = String(head.copyOf(minOf(head.size, 512)), Charsets.ISO_8859_1)
        val isFtypImage = text.length >= 12 && text.startsWith("ftyp", 4) && text.substring(8, 12).lowercase() in ftypImageBrands
        val isUtf8Text = head.isNotEmpty() && head.take(512).none { b ->
            val u = b.toInt() and 0xFF
            u == 0 || u < 9 || u == 0x0B || u == 0x0C || (u in 0x0E..0x1F)
        }
        return when {
            starts(0x25, 0x50, 0x44, 0x46) -> StatementKind.PDF                              // %PDF
            starts(0x50, 0x4B, 0x03, 0x04) -> if (n.endsWith(".numbers")) StatementKind.UNKNOWN else StatementKind.XLSX // a zip: .xlsx
            starts(0xD0, 0xCF, 0x11, 0xE0) -> StatementKind.XLS                              // old Excel
            starts(0xFF, 0xD8) || starts(0x89, 0x50, 0x4E, 0x47) || (starts(0x52, 0x49, 0x46, 0x46) && text.contains("WEBP")) ||
                isFtypImage -> StatementKind.IMAGE
            text.contains("OFXHEADER", true) || text.contains("<OFX>", true) || n.endsWith(".ofx") || n.endsWith(".qfx") -> StatementKind.OFX
            text.trimStart().startsWith("!Type", true) || n.endsWith(".qif") -> StatementKind.QIF
            n.endsWith(".xls") -> StatementKind.XLS
            isUtf8Text -> StatementKind.CSV
            else -> StatementKind.UNKNOWN
        }
    }
}

/** CSV (or TSV, semicolons, pipes): RFC 4180 rows of cells, supporting quoted newlines and doubled quotes. */
object Csv {
    fun parse(text: String): List<List<String>> {
        val clean = text.removePrefix("\uFEFF")
        if (clean.isBlank()) return emptyList()
        val sampleLines = clean.lineSequence().filter { it.isNotBlank() }.take(20).toList()
        if (sampleLines.isEmpty()) return emptyList()
        // Pick the delimiter that splits multi-column rows most consistently (skipping 1-column bank preamble lines).
        val delim = listOf(',', ';', '\t', '|').maxBy { d ->
            val counts = sampleLines.map { parseWith(it, d).firstOrNull()?.size ?: 0 }.filter { it > 1 }
            if (counts.isEmpty()) 0 else counts.size * 100 + counts.min() * 10 - (counts.max() - counts.min()) * 5
        }
        return parseWith(clean, delim).filter { row -> row.any { it.isNotBlank() } }
    }

    private fun parseWith(text: String, d: Char): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var atCellStart = true
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted -> when (c) {
                    '"' -> if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                    else -> cell.append(c)
                }
                atCellStart && c == '"' -> { quoted = true; atCellStart = false }
                c == d -> { row += cell.toString().trim(); cell.clear(); atCellStart = true }
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row += cell.toString().trim(); cell.clear()
                    if (row.any { it.isNotBlank() }) rows += row
                    row = ArrayList()
                    atCellStart = true
                }
                else -> {
                    if (!c.isWhitespace()) atCellStart = false
                    cell.append(c)
                }
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) {
            row += cell.toString().trim()
            if (row.any { it.isNotBlank() }) rows += row
        }
        return rows
    }
}

/**
 * Which column is which in a statement table: the date, the description, and the money (one signed amount column, or
 * separate debit and credit columns). [negativeIsOut]: in a signed column, money out is negative (bank accounts) or
 * positive (most card statements). [direction]: a column saying which way each amount went ("Dr"/"Cr", "debit"/
 * "credit"), when the amounts themselves are unsigned; it decides over [negativeIsOut]. [header]: the row the column
 * names are on (rows after it are transactions).
 */
@kotlinx.serialization.Serializable
data class CsvLayout(
    val date: Int, val description: Int, val amount: Int? = null, val debit: Int? = null, val credit: Int? = null,
    val negativeIsOut: Boolean = true, val header: Int = 0, val direction: Int? = null,
)

object StatementTables {
    private val dateHeads = Regex("""(?i)\b(date|posted|posting|txn date|value date|transaction date|booking|datum|fecha|data)\b""")
    // "name" only on its own (Monzo's and Copilot's "Name"): "Bank Name", "Category Name", "Account Name" aren't who was paid
    private val merchantHeads = Regex("""(?i)\b(merchant|payee|counterparty)\b|^\s*name\s*$""")
    private val ownHeads = Regex("""(?i)\b(account|card|holder|customer|your)\b""")
    private val descHeads = Regex("""(?i)\b(description|narration|details|particulars|merchant|payee|name|memo|reference|remarks|transaction|beneficiary|descripci|beschreibung|libell)""")
    private val debitHeads = Regex("""(?i)\b(debit|withdrawal|withdrawals|paid out|money out|dr|spent|outflow|charges?)\b""")
    private val creditHeads = Regex("""(?i)\b(credit|deposit|deposits|paid in|money in|cr|inflow|payments?)\b""")
    private val amountHeads = Regex("""(?i)\b(amount|amt|value|sum|betrag|importe|montant|valoare)\b""")
    private val directionHeads = Regex("""(?i)\b(dr|cr|debit|credit|direction)\b""")
    private val statusHeads = Regex("""(?i)\b(clr|cleared|clear|reconciled|reconcile|status|state)\b""")
    private val balanceHeads = Regex("""(?i)\b(balance|bal|closing|running)\b""")

    /** The best guess at a table's layout, or null when no date and money columns can be found. */
    fun guess(table: List<List<String>>): CsvLayout? {
        if (table.size < 2) return null
        val width = table.maxOf { it.size }
        // the header: the last row before the transactions start (a row whose cells mostly aren't dates or numbers),
        // which skips the account details some banks put first
        val firstData = table.indices.firstOrNull { r -> table[r].count(StatementDates::isDate) >= 1 && table[r].count { amountOf(it) != null } >= 1 } ?: return null
        val header = (firstData - 1).coerceAtLeast(0)
        val heads = if (firstData == 0) List(width) { "" } else table[header].map { it.lowercase() } + List((width - table[header].size).coerceAtLeast(0)) { "" }
        val data = table.drop(firstData).take(60)
        fun share(col: Int, test: (String) -> Boolean) = data.count { test(it.getOrNull(col).orEmpty()) }.toFloat() / data.size
        val dateCol = (0 until width).filter { share(it, StatementDates::isDate) > 0.6f }
            .minByOrNull { c -> if (dateHeads.containsMatchIn(heads[c])) 0 else 1 } ?: return null
        // Named Debit/Credit columns may be sparse (e.g. a Credit column with only 2 refunds in 50 rows), so accept any >0% share when headed as debit/credit.
        val moneyCols = (0 until width).filter { col ->
            col != dateCol &&
                !balanceHeads.containsMatchIn(heads[col]) &&
                share(col) { c -> c.isBlank() || amountOf(c) != null } > 0.8f &&
                (share(col) { c -> amountOf(c) != null } > 0.2f ||
                    ((debitHeads.containsMatchIn(heads[col]) || creditHeads.containsMatchIn(heads[col])) && share(col) { c -> amountOf(c) != null } > 0f))
        }
        val debit = moneyCols.firstOrNull { debitHeads.containsMatchIn(heads[it]) }
        val credit = moneyCols.firstOrNull { creditHeads.containsMatchIn(heads[it]) && it != debit }
        val amount = if (debit != null) null else moneyCols.firstOrNull { amountHeads.containsMatchIn(heads[it]) } ?: moneyCols.firstOrNull()
        if (amount == null && debit == null) return null
        // a column of "Dr"/"Cr" (or "debit"/"credit") beside unsigned amounts: it says which way each one went
        // Judged by its filled-in cells: HDFC's card CSV leaves it blank for charges and writes "Cr" for payments (a blank
        // then goes by the amount's sign). Both ways must appear unless the heading says it's this column, and never a
        // cleared/status column (Quicken's "Clr" is mostly "c", for cleared).
        val direction = if (amount == null) null else (0 until width).firstOrNull { c ->
            val filled = data.map { it.getOrNull(c).orEmpty().trim() }.filter { it.isNotEmpty() }
            val ways = filled.mapNotNull(::directionOf)
            c != dateCol && c !in moneyCols && !statusHeads.containsMatchIn(heads[c]) && filled.isNotEmpty() &&
                ways.size >= filled.size * 0.8f && (ways.distinct().size == 2 || (ways.isNotEmpty() && directionHeads.containsMatchIn(heads[c])))
        }
        val textCols = (0 until width).filter { it != dateCol && it !in moneyCols && it != direction }
        fun letters(c: Int) = data.sumOf { it.getOrNull(c).orEmpty().count(Char::isLetter) } / data.size
        fun filled(c: Int) = data.count { r -> r.getOrNull(c).orEmpty().any(Char::isLetter) } * 2 > data.size
        // a column naming who was paid ("Merchant", "Payee", Monzo's "Name") beats a long description ("Card transaction
        // of 12.30 EUR issued by Lidl"), when it's filled in and isn't your own account's name
        val descCol = textCols.filter { merchantHeads.containsMatchIn(heads[it]) && !ownHeads.containsMatchIn(heads[it]) && filled(it) }.maxByOrNull(::letters)
            ?: (textCols.filterNot { ownHeads.containsMatchIn(heads[it]) }.ifEmpty { textCols })
                .maxByOrNull { c -> (if (descHeads.containsMatchIn(heads[c])) 1000 else 0) + letters(c) } ?: return null
        val negOut = amount?.let { col -> data.mapNotNull { amountOf(it.getOrNull(col).orEmpty()) }.let { v -> v.count { it < 0 } * 2 >= v.size } } ?: true
        return CsvLayout(dateCol, descCol, amount, debit, credit, negOut, if (firstData == 0) -1 else header, direction)
    }

    private val outWord = Regex("""(?i)dr\.?|debit|d|db|withdrawal|out""")
    private val inWord = Regex("""(?i)cr\.?|credit|c|deposit|in""")

    /** A direction cell: true for money out ("Dr", "debit"), false for in ("Cr", "credit"), null when it's neither. */
    fun directionOf(cell: String): Boolean? = cell.trim().let { t -> when { outWord.matches(t) -> true; inWord.matches(t) -> false; else -> null } }

    private val notThrough = Regex("""(?i)declined|reverted|failed|cancell?ed|rejected""")

    /** The transactions in [table], read with [layout]. Rows it can't read, or that didn't go through, are left out. */
    fun rows(table: List<List<String>>, layout: CsvLayout): List<StatementRow> {
        val body = table.drop((layout.header + 1).coerceAtLeast(0))
        val dayFirst = StatementDates.dayFirst(body.mapNotNull { it.getOrNull(layout.date) })
        return body.mapNotNull { r ->
            // a payment that didn't go through (a State column saying so, as Revolut's does) isn't a purchase
            if (r.any { notThrough.matches(it.trim()) }) return@mapNotNull null
            val date = StatementDates.parse(r.getOrNull(layout.date).orEmpty(), dayFirst) ?: return@mapNotNull null
            val desc = r.getOrNull(layout.description).orEmpty().ifBlank { return@mapNotNull null }
            val signed = when {
                layout.debit != null -> {
                    val d = amountOf(r.getOrNull(layout.debit).orEmpty())?.let { kotlin.math.abs(it) } ?: 0L
                    val c = layout.credit?.let { amountOf(r.getOrNull(it).orEmpty()) }?.let { kotlin.math.abs(it) } ?: 0L
                    if (d > 0) -d else c
                }
                else -> {
                    val rawCell = r.getOrNull(layout.amount ?: return@mapNotNull null).orEmpty()
                    val v = amountOf(rawCell) ?: return@mapNotNull null
                    val hasInlineDrCr = drWord.containsMatchIn(rawCell) || crWord.containsMatchIn(rawCell)
                    when (layout.direction?.let { directionOf(r.getOrNull(it).orEmpty()) }) {
                        true -> -kotlin.math.abs(v)
                        false -> kotlin.math.abs(v)
                        null -> if (hasInlineDrCr || layout.negativeIsOut) v else -v
                    }
                }
            }
            if (signed == 0L) null else StatementRow(date, desc, kotlin.math.abs(signed), signed < 0)
        }
    }

    /** What identifies a bank's layout, so it's remembered for its next file: its column names. */
    fun signature(table: List<List<String>>, layout: CsvLayout): String =
        table.getOrNull(layout.header)?.joinToString("|") { it.lowercase().trim() } ?: "no-header:${table.firstOrNull()?.size}"

    /** An amount in a cell ("1,234.56", "-12.40", "(12.40)", "12.40 Dr", "INR 500.00 Cr", "45,00"), signed; "Dr" is money out, "Cr" in. */
    fun amountOf(cell: String): Long? {
        val t = cell.trim()
        if (t.isEmpty() || t.count { it.isDigit() } == 0) return null
        val cleaned = t.replace(drCrWord, "").trim()
        if (cleaned.count(Char::isLetter) > 4) return null
        // "01/12/26" isn't an amount; plain digits are ("50000", even though a spreadsheet day number looks the same)
        if (!cleaned.all(Char::isDigit) && StatementDates.isDate(cleaned) && !cents.containsMatchIn(cleaned)) return null
        val v = Money.parse(cleaned) ?: return null
        return when {
            drWord.containsMatchIn(t) -> -kotlin.math.abs(v)
            crWord.containsMatchIn(t) -> kotlin.math.abs(v)
            else -> v
        }
    }

    // built once: amountOf runs for every cell of a statement (thousands of rows)
    private val cents = Regex("""[.,]\d{2}$""")
    private val drCrWord = Regex("""(?i)\b(dr|cr)\b\.?""")
    private val drWord = Regex("""(?i)\bdr\b""")
    private val crWord = Regex("""(?i)\bcr\b""")
}

/** Dates as statements write them, a column at a time (so 03/04 is read the same way all down the column). */
object StatementDates {
    private val formats = listOf(
        "yyyy-MM-dd", "yyyy/MM/dd", "d MMM yyyy", "d-MMM-yyyy", "d-MMM-yy", "d MMM yy", "d MMM, yyyy", "MMM d, yyyy", "MMM d yyyy",
        "d MMMM yyyy", "MMMM d, yyyy", "yyyyMMdd",
    ).map { DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it).toFormatter(Locale.ENGLISH) }
    private val numeric = Regex("""^(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{2}|\d{4})(?:[ T].*)?$""")
    private val isoTimeTail = Regex("""T\d{2}:.*$""")

    /** Whether a column's numeric dates are day first (03/04 = 3 April): decided by any part over 12, else the phone's habit. */
    fun dayFirst(cells: List<String>, defaultDayFirst: Boolean = Locale.getDefault().country != "US"): Boolean {
        val pairs = cells.mapNotNull { numeric.find(it.trim())?.let { m -> m.groupValues[1].toInt() to m.groupValues[2].toInt() } }
        return when {
            pairs.any { it.first > 12 } -> true
            pairs.any { it.second > 12 } -> false
            else -> defaultDayFirst
        }
    }

    /** Whether [cell] is a date written either way round (28/11/26 is a date on a US phone too; the column decides which). */
    fun isDate(cell: String) = parse(cell, true) != null || parse(cell, false) != null

    /** An Excel date: days since 1899-12-30, as a spreadsheet cell holds it. Whole numbers only: "61090.50" is a balance. */
    private fun excelDay(t: String) = t.takeIf { it.length == 5 && it.all(Char::isDigit) }?.toInt()?.takeIf { it in 30_000..80_000 }
        ?.let { LocalDate.of(1899, 12, 30).plusDays(it.toLong()) }

    private val spaces = Regex("""\s+""")
    private val trailingTime = Regex("""(?i)[ T]\d{1,2}:\d{2}(:\d{2}(\.\d+)?)?(\s?[ap]\.?m\.?)?(\s?(z|utc|gmt|[+-]\d{2}:?\d{2}))?$""")
    private val yearFirst = Regex("""\d{4}[-/]?\d{2}[-/]?\d{2}""")

    fun parse(cell: String, dayFirst: Boolean = Locale.getDefault().country != "US"): LocalDate? {
        // a time after the date is dropped, whatever the date's format ("2026-12-01 14:03:22", "Dec 1, 2026 2:03 PM")
        val t = cell.trim().replace(spaces, " ").replace(trailingTime, "")
        if (t.length < 6 || t.length > 30) return excelDay(t)
        numeric.find(t)?.let { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            val y = m.groupValues[3].toInt().let { if (it < 100) 2000 + it else it }
            return runCatching { if (dayFirst) LocalDate.of(y, b, a) else LocalDate.of(y, a, b) }.getOrNull()
        }
        val core = t.substringBefore(" 00:").replace(isoTimeTail, "").trim()
        // the written-out formats name a month; without a letter only the year-first ones can match. Checked first
        // because each format that doesn't fit throws, and amount cells ("1,250.00") are tried thousands of times
        if (core.none(Char::isLetter) && !yearFirst.matches(core)) return null
        return formats.firstNotNullOfOrNull { f -> runCatching { LocalDate.parse(core, f) }.getOrNull() }
    }
}

/** OFX / QFX ("Money"/"Quicken" downloads): every <STMTTRN> with its date, amount and name. */
object Ofx {
    private val trn = Regex("""(?is)<STMTTRN>(.*?)(?:</STMTTRN>|(?=<STMTTRN>)|</BANKTRANLIST>|$)""")
    private val fields = listOf("DTPOSTED", "TRNAMT", "NAME", "MEMO").associateWith { Regex("""(?is)<$it>\s*([^<\r\n]*)""") }
    private fun field(block: String, tag: String) =
        fields.getValue(tag).find(block)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let(Xlsx::unescapeXml)

    fun rows(text: String): List<StatementRow> = trn.findAll(text).mapNotNull { m ->
        val b = m.groupValues[1]
        val d = field(b, "DTPOSTED")?.take(8)?.let { runCatching { LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() } ?: return@mapNotNull null
        val amount = field(b, "TRNAMT")?.let { Money.parse(it, wholeAmounts = false) } ?: return@mapNotNull null
        val name = listOfNotNull(field(b, "NAME"), field(b, "MEMO")).firstOrNull() ?: return@mapNotNull null
        if (amount == 0L) null else StatementRow(d, name, kotlin.math.abs(amount), amount < 0)
    }.toList()
}

/** QIF (older Quicken): "D" date, "T"/"U" amount, "P" payee, "M" memo, each transaction ending in "^". */
object Qif {
    private val sepSpaces = Regex("""\s*['/-]\s*""")

    fun rows(text: String): List<StatementRow> {
        val blocks = text.split(Regex("""(?m)^\^\s*$""")).map { block ->
            block.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("!") }
        }.filter { it.isNotEmpty() }
        fun List<String>.field(c: Char) = firstOrNull { it.startsWith(c) }?.drop(1)?.trim()
        fun cleanDate(s: String) = s.replace(sepSpaces, "/")
        val dayFirst = StatementDates.dayFirst(blocks.mapNotNull { it.field('D')?.let(::cleanDate) }, defaultDayFirst = false)
        return blocks.mapNotNull { lines ->
            val dateText = lines.field('D')?.let(::cleanDate) ?: return@mapNotNull null
            val date = StatementDates.parse(dateText, dayFirst = dayFirst)
                ?: StatementDates.parse(dateText, dayFirst = !dayFirst)
                ?: return@mapNotNull null
            val amount = (lines.field('T') ?: lines.field('U'))?.let { Money.parse(it, wholeAmounts = false) } ?: return@mapNotNull null
            val name = lines.field('P') ?: lines.field('M') ?: return@mapNotNull null
            if (amount == 0L) null else StatementRow(date, name, kotlin.math.abs(amount), amount < 0)
        }
    }
}

/**
 * Statement lines as the text reader sees a PDF page or a screenshot: "01 Dec 2026 SWIGGY UPI/4332… 450.00 12,340.50".
 * A line is a transaction when it starts with a date and has an amount; with two or more amounts, the first is the
 * transaction and the last the balance. "Cr" (or a credit word) marks money in.
 */
object StatementLines {
    /**
     * A PDF's rows, page by page: Gemini Nano's where it read the page, else the page's own text lines. One page it came
     * back empty on is still read, rather than every page but Nano's being dropped.
     */
    fun pages(byPage: List<Pair<List<StatementRow>, List<String>>>, year: Int): List<StatementRow> =
        byPage.flatMap { (aiRows, pageLines) -> aiRows.ifEmpty { rows(pageLines, year) } }

    private val leadingDate = Regex("""^\s*(\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}|\d{4}-\d{2}-\d{2}|\d{1,2}[ \-](?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[ \-,]*(?:\d{2,4})?|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]* \d{1,2}(?:,? \d{4})?)\b""", RegexOption.IGNORE_CASE)
    private val money = Regex("""(?<![\w.,])-?(?:[$€£₹¥]\s?)?\(?\d{1,3}(?:[,.'\u00A0]\d{3})*(?:[.,]\d{2})\)?(?:\s?(?:cr|dr)\b)?|(?<![\w.,])-?(?:[$€£₹¥]\s?)?\d+[.,]\d{2}(?:\s?(?:cr|dr)\b)?""", RegexOption.IGNORE_CASE)
    private val inWords = Regex("""(?i)\b(cr|credit|credited|refund|reversal|salary|deposit|interest|cashback|payment received|thank you|neft cr|imps cr|transfer in)\b""")

    private val hasYear = Regex("""\b\d{4}$|[/.\- ]\d{2}$""")

    fun rows(lines: List<String>, year: Int): List<StatementRow> {
        val dayFirst = StatementDates.dayFirst(lines.mapNotNull { leadingDate.find(it)?.groupValues?.get(1) })
        return lines.mapNotNull { line ->
            val dm = leadingDate.find(line) ?: return@mapNotNull null
            var dateText = dm.groupValues[1].trim().trimEnd(',', '-')
            if (!dateText.contains(hasYear)) dateText = "$dateText $year"
            val date = StatementDates.parse(dateText, dayFirst) ?: return@mapNotNull null
            val rest = line.substring(dm.range.last + 1)
            val amounts = money.findAll(rest).toList()
            if (amounts.isEmpty()) return@mapNotNull null
            val first = amounts.first()
            val cents = StatementTables.amountOf(first.value.replace("(", "-").replace(")", "")) ?: return@mapNotNull null
            val desc = rest.substring(0, first.range.first).trim().trim('-', '|', ' ').ifBlank { return@mapNotNull null }
            val credit = first.value.contains("cr", ignoreCase = true)
            val incoming = credit || (cents > 0 && first.value.contains('-').not() && inWords.containsMatchIn(desc))
            val out = !incoming && (cents < 0 || !credit)
            if (cents == 0L) null else StatementRow(date, desc, kotlin.math.abs(cents), out)
        }
    }

    /** The statement's own total of money out, when it prints one ("Total Debits 12,345.67"): rows are checked against it. */
    fun printedDebits(lines: List<String>): Long? {
        val label = Regex("""(?i)\b(total (debits?|withdrawals?|spent|purchases|payments out)|debits total|total dr)\b""")
        return lines.firstNotNullOfOrNull { l -> label.find(l)?.let { m -> money.findAll(l.substring(m.range.last)).firstOrNull()?.value?.let { StatementTables.amountOf(it) }?.let { kotlin.math.abs(it) } } }
    }
}

/** A bank's description turned into a merchant's name: "UPI/433212345678/SWIGGY/swiggy@icici" → "Swiggy". */
object StatementMerchant {
    // built once: every row of a statement is cleaned
    private val masked = Regex("""(?<!\w)\d*[xX*•]{2,}\d*(?!\w)""")
    private val longNumber = Regex("""\b[xX*]*\d{3,}\b""")
    private val hashNumber = Regex("""#\s*\d+""")
    private val spaces = Regex("""\s+""")
    private val bankTrail = Regex("""(?i)^(upi|imps|neft|rtgs|nach|ach|pos)\b[^-]{0,4}-""")
    private val noise = Regex("""(?i)\b(upi|pos|ach|neft|imps|rtgs|nach|ecom|e-com|debit card|credit card|card purchase|purchase|payment to|payment|paid to|txn|transaction|ref(no)?|visa|mastercard|mc|dc|cc|online|intl|international|direct debit|dd|sto|bill pay|withdrawal|atm|p2m|p2a|dr|cr|to transfer|by transfer|transfer to|transfer from|trf)\b""")
    fun clean(description: String): String {
        // UPI trails: the merchant is the part with letters that isn't a VPA, a reference or a bank code
        // (HDFC writes them with hyphens, "UPI-ZOMATO-zomato@hdfc-4332…"; elsewhere a hyphen is part of a name, "7-Eleven")
        val seps = if (bankTrail.containsMatchIn(description)) charArrayOf('/', '*', '|', '-') else charArrayOf('/', '*', '|')
        val parts = description.split(*seps).map { it.trim() }.filter { it.isNotEmpty() }
        val named = parts.filter { p -> p.replace(noise, "").count(Char::isLetter) >= 3 && !p.contains('@') && p.count(Char::isDigit) < 4 }
        val base = (named.firstOrNull() ?: description)
            .replace(noise, " ").replace(masked, " ").replace(longNumber, " ").replace(hashNumber, " ")
            .replace(spaces, " ").trim().trim('-', ',', '.', ' ')
        val words = base.split(' ').filter { it.isNotEmpty() }.take(4).joinToString(" ")
        if (words.isEmpty()) return description.take(40)
        return words.unshouted()
    }
}
