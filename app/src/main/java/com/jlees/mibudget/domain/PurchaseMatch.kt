// How something found outside the app (a payment text, a statement row) relates to the purchases already saved: the
// same purchase added before, or the purchase that money coming in refunds. Shared by payment texts and statements. Pure.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.fullyRefunded
import java.time.LocalDate
import java.time.temporal.ChronoUnit

object PurchaseMatch {
    /** Already a purchase: the same amount within a day of [date] (however it was added). */
    fun alreadyAdded(amountCents: Long, date: LocalDate, purchases: List<PurchaseEntity>): Boolean =
        purchases.any { it.amountCents == amountCents && kotlin.math.abs(ChronoUnit.DAYS.between(it.date, date)) <= 1 }

    /**
     * Money that came in, matched to the purchase it refunds: the most recent one from the same [merchant], for at least
     * that much, in the 60 days before [date], not already fully refunded. Null when there's none (then it isn't offered).
     */
    fun refundFor(merchant: String?, amountCents: Long, date: LocalDate, purchases: List<PurchaseEntity>): PurchaseEntity? {
        val m = merchant?.let(::key)?.takeIf { it.length >= 3 } ?: return null
        return purchases.filter { p ->
            val k = key(p.merchant)
            p.amountCents >= amountCents && !p.fullyRefunded && !p.date.isAfter(date) && !p.date.isBefore(date.minusDays(60)) &&
                k.length >= 3 && (k.contains(m) || m.contains(k))
        }.maxByOrNull { it.date }
    }

    private fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
}
