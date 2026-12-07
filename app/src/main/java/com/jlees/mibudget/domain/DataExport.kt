// Safe, universal data export for budgeting apps: RFC 4180 CSV with formula-injection protection (CWE-1236),
// Quicken Interchange Format (QIF) for YNAB / Actual Budget / GnuCash / Firefly III, and portable JSON ledger.
// Pure Kotlin (zero Android dependencies) so other budgeting apps can reuse this directly.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.fullyRefunded
import com.jlees.mibudget.data.db.isRefunded
import com.jlees.mibudget.data.db.spentCents
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

object DataExport {
    private val qifDate = DateTimeFormatter.ofPattern("MM/dd/yyyy")
    private val json = Json { prettyPrint = true; encodeDefaults = true }
    private val filenameUnsafe = Regex("""[^A-Za-z0-9._-]+""")

    /**
     * Formula triggers in Excel, LibreOffice Calc, and Google Sheets (CWE-1236).
     * Even leading whitespace before `=`, `+`, `-`, `@` can be interpreted as a formula by some importers.
     */
    private fun isFormulaTrigger(c: Char): Boolean = c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r'

    /**
     * Neutralizes CSV / spreadsheet formula injection on untrusted text cells (merchant names, notes, categories)
     * by prefixing dangerous leading characters with a single quote (`'`), while leaving normal text untouched.
     */
    fun sanitizeCsvCell(value: String): String {
        if (value.isEmpty()) return value
        val first = value[0]
        val firstNonWs = value.firstOrNull { it != ' ' }
        return if (isFormulaTrigger(first) || (firstNonWs != null && isFormulaTrigger(firstNonWs))) {
            "'$value"
        } else value
    }

    /** Formats a single cell according to RFC 4180 (quotes cells with commas, quotes, CR, or LF). */
    fun escapeCsvField(value: String, neutralizeFormulas: Boolean = true): String {
        val safe = if (neutralizeFormulas) sanitizeCsvCell(value) else value
        val needsQuotes = safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (!needsQuotes) safe else '"' + safe.replace("\"", "\"\"") + '"'
    }

    /** Formats minor units (stored in cents / 100ths) as a clean locale-independent decimal string. */
    fun formatDecimal(cents: Long, currencyCode: String = Money.currencyCode): String {
        val digits = Currencies.fractionDigits(currencyCode)
        return if (digits == 0) (cents / 100L).toString()
        else BigDecimal.valueOf(cents, 2).toPlainString()
    }

    /**
     * Exports [purchases] to RFC 4180 CSV with formula-injection protection and optional UTF-8 BOM (for Excel).
     *
     * Sign convention matches universal budgeting apps (YNAB, Actual Budget, Monarch, Firefly III, and mi. Budget's
     * own statement importer): `Amount` is negative for expenses (outflow) and positive for standalone refunds (inflow).
     */
    fun toCsv(
        purchases: List<PurchaseEntity>,
        tree: CategoryTree,
        currencyCode: String = Money.currencyCode,
        includeBom: Boolean = true,
    ): String = buildString {
        if (includeBom) append('\uFEFF')
        append("Date,Merchant,Type,Amount,Refunded,NetSpent,Currency,Category,PaymentMethod,Source,Note\r\n")
        val sorted = purchases.sortedWith(compareByDescending<PurchaseEntity> { it.date }.thenByDescending { it.createdAt })
        for (p in sorted) {
            val type = when {
                p.amountCents < 0L -> "Refund"
                p.fullyRefunded -> "Refunded"
                p.isRefunded -> "Partial Refund"
                else -> "Expense"
            }
            // Cashflow sign: purchase = negative outflow; standalone refund (amountCents < 0) = positive inflow.
            val cashflowCents = -p.amountCents
            val categoryPath = p.categoryId?.let { tree.pathLabel(it).ifBlank { tree.byId[it]?.name } }.orEmpty()
            val row = listOf(
                escapeCsvField(p.date.toString(), neutralizeFormulas = false),
                escapeCsvField(p.merchant),
                escapeCsvField(type, neutralizeFormulas = false),
                escapeCsvField(formatDecimal(cashflowCents, currencyCode), neutralizeFormulas = false),
                escapeCsvField(formatDecimal(p.refundedCents, currencyCode), neutralizeFormulas = false),
                escapeCsvField(formatDecimal(p.spentCents, currencyCode), neutralizeFormulas = false),
                escapeCsvField(currencyCode, neutralizeFormulas = false),
                escapeCsvField(categoryPath),
                escapeCsvField(p.paymentMethod),
                escapeCsvField(p.source.name, neutralizeFormulas = false),
                escapeCsvField(p.note),
            )
            append(row.joinToString(","))
            append("\r\n")
        }
    }

