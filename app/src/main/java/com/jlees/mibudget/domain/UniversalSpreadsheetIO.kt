// Multi-sheet Excel (.xlsx) & unified CSV export/import for ALL data types (Purchases, Income/Salary, Borrows, Loans, Subscriptions).
// Zero external spreadsheet libraries — uses standard Java ZipOutputStream + OOXML and RFC 4180 CSV.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtReason
import com.jlees.mibudget.data.db.IncomeCategory
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.IncomeFrequency
import com.jlees.mibudget.data.db.LoanEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.remainingCents
import com.jlees.mibudget.statements.Xlsx
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToLong

data class UniversalImportBundle(
    val purchases: List<PurchaseEntity> = emptyList(),
    /** Optional category name/path per imported purchase ID (e.g. "Groceries" or "Food > Groceries"). */
    val purchaseCategories: Map<String, String> = emptyMap(),
    val incomes: List<IncomeEntity> = emptyList(),
    val debts: List<DebtEntity> = emptyList(),
    val loans: List<LoanEntity> = emptyList(),
) {
    val totalCount: Int get() = purchases.size + incomes.size + debts.size + loans.size
}

object UniversalSpreadsheetIO {

    // ---------------------------------------------------------------- Export: Multi-Sheet Excel (.xlsx)

    fun exportAllToXlsx(
        purchases: List<PurchaseEntity>,
        tree: CategoryTree,
        incomes: List<IncomeEntity>,
        debts: List<DebtEntity>,
        loans: List<LoanEntity>,
        subscriptions: List<SubscriptionEntity>,
        currencyCode: String = Money.currencyCode,
    ): ByteArray {
        val sheets = listOf(
            "Purchases" to purchaseRows(purchases, tree, currencyCode),
            "Income" to incomeRows(incomes, currencyCode),
            "Borrows_Lends" to debtRows(debts, currencyCode),
            "Loans" to loanRows(loans, currencyCode),
            "Subscriptions" to subscriptionRows(subscriptions, currencyCode),
        )
        return buildXlsxBytes(sheets)
    }

    // ---------------------------------------------------------------- Export: All-Data CSV

    fun exportAllToCsv(
        purchases: List<PurchaseEntity>,
        tree: CategoryTree,
        incomes: List<IncomeEntity>,
        debts: List<DebtEntity>,
        loans: List<LoanEntity>,
        subscriptions: List<SubscriptionEntity>,
        currencyCode: String = Money.currencyCode,
        includeBom: Boolean = true,
    ): String = buildString {
        if (includeBom) append('\uFEFF')
        append("Type,Date,Title_Or_Person,Category_Or_Reason,Direction_Or_Freq,Amount,Cleared_Or_Refunded,Remaining,Rate_Or_Term,Currency,Account_Or_Lender,Note\r\n")
        fun emit(cols: List<String>) {
            append(cols.mapIndexed { i, v ->
                DataExport.escapeCsvField(v, neutralizeFormulas = i !in setOf(0, 1, 5, 6, 7, 9))
            }.joinToString(","))
            append("\r\n")
        }
        for (p in purchases.sortedByDescending { it.date }) {
            val cat = p.categoryId?.let { tree.path(it).joinToString(" > ") { c -> c.name } }.orEmpty()
            emit(
                listOf(
                    "Purchase", p.date.toString(), p.merchant, cat, p.source.name,
                    DataExport.formatDecimal(p.amountCents, currencyCode),
                    DataExport.formatDecimal(p.refundedCents, currencyCode),
                    DataExport.formatDecimal((p.amountCents - p.refundedCents).coerceAtLeast(0L), currencyCode),
                    "", currencyCode, p.paymentMethod, p.note,
                )
            )
        }
        for (i in incomes.sortedByDescending { it.date }) {
            emit(
                listOf(
                    "Income", i.date.toString(), i.title, i.category.label, i.frequency.label,
                    DataExport.formatDecimal(i.amountCents, currencyCode),
                    "", "", "", currencyCode, i.paymentMethod, i.note,
                )
            )
        }
        for (d in debts.sortedByDescending { it.date }) {
            emit(
                listOf(
                    "Borrow_Lend", d.date.toString(), d.personName, d.customReason.ifBlank { d.reason.label },
                    d.direction.label,
                    DataExport.formatDecimal(d.amountCents, currencyCode),
                    DataExport.formatDecimal(d.settledCents, currencyCode),
                    DataExport.formatDecimal(d.remainingCents, currencyCode),
                    d.dueDate?.toString().orEmpty(), currencyCode, "", d.note,
                )
            )
        }
        for (l in loans) {
            val st = LoanMath.statement(l)
            emit(
                listOf(
                    "Loan", l.paymentDate.toString(), l.name, "${l.annualInterestRatePercent}%",
                    "${l.termYears}y ${l.termMonths}m",
                    DataExport.formatDecimal(l.principalCents, currencyCode),
                    DataExport.formatDecimal(l.emiCents, currencyCode),
                    DataExport.formatDecimal(st.remainingPrincipalCents, currencyCode),
                    "${l.monthsCleared}/${st.totalTermMonths} mo", currencyCode, l.lender, l.note,
                )
            )
        }
        for (s in subscriptions) {
            emit(
                listOf(
                    "Subscription", s.nextDueDate.toString(), s.name, s.status.name,
                    "${s.cycleCount} ${s.cycleUnit.name}",
                    DataExport.formatDecimal(s.amountCents, currencyCode),
                    "", "", "", currencyCode, s.paymentMethod, s.note,
                )
            )
        }
    }

