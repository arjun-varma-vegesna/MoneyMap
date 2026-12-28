// Period-end budget forecasting, safe-to-spend daily allowance, and deduplicated threshold alerts.
// Pure Kotlin (zero Android dependencies) — reusable by any budgeting app.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.SubscriptionEntity
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class BudgetHealth {
    /** Under budget and projected to finish within the limit. */
    ON_TRACK,
    /** Spending faster than time elapsed, though still projected near/under budget. */
    AHEAD_OF_PACE,
    /** Currently under budget, but current burn rate + scheduled renewals project going over. */
    PROJECTED_OVER,
    /** Already over the budget limit. */
    OVER_BUDGET,
}

/** Forecast for a single budgeted category over its active [BudgetStatus.range]. */
data class BudgetProjection(
    val status: BudgetStatus,
    /** Upcoming scheduled subscription charges in this category remaining in the period (after today). */
    val scheduledRemainingCents: Long,
    /** Estimated total spending by the end of the period. */
    val projectedCents: Long,
    /** Safe discretionary spend per remaining day (after reserving [scheduledRemainingCents]). */
    val safeDailyCents: Long,
    /** Calendar days remaining in the period, including today (at least 1 when today <= range.end). */
    val daysRemaining: Int,
    val health: BudgetHealth,
) {
    /** Projected overrun above the budget (0 if projected to finish on or under budget). */
    val projectedOverCents: Long get() = (projectedCents - status.budgetCents).coerceAtLeast(0L)
}

/** A budget threshold crossing ready to be delivered as a local notification or in-app banner. */
data class BudgetAlert(
    val categoryId: String,
    val categoryName: String,
    /** Threshold percentage crossed (e.g. 80 or 100). */
    val levelPct: Int,
    val spentCents: Long,
    val budgetCents: Long,
    val periodStart: LocalDate,
    /** Deduplication key scoped to category + period start + threshold level. */
    val key: String,
)

object BudgetForecast {
    /**
     * Projects period-end spending for [status], incorporating upcoming scheduled renewals from [subscriptions].
     *
     * To avoid noisy day-1 extrapolation spikes (e.g. rent paid on the 1st of the month), linear run-rate
     * extrapolation only activates once at least 15% of the period has elapsed (and at least 2 days in); before then
     * the projection is `spentCents + scheduledRemainingCents`.
     *
     * Pass [discretionarySpentCents] (spending excluding auto-logged subscriptions) when available for an even
     * cleaner burn-rate estimate that doesn't linearly multiply one-off subscription bills.
     */
    fun project(
        status: BudgetStatus,
        subscriptions: List<SubscriptionEntity>,
        tree: CategoryTree,
        discretionarySpentCents: Long? = null,
    ): BudgetProjection {
        val today = status.today
        val range = status.range
        val totalDays = range.days.coerceAtLeast(1L)
        val daysElapsed = (ChronoUnit.DAYS.between(range.start, today) + 1L).coerceIn(1L, totalDays)
        val daysRemaining = (ChronoUnit.DAYS.between(today, range.end) + 1L).coerceAtLeast(0L).toInt()

        val subtree = tree.subtreeIds(status.category.id)
        val scheduledRemaining = if (today.isBefore(range.end)) {
            val restOfPeriod = DateRange(today.plusDays(1), range.end)
            val catSubs = subscriptions.filter { it.categoryId in subtree }
            Renewals.byDate(catSubs, restOfPeriod, today).values.sumOf { list -> list.sumOf { it.amountCents } }
        } else 0L

        val floorProjection = status.spentCents.coerceAtLeast(0L) + scheduledRemaining
        val remainingDaysAfterToday = (totalDays - daysElapsed).coerceAtLeast(0L)
        val extrapolated = if (daysElapsed >= 2L && status.elapsed >= 0.15f && remainingDaysAfterToday > 0L) {
            val burnBase = (discretionarySpentCents ?: status.spentCents).coerceAtLeast(0L)
            val dailyBurn = burnBase.toDouble() / daysElapsed.toDouble()
            val projectedExtra = Math.round(dailyBurn * remainingDaysAfterToday.toDouble())
            status.spentCents.coerceAtLeast(0L) + projectedExtra + scheduledRemaining
        } else floorProjection

        val projected = maxOf(floorProjection, extrapolated)
        val availableAfterBills = (status.remaining - scheduledRemaining).coerceAtLeast(0L)
        val safeDaily = if (daysRemaining > 0) availableAfterBills / daysRemaining.toLong() else 0L

        val health = when {
            status.over -> BudgetHealth.OVER_BUDGET
            status.budgetCents > 0L && projected > status.budgetCents -> BudgetHealth.PROJECTED_OVER
            status.aheadOfPace -> BudgetHealth.AHEAD_OF_PACE
            else -> BudgetHealth.ON_TRACK
        }

        return BudgetProjection(
            status = status,
            scheduledRemainingCents = scheduledRemaining,
            projectedCents = projected,
            safeDailyCents = safeDaily,
            daysRemaining = daysRemaining,
            health = health,
        )
    }

    /**
     * Evaluates active [statuses] against [thresholdPct] (e.g. 80%) and 100%, returning only alerts not yet present
     * in [alreadySent]. When a budget crosses straight to >= 100%, only the 100% alert is emitted (no double-buzz).
     */
    fun dueAlerts(
        statuses: List<BudgetStatus>,
        thresholdPct: Int,
        alreadySent: Set<String>,
    ): List<BudgetAlert> {
        val clampedThreshold = thresholdPct.coerceIn(50, 100)
        val alerts = ArrayList<BudgetAlert>()
        for (s in statuses) {
            if (s.budgetCents <= 0L || s.spentCents <= 0L) continue
            val pct = ((s.spentCents.toDouble() / s.budgetCents.toDouble()) * 100.0).toInt()
            val level = when {
                s.spentCents >= s.budgetCents -> 100
                clampedThreshold < 100 && pct >= clampedThreshold -> clampedThreshold
                else -> continue
            }
            val key = "budget:${s.category.id}:${s.range.start}:$level"
            if (key in alreadySent) continue
            alerts += BudgetAlert(
                categoryId = s.category.id,
                categoryName = s.category.name,
                levelPct = level,
                spentCents = s.spentCents,
                budgetCents = s.budgetCents,
                periodStart = s.range.start,
                key = key,
            )
        }
        return alerts.sortedByDescending { it.levelPct }
    }
}