    /** Sanitizes a QIF single-line field so embedded newlines can never inject bogus QIF commands or record breaks (`^`). */
    private fun cleanQifLine(value: String): String =
        value.replace('\r', ' ').replace('\n', ' ').trim()

    /**
     * Exports [purchases] to Quicken Interchange Format (QIF), directly importable by YNAB, Actual Budget, GnuCash,
     * Firefly III, KMyMoney, and mi. Budget itself.
     *
     * Purchases with partial or full refunds emit both the original outflow and a matching positive refund entry on
     * `refundedOn` (or the purchase date) so bank reconciliation and net balances both stay accurate.
     */
    fun toQif(
        purchases: List<PurchaseEntity>,
        tree: CategoryTree,
        currencyCode: String = Money.currencyCode,
        accountType: String = "Bank",
    ): String = buildString {
        append("!Type:").append(cleanQifLine(accountType).ifEmpty { "Bank" }).append('\n')
        val sorted = purchases.sortedWith(compareBy<PurchaseEntity> { it.date }.thenBy { it.createdAt })
        for (p in sorted) {
            val categoryPath = p.categoryId?.let {
                tree.path(it).joinToString(":") { c -> cleanQifLine(c.name) }
            }.orEmpty()
            val payee = cleanQifLine(p.merchant).ifEmpty { "Purchase" }
            val memo = buildList {
                if (p.note.isNotBlank()) add(cleanQifLine(p.note))
                if (p.paymentMethod.isNotBlank()) add(cleanQifLine(p.paymentMethod))
            }.joinToString(" | ")
            // Outflow is negative in QIF, inflow/refund is positive.
            val amountStr = formatDecimal(-p.amountCents, currencyCode)
            append('D').append(p.date.format(qifDate)).append('\n')
            append('T').append(amountStr).append('\n')
            append('P').append(payee).append('\n')
            if (categoryPath.isNotEmpty()) append('L').append(categoryPath).append('\n')
            if (memo.isNotEmpty()) append('M').append(memo).append('\n')
            append("^\n")

            if (p.amountCents > 0L && p.refundedCents > 0L) {
                val refundDate = p.refundedOn ?: p.date
                append('D').append(refundDate.format(qifDate)).append('\n')
                append('T').append(formatDecimal(p.refundedCents, currencyCode)).append('\n')
                append('P').append(payee).append('\n')
                if (categoryPath.isNotEmpty()) append('L').append(categoryPath).append('\n')
                append("MRefund").append(if (memo.isNotEmpty()) " | $memo" else "").append('\n')
                append("^\n")
            }
        }
    }

    @Serializable
    data class PortableLedger(
        val schemaVersion: Int = 1,
        val exportedAt: String,
        val currency: String,
        val categories: List<PortableCategory>,
        val paymentMethods: List<PortablePaymentMethod>,
        val transactions: List<PortableTransaction>,
        val subscriptions: List<PortableSubscription>,
    )

    @Serializable
    data class PortableCategory(
        val id: String,
        val name: String,
        val parentId: String? = null,
        val budgetAmount: String? = null,
        val budgetCents: Long? = null,
        val budgetPeriod: String,
    )

    @Serializable
    data class PortablePaymentMethod(
        val id: String,
        val name: String,
        val last4: String? = null,
        val archived: Boolean = false,
    )