    // ---------------------------------------------------------------- Import: Excel (.xlsx) or CSV

    fun parseExcelOrCsv(
        bytes: ByteArray,
        fileName: String? = null,
        currencyCode: String = Money.currencyCode,
    ): UniversalImportBundle {
        val isZip = bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        val sheets: List<Pair<String, List<List<String>>>> = if (isZip || fileName?.endsWith(".xlsx", ignoreCase = true) == true) {
            Xlsx.allSheets(bytes)
        } else {
            val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            listOf((fileName ?: "Sheet1") to parseCsv(text))
        }

        val purchases = ArrayList<PurchaseEntity>()
        val purchaseCategories = HashMap<String, String>()
        val incomes = ArrayList<IncomeEntity>()
        val debts = ArrayList<DebtEntity>()
        val loans = ArrayList<LoanEntity>()

        for ((sheetName, rows) in sheets) {
            if (rows.size < 2) continue
            val headers = rows.first().map { it.trim().lowercase() }
            val body = rows.drop(1)
            val sheetLower = sheetName.trim().lowercase()

            when {
                // Unified all-data CSV format (starts with "type")
                headers.firstOrNull() == "type" -> {
                    for (r in body) {
                        val type = r.cell(0).lowercase()
                        when {
                            type.contains("income") || type.contains("salary") -> parseUnifiedIncome(r, currencyCode)?.let { incomes += it }
                            type.contains("borrow") || type.contains("lend") || type.contains("debt") -> parseUnifiedDebt(r, currencyCode)?.let { debts += it }
                            type.contains("loan") -> parseUnifiedLoan(r, currencyCode)?.let { loans += it }
                            type.contains("purchase") || type.contains("spend") || type.contains("expense") -> {
                                parseUnifiedPurchase(r, currencyCode)?.let { (entity, catName) ->
                                    purchases += entity
                                    if (catName.isNotEmpty()) purchaseCategories[entity.id] = catName
                                }
                            }
                        }
                    }
                }
                sheetLower.contains("loan") || (headers.any { it.contains("emi") } && headers.any { it.contains("interest") }) -> {
                    body.mapNotNullTo(loans) { parseLoanRow(headers, it, currencyCode) }
                }
                sheetLower.contains("borrow") || sheetLower.contains("lend") || sheetLower.contains("debt") ||
                    (headers.any { it.contains("person") } && headers.any { it.contains("direction") || it.contains("owed") }) -> {
                    body.mapNotNullTo(debts) { parseDebtRow(headers, it, currencyCode) }
                }
                sheetLower.contains("income") || sheetLower.contains("salary") ||
                    (headers.any { it.contains("frequency") } && headers.any { it.contains("title") || it.contains("source") }) -> {
                    body.mapNotNullTo(incomes) { parseIncomeRow(headers, it, currencyCode) }
                }
                sheetLower.contains("subscription") -> Unit // Subscriptions require full cycle metadata; skip in generic table import
                else -> {
                    for (r in body) {
                        parsePurchaseRow(headers, r, currencyCode)?.let { (entity, catName) ->
                            purchases += entity
                            if (catName.isNotEmpty()) purchaseCategories[entity.id] = catName
                        }
                    }
                }
            }
        }
        return UniversalImportBundle(purchases, purchaseCategories, incomes, debts, loans)
    }

