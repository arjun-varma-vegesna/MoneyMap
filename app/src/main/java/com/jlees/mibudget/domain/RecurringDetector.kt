// Pure on-device recurring-charge detector: analyzes purchase history to surface untracked subscriptions and bills
// (weekly, biweekly, monthly, quarterly, yearly) with cadence jitter tolerance and amount-consistency scoring.
// Zero Android dependencies — reusable across any budgeting app.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.fullyRefunded
import com.jlees.mibudget.data.db.isLive
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** A likely untracked recurring bill or subscription discovered from purchase history. */
data class RecurringCandidate(
    /** Normalized key used for deduplication and dismissal (e.g. "spotify"). */
    val merchantKey: String,
    /** Display name taken from the most recent matching purchase. */
    val displayMerchant: String,
    /** Median (typical) charge amount in cents. */
    val typicalAmountCents: Long,
    /** Detected billing cadence (weekly, biweekly, monthly, quarterly, yearly). */
    val cycle: BillingCycle,
    /** Number of matching charges observed. */
    val occurrences: Int,
    /** Date of the first observed charge in the series. */
    val firstDate: LocalDate,
    /** Date of the most recent observed charge. */
    val lastDate: LocalDate,
    /** Estimated next charge date on or after `today`. */
    val nextExpectedDate: LocalDate,
    /** Most frequent category among matching purchases (if any). */
    val categoryId: String?,
    /** Most recent brand icon key among matching purchases (if any). */
    val brandKey: String?,
    /** Confidence score in 0f..1f based on interval regularity, amount consistency, and sample count. */
    val confidence: Float,
)

object RecurringDetector {
    private val domainSuffix = Regex("""\.(?:com|net|org|io|co|app|tv|uk|in|de|fr|ca|au)(?=\b|$)""", RegexOption.IGNORE_CASE)
    private val trailingNoise = Regex("""(?:\s+#?\d{2,}|\s+\*+\d+|\s+\b(?:inc|llc|ltd|corp|co|com|net|org|bill|billing|autopay|recurring|subscription|sub)\b)+$""", RegexOption.IGNORE_CASE)
    private val nonAlphaNum = Regex("""[^\p{L}\p{N}]+""")

    /** Normalizes merchant names so "NETFLIX.COM #123" and "Netflix" group together reliably. */
    fun normalizeMerchant(name: String): String {
        val stripped = name.trim().replace(domainSuffix, "").replace(trailingNoise, "")
        return stripped.lowercase().replace(nonAlphaNum, " ").trim()
    }

    private data class CadenceSpec(
        val cycle: BillingCycle,
        val nominalDays: Int,
        val minDays: Int,
        val maxDays: Int,
        val minOccurrences: Int,
    )

    private val cadences = listOf(
        CadenceSpec(BillingCycle.WEEKLY, nominalDays = 7, minDays = 5, maxDays = 9, minOccurrences = 3),
        CadenceSpec(BillingCycle(CycleUnit.WEEK, 2), nominalDays = 14, minDays = 11, maxDays = 17, minOccurrences = 3),
        CadenceSpec(BillingCycle.MONTHLY, nominalDays = 30, minDays = 26, maxDays = 35, minOccurrences = 2),
        CadenceSpec(BillingCycle(CycleUnit.MONTH, 3), nominalDays = 91, minDays = 82, maxDays = 100, minOccurrences = 2),
        CadenceSpec(BillingCycle.YEARLY, nominalDays = 365, minDays = 350, maxDays = 380, minOccurrences = 2),
    )

