// Pure on-device spending analytics: silent subscription price-change detection, unusual spend outlier spotting,
// and fair month-over-month category movers. Zero Android dependencies — reusable across any budgeting app.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.cycle
import com.jlees.mibudget.data.db.fullyRefunded
import com.jlees.mibudget.data.db.isLive
import com.jlees.mibudget.data.db.spentCents
import java.time.LocalDate
import kotlin.math.abs

/** A live subscription whose latest real-world charge (manual, scanned, SMS, or statement) differs from its stored price. */
data class SubscriptionPriceChange(
    val subscription: SubscriptionEntity,
    val observedCents: Long,
    val observedDate: LocalDate,
    /** Positive = price hike, negative = price drop. */
    val deltaCents: Long,
    /** Annualized impact of the price change in cents. */
    val yearlyDeltaCents: Long,
) {
    val isIncrease: Boolean get() = deltaCents > 0L
}

/** A purchase notably higher than the user's typical spending in the same category or merchant. */
data class SpendOutlier(
    val purchase: PurchaseEntity,
    val typicalCents: Long,
    val ratio: Double,
)

/** Month-over-month comparison for a top-level category up to the same day of the month. */
data class CategoryMover(
    val categoryId: String,
    val categoryName: String,
    val currentCents: Long,
    val previousCents: Long,
    val deltaCents: Long,
    /** Percentage change vs previous period, or null when previous spending was 0. */
    val deltaPercent: Int?,
)

object SpendingInsights {
    /**
     * Compares live [subscriptions] against recent non-auto-logged [purchases] (receipts, SMS, statements, manual)
     * within [lookbackDays] to catch silent subscription price hikes or drops.
     */
    fun detectPriceChanges(
        subscriptions: List<SubscriptionEntity>,
        purchases: List<PurchaseEntity>,
        today: LocalDate,
        lookbackDays: Long = 60L,
        wholeAmounts: Boolean = Money.wholeAmounts,
    ): List<SubscriptionPriceChange> {
        val cutoff = today.minusDays(lookbackDays.coerceAtLeast(1L))
        val minDeltaCents = if (wholeAmounts) 100L else 50L

        // Group recent real-world expense charges by normalized merchant name.
        val recentByMerchant = purchases
            .filter { p ->
                p.source != PurchaseSource.SUBSCRIPTION &&
                    p.amountCents > 0L &&
                    !p.fullyRefunded &&
                    !p.date.isBefore(cutoff) &&
                    !p.date.isAfter(today)
            }
            .groupBy { RecurringDetector.normalizeMerchant(it.merchant) }

        val changes = ArrayList<SubscriptionPriceChange>()
        for (sub in subscriptions) {
            if (!sub.isLive || sub.amountCents <= 0L) continue
            val key = RecurringDetector.normalizeMerchant(sub.name)
            if (key.length < 2) continue
            val matches = recentByMerchant[key].orEmpty()
            if (matches.isEmpty()) continue

            val latest = matches.maxWith(compareBy<PurchaseEntity> { it.date }.thenBy { it.createdAt })
            val observed = latest.amountCents
            val delta = observed - sub.amountCents
            val absDelta = abs(delta)
            // Ignore tiny rounding/FX pennies (< 2% or < minDeltaCents) and unrelated purchases (> 2x or < 0.5x).
            val ratio = observed.toDouble() / sub.amountCents.toDouble()
            if (absDelta < minDeltaCents) continue
            if (absDelta.toDouble() / sub.amountCents.toDouble() < 0.02) continue
            if (ratio < 0.50 || ratio > 2.0) continue

            val cycle = sub.cycle
            val yearlyDelta = cycle.yearlyCost(observed) - cycle.yearlyCost(sub.amountCents)
            changes += SubscriptionPriceChange(
                subscription = sub,
                observedCents = observed,
                observedDate = latest.date,
                deltaCents = delta,
                yearlyDeltaCents = yearlyDelta,
            )
        }
        return changes.sortedByDescending { abs(it.yearlyDeltaCents) }
    }

    /**
     * Spots unusually high expenses on or after [windowStart] compared to the historical median in the same category.
     * Requires at least [minHistoryCount] prior expenses in the category and a minimum excess over typical spend.
     */
    fun detectOutliers(
        purchases: List<PurchaseEntity>,
        windowStart: LocalDate,
        minHistoryCount: Int = 3,
        multiplier: Double = 2.5,
        minExcessCents: Long = 1_500L,
    ): List<SpendOutlier> {
        val valid = purchases.filter { it.spentCents > 0L && it.categoryId != null }
        val byCategory = valid.groupBy { it.categoryId!! }
        val outliers = ArrayList<SpendOutlier>()

        for ((_, list) in byCategory) {
            val recent = list.filter { !it.date.isBefore(windowStart) }
            if (recent.isEmpty()) continue
            for (p in recent) {
                val baseline = list.filter { it.id != p.id && !it.date.isAfter(p.date) }.map { it.spentCents }
                if (baseline.size < minHistoryCount) continue
                val typical = medianLong(baseline)
                if (typical <= 0L) continue
                val ratio = p.spentCents.toDouble() / typical.toDouble()
                if (ratio >= multiplier && (p.spentCents - typical) >= minExcessCents) {
                    outliers += SpendOutlier(purchase = p, typicalCents = typical, ratio = ratio)
                }
            }
        }
        return outliers.sortedByDescending { it.ratio }
    }

    /**
     * Compares current month-to-date spending per top-level category against the exact same point last month.
     * Useful for "Top Spending Movers" widgets and monthly reviews.
     */
    fun monthOverMonthMovers(
        tree: CategoryTree,
        purchases: List<PurchaseEntity>,
        today: LocalDate,
        limit: Int = 5,
    ): List<CategoryMover> {
        val curStart = today.withDayOfMonth(1)
        val curRange = DateRange(curStart, today)
        val prevStart = curStart.minusMonths(1)
        val prevEnd = minOf(prevStart.plusDays((today.dayOfMonth - 1).toLong()), curStart.minusDays(1))
        val prevRange = DateRange(prevStart, prevEnd)

        val roots = tree.children(null)
        val movers = ArrayList<CategoryMover>()
        for (root in roots) {
            val ids = tree.subtreeIds(root.id)
            var cur = 0L
            var prev = 0L
            for (p in purchases) {
                if (p.categoryId !in ids) continue
                if (p.date in curRange) cur += p.spentCents
                else if (p.date in prevRange) prev += p.spentCents
            }
            if (cur == 0L && prev == 0L) continue
            val delta = cur - prev
            if (delta == 0L) continue
            val pct = if (prev > 0L) Math.round((delta.toDouble() / prev.toDouble()) * 100.0).toInt() else null
            movers += CategoryMover(
                categoryId = root.id,
                categoryName = root.name,
                currentCents = cur,
                previousCents = prev,
                deltaCents = delta,
                deltaPercent = pct,
            )
        }
        return movers.sortedByDescending { abs(it.deltaCents) }.take(limit.coerceAtLeast(1))
    }

    private fun medianLong(values: List<Long>): Long {
        val s = values.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else s[m - 1] + (s[m] - s[m - 1]) / 2L
    }
}
