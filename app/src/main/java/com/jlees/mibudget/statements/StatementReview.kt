// A statement's rows as the checklist offers them: purchases ticked unless they're already saved, and money in only
// where it refunds a saved purchase. Pure (StatementsTest).
package com.jlees.mibudget.statements

import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.domain.PurchaseMatch

/** One row of the checklist: a purchase to add (or a refund to apply), ticked unless it's already a purchase. */
data class Candidate(
    val row: StatementRow, val merchant: String, val checked: Boolean, val duplicate: Boolean, val refundOf: PurchaseEntity?,
)

object StatementReview {
    /** [rows] against the [purchases] already saved, newest first. Money in that refunds nothing is left out. */
    fun candidates(rows: List<StatementRow>, purchases: List<PurchaseEntity>): List<Candidate> = rows.mapNotNull { r ->
        val merchant = StatementMerchant.clean(r.description)
        if (r.out) {
            val dup = PurchaseMatch.alreadyAdded(r.amountCents, r.date, purchases)
            Candidate(r, merchant, checked = !dup, duplicate = dup, refundOf = null)
        } else PurchaseMatch.refundFor(merchant, r.amountCents, r.date, purchases)?.let { Candidate(r, merchant, checked = true, duplicate = false, refundOf = it) }
    }.sortedByDescending { it.row.date }

    /**
     * The refunds the ticked [picked] rows make, one per purchase: two refund rows for the same purchase add up (capped at
     * what was paid), rather than the second replacing the first. Purchase → its new refunded amount.
     */
    fun refunds(picked: List<Candidate>): Map<PurchaseEntity, Long> = picked.filter { it.refundOf != null }
        .groupBy { it.refundOf!!.id }
        .map { (_, cs) ->
            val p = cs.first().refundOf!!
            val total = cs.fold(p.refundedCents.coerceAtLeast(0L)) { acc, c ->
                val add = c.row.amountCents.coerceAtLeast(0L)
                if (acc > p.amountCents - add) p.amountCents else acc + add
            }.coerceIn(0L, p.amountCents.coerceAtLeast(0L))
            p to total
        }
        .toMap()
}