    // ---------------------------------------------------------------- Sheet row builders

    private fun purchaseRows(purchases: List<PurchaseEntity>, tree: CategoryTree, currency: String): List<List<String>> {
        val out = ArrayList<List<String>>(purchases.size + 1)
        out += listOf("Date", "Merchant", "Category", "Amount", "Refunded", "Net", "Currency", "Payment Method", "Note")
        for (p in purchases.sortedByDescending { it.date }) {
            val cat = p.categoryId?.let { tree.path(it).joinToString(" > ") { c -> c.name } }.orEmpty()
            out += listOf(
                p.date.toString(), p.merchant, cat,
                DataExport.formatDecimal(p.amountCents, currency),
                DataExport.formatDecimal(p.refundedCents, currency),
                DataExport.formatDecimal((p.amountCents - p.refundedCents).coerceAtLeast(0L), currency),
                currency, p.paymentMethod, p.note,
            )
        }
        return out
    }

    private fun incomeRows(incomes: List<IncomeEntity>, currency: String): List<List<String>> {
        val out = ArrayList<List<String>>(incomes.size + 1)
        out += listOf("Date", "Title", "Category", "Frequency", "Amount", "Currency", "Account", "Note")
        for (i in incomes.sortedByDescending { it.date }) {
            out += listOf(
                i.date.toString(), i.title, i.category.label, i.frequency.label,
                DataExport.formatDecimal(i.amountCents, currency), currency, i.paymentMethod, i.note,
            )
        }
        return out
    }

    private fun debtRows(debts: List<DebtEntity>, currency: String): List<List<String>> {
        val out = ArrayList<List<String>>(debts.size + 1)
        out += listOf("Date", "Person", "Direction", "Reason", "Custom Reason", "Amount", "Cleared", "Remaining", "Currency", "Due Date", "Note")
        for (d in debts.sortedByDescending { it.date }) {
            out += listOf(
                d.date.toString(), d.personName, d.direction.label, d.reason.label, d.customReason,
                DataExport.formatDecimal(d.amountCents, currency),
                DataExport.formatDecimal(d.settledCents, currency),
                DataExport.formatDecimal(d.remainingCents, currency),
                currency, d.dueDate?.toString().orEmpty(), d.note,
            )
        }
        return out
    }

    private fun loanRows(loans: List<LoanEntity>, currency: String): List<List<String>> {
        val out = ArrayList<List<String>>(loans.size + 1)
        out += listOf("Name", "Lender", "Loan Amount", "Interest Rate %", "Term Years", "Term Months", "EMI", "Payment Date", "Months Cleared", "Remaining Principal", "Currency", "Note")
        for (l in loans) {
            val st = LoanMath.statement(l)
            out += listOf(
                l.name, l.lender,
                DataExport.formatDecimal(l.principalCents, currency),
                String.format(Locale.US, "%.2f", l.annualInterestRatePercent),
                l.termYears.toString(), l.termMonths.toString(),
                DataExport.formatDecimal(l.emiCents, currency),
                l.paymentDate.toString(), l.monthsCleared.toString(),
                DataExport.formatDecimal(st.remainingPrincipalCents, currency),
                currency, l.note,
            )
        }
        return out
    }

    private fun subscriptionRows(subs: List<SubscriptionEntity>, currency: String): List<List<String>> {
        val out = ArrayList<List<String>>(subs.size + 1)
        out += listOf("Name", "Amount", "Currency", "Cycle", "Next Due", "Status", "Payment Method", "Note")
        for (s in subs) {
            out += listOf(
                s.name, DataExport.formatDecimal(s.amountCents, currency), currency,
                "${s.cycleCount} ${s.cycleUnit.name}", s.nextDueDate.toString(), s.status.name, s.paymentMethod, s.note,
            )
        }
        return out
    }

    // ---------------------------------------------------------------- Minimal valid OOXML .xlsx writer

    private fun buildXlsxBytes(sheets: List<Pair<String, List<List<String>>>>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            fun put(path: String, content: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            // [Content_Types].xml
            val sheetOverrides = sheets.indices.joinToString("") { i ->
                """<Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
                    """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
                    """<Default Extension="xml" ContentType="application/xml"/>""" +
                    """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
                    sheetOverrides +
                    """</Types>""",
            )

            // _rels/.rels
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                    """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
                    """</Relationships>""",
            )

            // xl/workbook.xml
            val sheetDecls = sheets.mapIndexed { i, (name, _) ->
                """<sheet name="${xmlEsc(name.take(31))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>"""
            }.joinToString("")
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
                    """<sheets>$sheetDecls</sheets></workbook>""",
            )

            // xl/_rels/workbook.xml.rels
            val wbRels = sheets.indices.joinToString("") { i ->
                """<Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${i + 1}.xml"/>"""
            }
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">$wbRels</Relationships>""",
            )

