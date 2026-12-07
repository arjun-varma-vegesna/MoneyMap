// Pure rules for Borrows & Lends (Owed to Me / I Owe) with partial & full clearance subtraction.
// Completely independent of Spends/Purchases and Income. Zero Android dependencies — reusable across any budgeting app.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtReason
import com.jlees.mibudget.data.db.DebtSettlementEntity
import com.jlees.mibudget.data.db.isSettled
import com.jlees.mibudget.data.db.reasonLabel
import com.jlees.mibudget.data.db.remainingCents
import java.time.LocalDate

/** Overall Borrows / Lends summary — strictly separate from Spends and Income. */
data class DebtTotals(
    /** Total still owed to me across open OWED_TO_ME entries (cleared amounts already subtracted). */
    val owedToMeRemainingCents: Long,
    /** Total I still need to give across open I_OWE entries (cleared amounts already subtracted). */
    val iOweRemainingCents: Long,
    /** Total cleared so far on OWED_TO_ME entries. */
    val owedToMeClearedCents: Long,
    /** Total cleared so far on I_OWE entries. */
    val iOweClearedCents: Long,
    val openOwedToMeCount: Int,
    val openIOweCount: Int,
    val settledCount: Int,
) {
    /** Net position within Borrows/Lends alone (+ means more owed to me; - means I owe more). */
    val netCents: Long get() = owedToMeRemainingCents - iOweRemainingCents
}

/** Per-person rollup of open and settled Borrows/Lends entries. */
data class PersonBalance(
    val personKey: String,
    val displayName: String,
    val owedToMeRemainingCents: Long,
    val iOweRemainingCents: Long,
    val openCount: Int,
    val settledCount: Int,
    val entries: List<DebtEntity>,
) {
    /** Positive = they owe me net; negative = I owe them net; 0 = square. */
    val netCents: Long get() = owedToMeRemainingCents - iOweRemainingCents
}

/** Result of clearing (partially or fully) a [DebtEntity]. */
data class ClearanceResult(
    val updatedDebt: DebtEntity,
    val settlement: DebtSettlementEntity,
    /** Actual cents subtracted (clamped to the remaining balance so it never over-subtracts). */
    val actualClearedCents: Long,
    /** New remaining amount after subtracting [actualClearedCents]. */
    val newRemainingCents: Long,
)

enum class DebtTab(val label: String) {
    OWED_TO_ME("Owed to Me"),
    I_OWE("I Owe"),
    SETTLED("Cleared"),
}

object DebtLedger {
    fun personKey(name: String): String = name.trim().lowercase().replace(Regex("""\s+"""), " ")

    /**
     * Applies a partial or full clearance of [clearAmountCents] to [debt], subtracting it from the remaining balance.
     * Returns null if [clearAmountCents] <= 0 or [debt] is already fully cleared.
     */
    fun applyClearance(
        debt: DebtEntity,
        clearAmountCents: Long,
        date: LocalDate = LocalDate.now(),
        note: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): ClearanceResult? {
        if (clearAmountCents <= 0L) return null
        val remaining = debt.remainingCents
        if (remaining <= 0L) return null
        val actual = clearAmountCents.coerceAtMost(remaining)
        val newSettled = (debt.settledCents + actual).coerceIn(0L, debt.amountCents)
        val updated = debt.copy(settledCents = newSettled, updatedAt = nowMs)
        val settlement = DebtSettlementEntity(
            debtId = debt.id,
            amountCents = actual,
            date = date,
            note = note.trim(),
            createdAt = nowMs,
        )
        return ClearanceResult(
            updatedDebt = updated,
            settlement = settlement,
            actualClearedCents = actual,
            newRemainingCents = updated.remainingCents,
        )
    }

    /**
     * Recomputes [debt.settledCents] from the authoritative list of [settlements] for this debt
     * (used after removing/undoing a settlement so balances never drift).
     */
    fun recalculateSettled(
        debt: DebtEntity,
        settlements: List<DebtSettlementEntity>,
        nowMs: Long = System.currentTimeMillis(),
    ): DebtEntity {
        val total = settlements
            .filter { it.debtId == debt.id && it.amountCents > 0L }
            .sumOf { it.amountCents }
            .coerceIn(0L, debt.amountCents.coerceAtLeast(0L))
        return debt.copy(settledCents = total, updatedAt = nowMs)
    }

