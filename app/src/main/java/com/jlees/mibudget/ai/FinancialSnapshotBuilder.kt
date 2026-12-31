package com.jlees.mibudget.ai

import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.IncomeFrequency
import com.jlees.mibudget.data.db.LoanEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.displayName
import com.jlees.mibudget.data.db.isLive
import com.jlees.mibudget.data.db.isSettled
import com.jlees.mibudget.data.db.monthlyCents
import com.jlees.mibudget.data.db.remainingCents
import com.jlees.mibudget.data.db.spentCents
import com.jlees.mibudget.data.db.typeLabel
import com.jlees.mibudget.domain.LoanMath
import com.jlees.mibudget.domain.Money
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToLong

/**
 * Pure function that converts the user's MoneyMap records into a rich, transaction-level summary
 * for the AI Financial Advisor so it can answer exact date-range questions (e.g., "last week",
 * "this month", "which merchant cost the most") with exact numbers instead of generic advice.
 */
object FinancialSnapshotBuilder {

    fun build(
        purchases: List<PurchaseEntity>,
        incomes: List<IncomeEntity>,
        loans: List<LoanEntity>,
        debts: List<DebtEntity>,
        subscriptions: List<SubscriptionEntity>,
        categories: List<CategoryEntity>,
        paymentMethods: List<PaymentMethodEntity>,
        today: LocalDate = LocalDate.now(),
    ): String {
        val sb = StringBuilder()
        val curMonth = YearMonth.from(today)
        val prevMonth = curMonth.minusMonths(1)
        val last7Start = today.minusDays(6)          // inclusive: today + previous 6 days = 7 days
        val prev7Start = today.minusDays(13)
        val prev7End = today.minusDays(7)
        val last30Start = today.minusDays(29)
        val ninetyDaysAgo = today.minusDays(89)
        val catById = categories.associateBy { it.id }
        val methodById = paymentMethods.associateBy { it.id }

        val activePurchases = purchases
            .filter { it.deletedAt == null && it.spentCents > 0L }
            .sortedByDescending { it.date }

        val last7Purchases = activePurchases.filter { !it.date.isBefore(last7Start) && !it.date.isAfter(today) }
        val prev7Purchases = activePurchases.filter { !it.date.isBefore(prev7Start) && !it.date.isAfter(prev7End) }
        val last30Purchases = activePurchases.filter { !it.date.isBefore(last30Start) && !it.date.isAfter(today) }

        val last7Spend = last7Purchases.sumOf { it.spentCents }
        val prev7Spend = prev7Purchases.sumOf { it.spentCents }
        val thisMonthSpend = activePurchases.filter { YearMonth.from(it.date) == curMonth }.sumOf { it.spentCents }
        val prevMonthSpend = activePurchases.filter { YearMonth.from(it.date) == prevMonth }.sumOf { it.spentCents }
        val last30Spend = last30Purchases.sumOf { it.spentCents }
        val last90Spend = activePurchases.filter { !it.date.isBefore(ninetyDaysAgo) }.sumOf { it.spentCents }
        val avgMonthlySpend90 = if (last90Spend > 0L) last90Spend / 3L else thisMonthSpend

        // Income summary
        val recurringMonthlyIncome = incomes.filter { it.frequency != IncomeFrequency.ONE_TIME }
            .sumOf { (it.amountCents * it.frequency.perMonth).roundToLong() }
        val thisMonthIncomeActual = incomes.filter { YearMonth.from(it.date) == curMonth }.sumOf { it.amountCents }
        val last30IncomeActual = incomes.filter { !it.date.isBefore(last30Start) }.sumOf { it.amountCents }
        val estimatedMonthlyIncome = maxOf(recurringMonthlyIncome, thisMonthIncomeActual)

        // Loans summary
        val loanStatements = loans.map { LoanMath.statement(it, today) }.filterNot { it.isPaidOff }
            .sortedByDescending { it.loan.annualInterestRatePercent }
        val totalMonthlyEmi = loanStatements.sumOf { if (it.loan.emiCents > 0L) it.loan.emiCents else it.formulaEmiCents }
        val totalRemainingPrincipal = loanStatements.sumOf { it.remainingPrincipalCents }
        val totalRemainingInterest = loanStatements.sumOf { it.estimatedRemainingInterestCents }

        // Subscriptions summary
        val liveSubs = subscriptions.filter { it.deletedAt == null && it.isLive }
        val monthlySubs = liveSubs.sumOf { it.monthlyCents }

        // Debts summary
        val openOwedToMeList = debts.filter { !it.isSettled && it.direction == DebtDirection.OWED_TO_ME }
        val openIOweList = debts.filter { !it.isSettled && it.direction == DebtDirection.I_OWE }
        val openOwedToMe = openOwedToMeList.sumOf { it.remainingCents }
        val openIOwe = openIOweList.sumOf { it.remainingCents }

        sb.appendLine("=== MONEY MAP FINANCIAL SNAPSHOT (Today: $today, Currency: ${Money.currencyCode}) ===")
        sb.appendLine("TOTAL RECORDS: ${activePurchases.size} purchases, ${incomes.size} incomes, ${loanStatements.size} active loans, ${liveSubs.size} active subscriptions, ${openOwedToMeList.size + openIOweList.size} open borrows/lends")
        sb.appendLine("LAST 7 DAYS ($last7Start to $today): ${fmt(last7Spend)} across ${last7Purchases.size} txns (Previous 7 days $prev7Start to $prev7End: ${fmt(prev7Spend)} across ${prev7Purchases.size} txns)")
        sb.appendLine("LAST 30 DAYS ($last30Start to $today): ${fmt(last30Spend)} across ${last30Purchases.size} txns (Income logged in last 30 days: ${fmt(last30IncomeActual)})")
        sb.appendLine("THIS MONTH ($curMonth): Spent ${fmt(thisMonthSpend)} | Income logged ${fmt(thisMonthIncomeActual)} | Last Month ($prevMonth) Spent: ${fmt(prevMonthSpend)}")
        sb.appendLine("ESTIMATED MONTHLY BASE: Income ${fmt(estimatedMonthlyIncome)} (Recurring: ${fmt(recurringMonthlyIncome)}) | 90-Day Avg Spend: ${fmt(avgMonthlySpend90)} | Monthly EMIs: ${fmt(totalMonthlyEmi)} | Subscriptions/mo: ${fmt(monthlySubs)}")
        sb.appendLine("TOTAL REMAINING LOAN PRINCIPAL: ${fmt(totalRemainingPrincipal)} | Est. Remaining Loan Interest: ${fmt(totalRemainingInterest)}")
        sb.appendLine("BORROWS/LENDS: Owed to Me ${fmt(openOwedToMe)} | I Owe ${fmt(openIOwe)}")

        if (estimatedMonthlyIncome > 0L) {
            val dtiPct = (totalMonthlyEmi.toDouble() / estimatedMonthlyIncome * 100.0)
            val surplus = estimatedMonthlyIncome - (avgMonthlySpend90 + totalMonthlyEmi)
            val savingsRate = (surplus.toDouble() / estimatedMonthlyIncome * 100.0)
            sb.appendLine("EMI-to-Income Ratio: ${"%.1f".format(dtiPct)}% | Est. Monthly Surplus: ${fmt(surplus)} (${"%.1f".format(savingsRate)}% savings rate)")
        }

        // Exact daily breakdown for the last 14 days
        sb.appendLine("\n--- DAILY SPENDING (last 14 days) ---")
        val last14ByDay = activePurchases
            .filter { !it.date.isBefore(prev7Start) && !it.date.isAfter(today) }
            .groupBy { it.date }
        for (i in 0..13) {
            val d = today.minusDays(i.toLong())
            val dayList = last14ByDay[d].orEmpty()
            val dayTotal = dayList.sumOf { it.spentCents }
            if (dayTotal > 0L || i < 7) {
                sb.appendLine("- $d (${d.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}): ${fmt(dayTotal)} (${dayList.size} txns)")
            }
        }

        // Exact transactions for the last 7 days
        sb.appendLine("\n--- EXACT TRANSACTIONS: LAST 7 DAYS ($last7Start to $today) ---")
        if (last7Purchases.isEmpty()) {
            sb.appendLine("(No purchases recorded in the last 7 days)")
        } else {
            last7Purchases.take(50).forEach { p ->
                val cat = catById[p.categoryId]?.name ?: "Uncategorized"
                val pm = p.paymentMethodId?.let { methodById[it]?.displayName } ?: p.paymentMethod.ifBlank { "" }
                val pmStr = if (pm.isNotBlank()) " via $pm" else ""
                sb.appendLine("- ${p.date} | ${p.merchant.ifBlank { "Purchase" }} | ${fmt(p.spentCents)} | $cat$pmStr")
            }
        }

        // Recent transactions (8 to 30 days ago)
        val older30 = last30Purchases.filter { it.date.isBefore(last7Start) }
        if (older30.isNotEmpty()) {
            sb.appendLine("\n--- EARLIER TRANSACTIONS: 8–30 DAYS AGO ---")
            older30.take(40).forEach { p ->
                val cat = catById[p.categoryId]?.name ?: "Uncategorized"
                sb.appendLine("- ${p.date} | ${p.merchant.ifBlank { "Purchase" }} | ${fmt(p.spentCents)} | $cat")
            }
        }

        // Income sources
        if (incomes.isNotEmpty()) {
            sb.appendLine("\n--- INCOME SOURCES ---")
            incomes.sortedByDescending { it.date }.take(20).forEach { inc ->
                sb.appendLine("- ${inc.date} | ${inc.title} (${inc.typeLabel}): ${fmt(inc.amountCents)} [${inc.frequency.label}]")
            }
        }

        // Loans (sorted highest interest rate first for avalanche clarity)
        if (loanStatements.isNotEmpty()) {
            sb.appendLine("\n--- ACTIVE LOANS (sorted highest interest rate first) ---")
            loanStatements.forEach { st ->
                val l = st.loan
                val emi = if (l.emiCents > 0L) l.emiCents else st.formulaEmiCents
                sb.appendLine(
                    "- ${l.name}" +
                        (if (l.lender.isNotBlank()) " (${l.lender})" else "") +
                        ": Remaining ${fmt(st.remainingPrincipalCents)} of ${fmt(l.principalCents)}, " +
                        "Rate ${"%.2f".format(l.annualInterestRatePercent)}% p.a., " +
                        "EMI ${fmt(emi)}/mo, " +
                        "${st.remainingMonths}/${st.totalTermMonths} months left, " +
                        "Next due ${st.nextPaymentDate ?: "N/A"}, " +
                        "Est. remaining interest ${fmt(st.estimatedRemainingInterestCents)}"
                )
            }
        }

        // Category spend breakdown (last 30 days & 90 days)
        val spendByCat30 = last30Purchases
            .groupBy { catById[it.categoryId]?.name ?: "Uncategorized" }
            .mapValues { (_, list) -> list.sumOf { it.spentCents } }
            .entries.sortedByDescending { it.value }
        if (spendByCat30.isNotEmpty()) {
            sb.appendLine("\n--- SPENDING BY CATEGORY (last 30 days) ---")
            spendByCat30.take(12).forEach { (cat, amt) ->
                sb.appendLine("- $cat: ${fmt(amt)}")
            }
        }

        val topMerchants = last30Purchases
            .groupBy { it.merchant.ifBlank { "Unknown" } }
            .mapValues { (_, list) -> list.size to list.sumOf { it.spentCents } }
            .entries.sortedByDescending { it.value.second }
        if (topMerchants.isNotEmpty()) {
            sb.appendLine("\n--- TOP MERCHANTS (last 30 days) ---")
            topMerchants.take(10).forEach { (name, pair) ->
                sb.appendLine("- $name: ${fmt(pair.second)} (${pair.first} txns)")
            }
        }

        // Active subscriptions
        if (liveSubs.isNotEmpty()) {
            sb.appendLine("\n--- ACTIVE SUBSCRIPTIONS ---")
            liveSubs.sortedByDescending { it.monthlyCents }.take(15).forEach { sub ->
                sb.appendLine("- ${sub.name}: ${fmt(sub.amountCents)} per ${sub.cycleCount} ${sub.cycleUnit.name.lowercase()} (~${fmt(sub.monthlyCents)}/mo), next due ${sub.nextDueDate}")
            }
        }

        // Open borrows / lends
        if (openOwedToMeList.isNotEmpty() || openIOweList.isNotEmpty()) {
            sb.appendLine("\n--- OPEN BORROWS & LENDS ---")
            (openIOweList + openOwedToMeList).take(15).forEach { d ->
                sb.appendLine("- ${d.direction.label} | ${d.personName}: ${fmt(d.remainingCents)} remaining (since ${d.date})")
            }
        }

        // Payment methods / Cards / Bank Accounts
        if (paymentMethods.isNotEmpty()) {
            val spendByMethodId = activePurchases.filter { YearMonth.from(it.date) == curMonth }
                .filter { it.paymentMethodId != null }
                .groupBy { it.paymentMethodId!! }
                .mapValues { (_, list) -> list.sumOf { it.spentCents } }
            sb.appendLine("\n--- BANK ACCOUNTS & CARDS ---")
            paymentMethods.filterNot { it.archived }.forEach { pm ->
                val used = spendByMethodId[pm.id] ?: 0L
                val limitStr = pm.monthlyLimitCents?.let { " / Limit ${fmt(it)}" } ?: ""
                sb.appendLine("- ${pm.displayName}: ${fmt(used)} spent this month$limitStr")
            }
        }

        return sb.toString()
    }

    private fun fmt(cents: Long): String = Money.format(cents)
}