    /**
     * Scans [purchases] for recurring charges not already tracked in [subscriptions] or [dismissedMerchants].
     * Results are ranked by confidence (highest first), then by typical monthly cost.
     */
    fun detect(
        purchases: List<PurchaseEntity>,
        subscriptions: List<SubscriptionEntity>,
        today: LocalDate,
        dismissedMerchants: Set<String> = emptySet(),
        maxResults: Int = 8,
    ): List<RecurringCandidate> {
        val trackedKeys = subscriptions
            .filter { it.isLive }
            .map { normalizeMerchant(it.name) }
            .filter { it.isNotEmpty() }
            .toSet()
        val dismissedKeys = dismissedMerchants.map(::normalizeMerchant).filter { it.isNotEmpty() }.toSet()

        // Exclude purchases already tied to a subscription, refunds, zero-value items, or future entries.
        val eligible = purchases.filter { p ->
            p.subscriptionId == null &&
                p.source != PurchaseSource.SUBSCRIPTION &&
                p.amountCents > 0L &&
                !p.fullyRefunded &&
                !p.date.isAfter(today)
        }

        val grouped = eligible.groupBy { normalizeMerchant(it.merchant) }
        val candidates = ArrayList<RecurringCandidate>()

        for ((key, items) in grouped) {
            if (key.length < 2 || key in trackedKeys || key in dismissedKeys) continue
            if (items.size < 2) continue

            // Sort chronologically and collapse multiple charges on the same date into one observation.
            val byDate = items.groupBy { it.date }.toSortedMap()
            if (byDate.size < 2) continue
            // If the user frequently makes multiple purchases per day here (e.g. vending machine / cafe), skip.
            if (items.size > byDate.size * 2) continue

            val dates = byDate.keys.toList()
            val amounts = byDate.values.map { dayItems -> dayItems.maxOf { it.amountCents } }
            val intervals = (1 until dates.size).map { i -> ChronoUnit.DAYS.between(dates[i - 1], dates[i]).toInt() }
            if (intervals.isEmpty()) continue

            val medianInterval = medianInt(intervals)
            val spec = cadences.firstOrNull { medianInterval in it.minDays..it.maxDays } ?: continue
            if (dates.size < spec.minOccurrences) continue

            // Interval regularity: at least 70% of intervals must fall inside this cadence's tolerance window.
            val matchingIntervals = intervals.count { it in spec.minDays..spec.maxDays }
            val regularity = matchingIntervals.toFloat() / intervals.size
            if (regularity < 0.70f) continue

            // Recency check: skip stale series whose last charge was long ago (> 1.6x cadence + 14 days).
            val daysSinceLast = ChronoUnit.DAYS.between(dates.last(), today)
            val maxStaleDays = (spec.nominalDays * 1.6).toLong() + 14L
            if (daysSinceLast > maxStaleDays) continue

            // Amount consistency: median absolute deviation must be within 20% of the median amount
            // (so irregular supermarket/restaurant bills don't look like subscriptions).
            val medianAmount = medianLong(amounts)
            if (medianAmount <= 0L) continue
            val mad = medianLong(amounts.map { abs(it - medianAmount) })
            val spreadRatio = mad.toDouble() / medianAmount.toDouble()
            if (spreadRatio > 0.20) continue
            // Also ensure the most recent charge isn't wildly unrelated (> 35% off median).
            if (abs(amounts.last() - medianAmount).toDouble() / medianAmount.toDouble() > 0.35) continue

            val latest = items.maxBy { it.date }
            val mostCommonCategory = items.mapNotNull { it.categoryId }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            val nextExpected = spec.cycle.nextOnOrAfter(dates.last(), today)

            // Confidence blends interval regularity, amount tightness, and occurrence depth.
            val amountScore = (1.0 - (spreadRatio / 0.20)).toFloat().coerceIn(0f, 1f)
            val countScore = ((dates.size - spec.minOccurrences + 1).toFloat() / 3f).coerceIn(0.35f, 1f)
            val confidence = (0.45f * regularity + 0.35f * amountScore + 0.20f * countScore).coerceIn(0f, 1f)

            candidates += RecurringCandidate(
                merchantKey = key,
                displayMerchant = latest.merchant.trim(),
                typicalAmountCents = medianAmount,
                cycle = spec.cycle,
                occurrences = dates.size,
                firstDate = dates.first(),
                lastDate = dates.last(),
                nextExpectedDate = nextExpected,
                categoryId = mostCommonCategory,
                brandKey = latest.brandKey,
                confidence = confidence,
            )
        }

        return candidates
            .sortedWith(compareByDescending<RecurringCandidate> { it.confidence }.thenByDescending { it.cycle.monthlyCost(it.typicalAmountCents) })
            .take(maxResults)
    }

    private fun medianInt(values: List<Int>): Int {
        val s = values.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
    }

    private fun medianLong(values: List<Long>): Long {
        val s = values.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else s[m - 1] + (s[m] - s[m - 1]) / 2L
    }
}