            // xl/worksheets/sheetN.xml (inlineStr cells — readable by Excel, Sheets, LibreOffice, and Xlsx.kt)
            sheets.forEachIndexed { idx, (_, rows) ->
                val sb = StringBuilder()
                sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                rows.forEachIndexed { rIdx, row ->
                    val rNum = rIdx + 1
                    sb.append("""<row r="$rNum">""")
                    row.forEachIndexed { cIdx, cell ->
                        val ref = colRef(cIdx) + rNum
                        val safe = if (cell.startsWith("=") || cell.startsWith("+") || cell.startsWith("@")) "'$cell" else cell
                        sb.append("""<c r="$ref" t="inlineStr"><is><t>${xmlEsc(safe)}</t></is></c>""")
                    }
                    sb.append("</row>")
                }
                sb.append("</sheetData></worksheet>")
                put("xl/worksheets/sheet${idx + 1}.xml", sb.toString())
            }
        }
        return baos.toByteArray()
    }

    private fun colRef(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun xmlEsc(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> if (ch >= ' ' || ch == '\t' || ch == '\n' || ch == '\r') append(ch)
            }
        }
    }

    // ---------------------------------------------------------------- Row parsers

    private fun parsePurchaseRow(headers: List<String>, row: List<String>, currency: String): Pair<PurchaseEntity, String>? {
        val date = parseDate(col(headers, row, "date", "day", "time")) ?: LocalDate.now()
        val merchant = col(headers, row, "merchant", "payee", "title", "description", "name", "store").trim()
        val amount = parseMoneyCents(col(headers, row, "amount", "total", "spent", "value", "price"), currency) ?: return null
        if (amount <= 0L || merchant.isEmpty()) return null
        val categoryName = col(headers, row, "category", "cat", "group").removePrefix("'").trim()
        val refunded = parseMoneyCents(col(headers, row, "refunded", "refund"), currency)?.coerceIn(0L, amount) ?: 0L
        val method = col(headers, row, "payment method", "payment", "account", "card")
        val note = col(headers, row, "note", "notes", "memo", "remarks")
        return PurchaseEntity(
            merchant = merchant,
            amountCents = amount,
            refundedCents = refunded,
            date = date,
            paymentMethod = method,
            note = note,
            source = PurchaseSource.IMPORT,
        ) to categoryName
    }

    private fun parseIncomeRow(headers: List<String>, row: List<String>, currency: String): IncomeEntity? {
        val date = parseDate(col(headers, row, "date", "day")) ?: LocalDate.now()
        val title = col(headers, row, "title", "source", "name", "description").trim().ifEmpty { "Income" }
        val amount = parseMoneyCents(col(headers, row, "amount", "salary", "value", "total"), currency) ?: return null
        if (amount <= 0L) return null
        val catRaw = col(headers, row, "category", "type")
        val freqRaw = col(headers, row, "frequency", "repeat", "cycle")
        val account = col(headers, row, "account", "payment method", "bank")
        val note = col(headers, row, "note", "notes", "memo")
        return IncomeMath.sanitized(
            IncomeEntity(
                title = title,
                amountCents = amount,
                date = date,
                category = matchIncomeCategory(catRaw),
                frequency = matchIncomeFrequency(freqRaw),
                paymentMethod = account,
                note = note,
            )
        )
    }

    private fun parseDebtRow(headers: List<String>, row: List<String>, currency: String): DebtEntity? {
        val person = col(headers, row, "person", "name", "who", "friend").trim()
        val amount = parseMoneyCents(col(headers, row, "amount", "total", "principal"), currency) ?: return null
        if (person.isEmpty() || amount <= 0L) return null
        val dirRaw = col(headers, row, "direction", "type", "status").lowercase()
        val dir = if (dirRaw.contains("i owe") || dirRaw.contains("give") || dirRaw.contains("borrow")) DebtDirection.I_OWE else DebtDirection.OWED_TO_ME
        val cleared = parseMoneyCents(col(headers, row, "cleared", "settled", "paid"), currency)?.coerceIn(0L, amount) ?: 0L
        val reasonRaw = col(headers, row, "reason", "category")
        val customReason = col(headers, row, "custom reason", "specific reason")
        val date = parseDate(col(headers, row, "date")) ?: LocalDate.now()
        val dueDate = parseDate(col(headers, row, "due date", "due"))
        val note = col(headers, row, "note", "notes", "memo")
        val matchedReason = matchDebtReason(reasonRaw)
        return DebtLedger.sanitized(
            DebtEntity(
                personName = person,
                direction = dir,
                amountCents = amount,
                settledCents = cleared,
                reason = matchedReason,
                customReason = customReason.ifBlank { if (matchedReason == DebtReason.OTHER && reasonRaw.isNotBlank() && !reasonRaw.equals("other", true)) reasonRaw else "" },
                date = date,
                dueDate = dueDate,
                note = note,
            )
        )
    }

    private fun parseLoanRow(headers: List<String>, row: List<String>, currency: String): LoanEntity? {
        val name = col(headers, row, "name", "loan", "title").trim()
        val principal = parseMoneyCents(col(headers, row, "loan amount", "principal", "amount"), currency) ?: return null
        if (name.isEmpty() || principal <= 0L) return null
        val lender = col(headers, row, "lender", "bank")
        val rate = col(headers, row, "interest rate %", "interest rate", "rate", "interest").replace("%", "").trim().toDoubleOrNull() ?: 0.0
        val years = col(headers, row, "term years", "years").toIntOrNull() ?: 0
        val months = col(headers, row, "term months", "months").toIntOrNull() ?: if (years == 0) 12 else 0
        val emi = parseMoneyCents(col(headers, row, "emi", "monthly emi"), currency) ?: 0L
        val payDate = parseDate(col(headers, row, "payment date", "start date", "date")) ?: LocalDate.now()
        val cleared = col(headers, row, "months cleared", "cleared months", "paid months").filter(Char::isDigit).toIntOrNull() ?: 0
        val note = col(headers, row, "note", "notes")
        return LoanMath.sanitized(
            LoanEntity(
                name = name,
                lender = lender,
                principalCents = principal,
                annualInterestRatePercent = rate,
                termYears = years,
                termMonths = months,
                emiCents = emi,
                paymentDate = payDate,
                monthsCleared = cleared,
                note = note,
            )
        )
    }

    private fun parseUnifiedPurchase(r: List<String>, currency: String): Pair<PurchaseEntity, String>? {
        val merchant = r.cell(2).trim()
        val amt = parseMoneyCents(r.cell(5), currency) ?: return null
        if (merchant.isEmpty() || amt <= 0L) return null
        val categoryName = r.cell(3).removePrefix("'").trim()
        val refunded = parseMoneyCents(r.cell(6), currency)?.coerceIn(0L, amt) ?: 0L
        return PurchaseEntity(
            merchant = merchant,
            amountCents = amt,
            refundedCents = refunded,
            date = parseDate(r.cell(1)) ?: LocalDate.now(),
            paymentMethod = r.cell(10),
            note = r.cell(11),
            source = PurchaseSource.IMPORT,
        ) to categoryName
    }

    private fun parseUnifiedIncome(r: List<String>, currency: String): IncomeEntity? {
        val amt = parseMoneyCents(r.cell(5), currency) ?: return null
        if (amt <= 0L) return null
        return IncomeMath.sanitized(
            IncomeEntity(
                title = r.cell(2).ifBlank { "Income" },
                amountCents = amt,
                date = parseDate(r.cell(1)) ?: LocalDate.now(),
                category = matchIncomeCategory(r.cell(3)),
                frequency = matchIncomeFrequency(r.cell(4)),
                paymentMethod = r.cell(10),
                note = r.cell(11),
            )
        )
    }

    private fun parseUnifiedDebt(r: List<String>, currency: String): DebtEntity? {
        val person = r.cell(2).trim()
        val amt = parseMoneyCents(r.cell(5), currency) ?: return null
        if (person.isEmpty() || amt <= 0L) return null
        val dirRaw = r.cell(4).lowercase()
        val dir = if (dirRaw.contains("i owe") || dirRaw.contains("give") || dirRaw.contains("borrow")) DebtDirection.I_OWE else DebtDirection.OWED_TO_ME
        val cleared = parseMoneyCents(r.cell(6), currency)?.coerceIn(0L, amt) ?: 0L
        val reasonRaw = r.cell(3)
        val matched = matchDebtReason(reasonRaw)
        return DebtLedger.sanitized(
            DebtEntity(
                personName = person,
                direction = dir,
                amountCents = amt,
                settledCents = cleared,
                reason = matched,
                customReason = if (matched == DebtReason.OTHER && reasonRaw.isNotBlank()) reasonRaw else "",
                date = parseDate(r.cell(1)) ?: LocalDate.now(),
                dueDate = parseDate(r.cell(8)),
                note = r.cell(11),
            )
        )
    }

    private fun parseUnifiedLoan(r: List<String>, currency: String): LoanEntity? {
        val name = r.cell(2).trim()
        val principal = parseMoneyCents(r.cell(5), currency) ?: return null
        if (name.isEmpty() || principal <= 0L) return null
        val rate = r.cell(3).replace("%", "").trim().toDoubleOrNull() ?: 0.0
        val termParts = Regex("""(\d+)y\s*(\d+)m""").find(r.cell(4))
        val years = termParts?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val months = termParts?.groupValues?.get(2)?.toIntOrNull() ?: 12
        val emi = parseMoneyCents(r.cell(6), currency) ?: 0L
        val cleared = r.cell(8).substringBefore("/").filter(Char::isDigit).toIntOrNull() ?: 0
        return LoanMath.sanitized(
            LoanEntity(
                name = name,
                lender = r.cell(10),
                principalCents = principal,
                annualInterestRatePercent = rate,
                termYears = years,
                termMonths = months,
                emiCents = emi,
                paymentDate = parseDate(r.cell(1)) ?: LocalDate.now(),
                monthsCleared = cleared,
                note = r.cell(11),
            )
        )
    }

    // ---------------------------------------------------------------- Helpers

    private fun List<String>.cell(i: Int): String = getOrNull(i)?.trim().orEmpty()

    private fun col(headers: List<String>, row: List<String>, vararg names: String): String {
        for (n in names) {
            val idx = headers.indexOfFirst { it == n || it.contains(n) }
            if (idx >= 0 && idx < row.size) return row[idx].trim()
        }
        return ""
    }

    private fun parseMoneyCents(raw: String, currencyCode: String): Long? {
        val cleaned = raw.trim().removePrefix("'").replace(Regex("""[^\d.\-]"""), "")
        if (cleaned.isEmpty()) return null
        val v = cleaned.toDoubleOrNull() ?: return null
        val decimals = Currencies.fractionDigits(currencyCode)
        val scale = Math.pow(10.0, decimals.toDouble())
        return (v * scale).roundToLong()
    }

    private val dateFormats = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("dd/MM/yyyy"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy"),
        DateTimeFormatter.ofPattern("MM/dd/yyyy"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd"),
    )

    private fun parseDate(raw: String): LocalDate? {
        val s = raw.trim().removePrefix("'")
        if (s.isEmpty()) return null
        // Excel serial day number (1900 epoch)
        s.toLongOrNull()?.takeIf { it in 20_000L..80_000L }?.let { serial ->
            return LocalDate.of(1899, 12, 30).plusDays(serial)
        }
        for (fmt in dateFormats) {
            runCatching { return LocalDate.parse(s, fmt) }
        }
        return null
    }

    private fun matchIncomeCategory(raw: String): IncomeCategory =
        IncomeCategory.entries.firstOrNull { it.name.equals(raw, true) || it.label.equals(raw, true) }
            ?: if (raw.contains("sal", true)) IncomeCategory.SALARY else IncomeCategory.OTHER

    private fun matchIncomeFrequency(raw: String): IncomeFrequency =
        IncomeFrequency.entries.firstOrNull { it.name.equals(raw, true) || it.label.equals(raw, true) }
            ?: IncomeFrequency.ONE_TIME

    private fun matchDebtReason(raw: String): DebtReason =
        DebtReason.entries.firstOrNull { it.name.equals(raw, true) || it.label.equals(raw, true) || raw.contains(it.label.substringBefore(" "), true) }
            ?: DebtReason.OTHER

    /** RFC 4180 CSV parser supporting quoted fields, escaped quotes, and CRLF/LF newlines. */
    internal fun parseCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    row += field.toString()
                    field.setLength(0)
                }
                ch == '\r' || ch == '\n' -> {
                    if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row += field.toString()
                    field.setLength(0)
                    if (row.any { it.isNotBlank() }) rows += row
                    row = ArrayList()
                }
                else -> field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            if (row.any { it.isNotBlank() }) rows += row
        }
        return rows
    }
}
