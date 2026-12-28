// Pure rules for the Income section (salary & other income). Completely independent of Spends/Purchases and Debts.
// Zero Android dependencies — reusable across any budgeting app.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.IncomeCategory
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.IncomeFrequency
import java.time.LocalDate
import java.time.YearMonth

/** Isolated summary for the Income section — never includes or offsets Spends or Borrows/Lends. */
data class IncomeSummary(
    val monthTotalCents: Long,
    val previousMonthTotalCents: Long,
    val yearTotalCents: Long,
    val allTimeTotalCents: Long,
    /** Estimated monthly recurring income based on latest entry per recurring title. */
    val recurringMonthlyEstimateCents: Long,
    /** Non-zero category breakdown for the selected scope, largest first. */
    val byCategory: List<Pair<IncomeCategory, Long>>,
    val count: Int,
) {
    /** Percent change vs previous month, or null when previous month had no income. */
    val monthDeltaPercent: Int?
        get() = if (previousMonthTotalCents <= 0L) null
        else Math.round(((monthTotalCents - previousMonthTotalCents).toDouble() / previousMonthTotalCents.toDouble()) * 100.0).toInt()
}

object IncomeMath {
    /**
     * Filters [incomes] by optional [month] (null = All Time), optional [category], and free-text [query].
     */
    fun filter(
        incomes: List<IncomeEntity>,
        month: YearMonth? = null,
        category: IncomeCategory? = null,
        query: String = "",
    ): List<IncomeEntity> {
        val q = query.trim().lowercase()
        return incomes.filter { item ->
            (month == null || YearMonth.from(item.date) == month) &&
                (category == null || item.category == category) &&
                (q.isEmpty() ||
                    item.title.lowercase().contains(q) ||
                    item.category.label.lowercase().contains(q) ||
                    item.paymentMethod.lowercase().contains(q) ||
                    item.note.lowercase().contains(q))
        }.sortedWith(compareByDescending<IncomeEntity> { it.date }.thenByDescending { it.createdAt })
    }

    /**
     * Computes summary totals for [month] (or all-time breakdown when [selectedMonthOnly] is false),
     * plus an estimated monthly recurring income from salary/recurring entries.
     */
    fun summarize(
        incomes: List<IncomeEntity>,
        month: YearMonth = YearMonth.now(),
        selectedMonthOnly: Boolean = true,
    ): IncomeSummary {
        val prevMonth = month.minusMonths(1)
        val inMonth = incomes.filter { YearMonth.from(it.date) == month }
        val inPrev = incomes.filter { YearMonth.from(it.date) == prevMonth }
        val inYear = incomes.filter { it.date.year == month.year }

        // Group recurring incomes by normalized title (taking the most recent amount for each recurring stream
        // so historical monthly paychecks aren't summed 12x into a fake monthly estimate).
        val recurringMonthly = incomes
            .filter { it.frequency != IncomeFrequency.ONE_TIME && it.amountCents > 0L }
            .groupBy { it.title.trim().lowercase() + "|" + it.category.name }
            .values
            .sumOf { stream ->
                val latest = stream.maxWith(compareBy<IncomeEntity> { it.date }.thenBy { it.createdAt })
                Math.round(latest.amountCents * latest.frequency.perMonth)
            }

        val scopeList = if (selectedMonthOnly) inMonth else incomes
        val breakdown = scopeList
            .groupBy { it.category }
            .map { (cat, items) -> cat to items.sumOf { it.amountCents.coerceAtLeast(0L) } }
            .filter { it.second > 0L }
            .sortedByDescending { it.second }

        return IncomeSummary(
            monthTotalCents = inMonth.sumOf { it.amountCents.coerceAtLeast(0L) },
            previousMonthTotalCents = inPrev.sumOf { it.amountCents.coerceAtLeast(0L) },
            yearTotalCents = inYear.sumOf { it.amountCents.coerceAtLeast(0L) },
            allTimeTotalCents = incomes.sumOf { it.amountCents.coerceAtLeast(0L) },
            recurringMonthlyEstimateCents = recurringMonthly,
            byCategory = breakdown,
            count = scopeList.size,
        )
    }

    /** Formula-safe RFC 4180 CSV export for incomes (reuses [DataExport] sanitization). */
    fun toCsv(
        incomes: List<IncomeEntity>,
        currencyCode: String = Money.currencyCode,
        includeBom: Boolean = true,
    ): String = buildString {
        if (includeBom) append('\uFEFF')
        append("Date,Title,Category,Frequency,Amount,Currency,Account,Note\r\n")
        val sorted = incomes.sortedWith(compareByDescending<IncomeEntity> { it.date }.thenByDescending { it.createdAt })
        for (i in sorted) {
            val row = listOf(
                DataExport.escapeCsvField(i.date.toString(), neutralizeFormulas = false),
                DataExport.escapeCsvField(i.title),
                DataExport.escapeCsvField(i.category.label, neutralizeFormulas = false),
                DataExport.escapeCsvField(i.frequency.label, neutralizeFormulas = false),
                DataExport.escapeCsvField(DataExport.formatDecimal(i.amountCents.coerceAtLeast(0L), currencyCode), neutralizeFormulas = false),
                DataExport.escapeCsvField(currencyCode, neutralizeFormulas = false),
                DataExport.escapeCsvField(i.paymentMethod),
                DataExport.escapeCsvField(i.note),
            )
            append(row.joinToString(","))
            append("\r\n")
        }
    }

    /** Creates a clean validated [IncomeEntity] (always positive amount, trimmed fields). */
    fun sanitized(entity: IncomeEntity): IncomeEntity = entity.copy(
        title = entity.title.trim().ifEmpty { entity.category.label },
        amountCents = entity.amountCents.coerceAtLeast(0L),
        paymentMethod = entity.paymentMethod.trim(),
        note = entity.note.trim(),
    )
}