    /** Sanitizes a created/edited [DebtEntity] so `settledCents` always stays within `0..amountCents`. */
    fun sanitized(debt: DebtEntity): DebtEntity {
        val amt = debt.amountCents.coerceAtLeast(0L)
        return debt.copy(
            personName = debt.personName.trim(),
            amountCents = amt,
            settledCents = debt.settledCents.coerceIn(0L, amt),
            customReason = debt.customReason.trim(),
            note = debt.note.trim(),
        )
    }

    /** Computes overall open remaining totals (always reflecting cleared amounts subtracted). */
    fun totals(debts: List<DebtEntity>): DebtTotals {
        var owedRem = 0L
        var iOweRem = 0L
        var owedCleared = 0L
        var iOweCleared = 0L
        var openOwed = 0
        var openIOwe = 0
        var settled = 0
        for (d in debts) {
            val rem = d.remainingCents
            val cleared = d.settledCents.coerceIn(0L, d.amountCents.coerceAtLeast(0L))
            if (d.direction == DebtDirection.OWED_TO_ME) {
                owedRem += rem
                owedCleared += cleared
                if (d.isSettled) settled++ else openOwed++
            } else {
                iOweRem += rem
                iOweCleared += cleared
                if (d.isSettled) settled++ else openIOwe++
            }
        }
        return DebtTotals(
            owedToMeRemainingCents = owedRem,
            iOweRemainingCents = iOweRem,
            owedToMeClearedCents = owedCleared,
            iOweClearedCents = iOweCleared,
            openOwedToMeCount = openOwed,
            openIOweCount = openIOwe,
            settledCount = settled,
        )
    }

    /** Rolls up balances per person (case-insensitive) ordered by largest absolute remaining balance first. */
    fun byPerson(debts: List<DebtEntity>): List<PersonBalance> = debts
        .groupBy { personKey(it.personName) }
        .filterKeys { it.isNotEmpty() }
        .map { (key, list) ->
            val sorted = list.sortedWith(compareBy<DebtEntity> { it.isSettled }.thenByDescending { it.date }.thenByDescending { it.createdAt })
            val display = sorted.first().personName.trim()
            val owedRem = list.filter { it.direction == DebtDirection.OWED_TO_ME }.sumOf { it.remainingCents }
            val iOweRem = list.filter { it.direction == DebtDirection.I_OWE }.sumOf { it.remainingCents }
            val openCount = list.count { !it.isSettled }
            PersonBalance(
                personKey = key,
                displayName = display,
                owedToMeRemainingCents = owedRem,
                iOweRemainingCents = iOweRem,
                openCount = openCount,
                settledCount = list.size - openCount,
                entries = sorted,
            )
        }
        .sortedWith(compareByDescending<PersonBalance> { it.owedToMeRemainingCents + it.iOweRemainingCents }.thenBy { it.displayName.lowercase() })

    /** Filters entries for the active tab, optional person filter, optional reason filter, and search query. */
    fun filter(
        debts: List<DebtEntity>,
        tab: DebtTab,
        personKeyFilter: String? = null,
        reasonFilter: DebtReason? = null,
        query: String = "",
    ): List<DebtEntity> {
        val q = query.trim().lowercase()
        return debts.filter { d ->
            val inTab = when (tab) {
                DebtTab.OWED_TO_ME -> d.direction == DebtDirection.OWED_TO_ME && !d.isSettled
                DebtTab.I_OWE -> d.direction == DebtDirection.I_OWE && !d.isSettled
                DebtTab.SETTLED -> d.isSettled
            }
            inTab &&
                (personKeyFilter == null || personKey(d.personName) == personKeyFilter) &&
                (reasonFilter == null || d.reason == reasonFilter) &&
                (q.isEmpty() ||
                    d.personName.lowercase().contains(q) ||
                    d.reasonLabel.lowercase().contains(q) ||
                    d.reason.label.lowercase().contains(q) ||
                    d.note.lowercase().contains(q))
        }.sortedWith(compareByDescending<DebtEntity> { it.date }.thenByDescending { it.createdAt })
    }
}
