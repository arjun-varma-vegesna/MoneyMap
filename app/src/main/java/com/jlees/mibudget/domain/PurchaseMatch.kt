// How something found outside the app (a payment text, a statement row) relates to the purchases already saved: the
// same purchase added before, or the purchase that money coming in refunds. Shared by payment texts and statements. Pure.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.fullyRefunded
import com.jlees.mibudget.data.db.spentCents
import java.time.LocalDate
import java.time.temporal.ChronoUnit

object PurchaseMatch {
    /** Already a purchase: the same amount within a day of [date] (however it was added). */
    fun alreadyAdded(amountCents: Long, date: LocalDate, purchases: List<PurchaseEntity>): Boolean =
        purchases.any { it.amountCents == amountCents && kotlin.math.abs(ChronoUnit.DAYS.between(it.date, date)) <= 1 }

    /**
     * Money that came in, matched to the purchase it refunds: the most recent one from the same [merchant], with at least
     * that much unrefunded spend remaining, in the 60 days before [date]. Null when there's none (then it isn't offered).
     */
    fun refundFor(merchant: String?, amountCents: Long, date: LocalDate, purchases: List<PurchaseEntity>): PurchaseEntity? {
        if (amountCents <= 0L) return null
        val m = merchant?.let(::key)?.takeIf { it.length >= 3 } ?: return null
        return purchases.filter { p ->
            val k = key(p.merchant)
            p.amountCents > 0L && p.spentCents >= amountCents && !p.fullyRefunded &&
                !p.date.isAfter(date) && !p.date.isBefore(date.minusDays(60)) &&
                k.length >= 3 && (k.contains(m) || m.contains(k))
        }.maxByOrNull { it.date }
    }

    private fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
}