    @Serializable
    data class PortableTransaction(
        val id: String,
        val date: String,
        val merchant: String,
        val amount: String,
        val amountCents: Long,
        val refunded: String,
        val refundedCents: Long,
        val refundedOn: String? = null,
        val netSpent: String,
        val netSpentCents: Long,
        val categoryId: String? = null,
        val categoryPath: String = "",
        val paymentMethod: String = "",
        val source: String,
        val subscriptionId: String? = null,
        val note: String = "",
    )

    @Serializable
    data class PortableSubscription(
        val id: String,
        val name: String,
        val amount: String,
        val amountCents: Long,
        val cycleUnit: String,
        val cycleCount: Int,
        val anchorDate: String,
        val nextDueDate: String,
        val status: String,
        val categoryId: String? = null,
        val paymentMethod: String = "",
        val note: String = "",
    )

    /** Exports a clean, self-describing JSON ledger with both exact minor units and formatted decimal strings. */
    fun toPortableJson(
        purchases: List<PurchaseEntity>,
        subscriptions: List<SubscriptionEntity>,
        categories: List<CategoryEntity>,
        paymentMethods: List<PaymentMethodEntity>,
        currencyCode: String = Money.currencyCode,
        exportedAt: Instant = Instant.now(),
    ): String {
        val tree = CategoryTree(categories)
        val ledger = PortableLedger(
            exportedAt = exportedAt.toString(),
            currency = currencyCode,
            categories = categories.map { c ->
                PortableCategory(
                    id = c.id,
                    name = c.name,
                    parentId = c.parentId,
                    budgetAmount = c.budgetCents?.let { formatDecimal(it, currencyCode) },
                    budgetCents = c.budgetCents,
                    budgetPeriod = c.budgetPeriod.name,
                )
            },
            paymentMethods = paymentMethods.map { m ->
                PortablePaymentMethod(id = m.id, name = m.name, last4 = m.last4, archived = m.archived)
            },
            transactions = purchases.sortedWith(compareByDescending<PurchaseEntity> { it.date }.thenByDescending { it.createdAt }).map { p ->
                PortableTransaction(
                    id = p.id,
                    date = p.date.toString(),
                    merchant = p.merchant,
                    amount = formatDecimal(-p.amountCents, currencyCode),
                    amountCents = p.amountCents,
                    refunded = formatDecimal(p.refundedCents, currencyCode),
                    refundedCents = p.refundedCents,
                    refundedOn = p.refundedOn?.toString(),
                    netSpent = formatDecimal(p.spentCents, currencyCode),
                    netSpentCents = p.spentCents,
                    categoryId = p.categoryId,
                    categoryPath = p.categoryId?.let { tree.pathLabel(it) }.orEmpty(),
                    paymentMethod = p.paymentMethod,
                    source = p.source.name,
                    subscriptionId = p.subscriptionId,
                    note = p.note,
                )
            },
            subscriptions = subscriptions.map { s ->
                PortableSubscription(
                    id = s.id,
                    name = s.name,
                    amount = formatDecimal(s.amountCents, currencyCode),
                    amountCents = s.amountCents,
                    cycleUnit = s.cycleUnit.name,
                    cycleCount = s.cycleCount,
                    anchorDate = s.anchorDate.toString(),
                    nextDueDate = s.nextDueDate.toString(),
                    status = s.status.name,
                    categoryId = s.categoryId,
                    paymentMethod = s.paymentMethod,
                    note = s.note,
                )
            },
        )
        return json.encodeToString(PortableLedger.serializer(), ledger)
    }

    /** Generates a clean, filesystem-safe filename like `mi-budget-2026-12-07.csv`. */
    fun suggestedFileName(ext: String, label: String? = null, today: LocalDate = LocalDate.now()): String {
        val cleanExt = ext.trim().trimStart('.').lowercase().replace(filenameUnsafe, "").ifEmpty { "txt" }
        val cleanLabel = label?.trim()?.lowercase()?.replace(filenameUnsafe, "-")?.trim('-')?.take(24).orEmpty()
        val stem = if (cleanLabel.isEmpty()) "mi-budget-$today" else "mi-budget-$cleanLabel-$today"
        return "$stem.$cleanExt"
    }
}
