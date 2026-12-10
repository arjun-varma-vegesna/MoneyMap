// Pure rules for Borrows & Lends (Owed to Me / I Owe) with partial & full clearance subtraction.
// Completely independent of Spends/Purchases and Income. Zero Android dependencies — reusable across any budgeting app.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtInterestType
import com.jlees.mibudget.data.db.DebtPersonInterestEntity
import com.jlees.mibudget.data.db.DebtReason
import com.jlees.mibudget.data.db.DebtSettlementEntity
import com.jlees.mibudget.data.db.isSettled
import com.jlees.mibudget.data.db.reasonLabel
import com.jlees.mibudget.data.db.remainingCents
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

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

/** Result of applying a single lump-sum payment across a person's entries oldest-first (FIFO). */
data class FifoClearancePlan(
    val applied: List<ClearanceResult>,
    val totalAppliedCents: Long,
    val unallocatedCents: Long,
)

/** Result of clearing (partially or fully) a [DebtEntity]. */
data class ClearanceResult(
    val updatedDebt: DebtEntity,
    val settlement: DebtSettlementEntity,
    /** Actual cents subtracted (clamped to the remaining balance so it never over-subtracts). */
    val actualClearedCents: Long,
    /** New remaining amount after subtracting [actualClearedCents]. */
    val newRemainingCents: Long,
)

/** Single person's consolidated card under one direction (Owed to Me or I Owe), including monthly interest. */
data class PersonLedgerGroup(
    val personKey: String,
    val displayName: String,
    val direction: DebtDirection,
    val totalPrincipalCents: Long,
    val principalClearedCents: Long,
    val principalRemainingCents: Long,
    val interestRule: DebtPersonInterestEntity?,
    /** Monthly interest charge based on [interestRule] (0 if NONE). */
    val monthlyInterestCents: Long,
    /** Complete months elapsed since interest start date. */
    val accruedMonths: Int,
    /** Total interest added over [accruedMonths]. */
    val accruedInterestCents: Long,
    /** Total interest payments recorded (deducted from balance). */
    val interestPaidCents: Long,
    /** Remaining unpaid interest (`accruedInterestCents - interestPaidCents`, >= 0). */
    val interestRemainingCents: Long,
    /** Total remaining balance = principalRemainingCents + interestRemainingCents. */
    val totalBalanceCents: Long,
    val entries: List<DebtEntity>,
    val settlements: List<DebtSettlementEntity>,
) {
    val isFullyCleared: Boolean get() = totalBalanceCents <= 0L && entries.isNotEmpty()
    val totalClearedCents: Long get() = principalClearedCents + interestPaidCents
}

enum class DebtTab(val label: String) {
    OWED_TO_ME("Owed to Me"),
    I_OWE("I Owe"),
    SETTLED("Cleared"),
}

object DebtLedger {
    fun personKey(name: String): String = name.trim().lowercase().replace(Regex("""\s+"""), " ")

    fun interestId(personName: String, direction: DebtDirection): String =
        "${personKey(personName)}|${direction.name}"

    /** Computes monthly interest in cents from [rule] and [principalBaseCents] (total owed). */
    fun monthlyInterestCents(rule: DebtPersonInterestEntity?, principalBaseCents: Long): Long {
        if (rule == null || rule.interestType == DebtInterestType.NONE || rule.interestValue <= 0L) return 0L
        return when (rule.interestType) {
            DebtInterestType.NONE -> 0L
            DebtInterestType.FIXED -> rule.interestValue
            // interestValue is basis points (250 = 2.50% per month)
            DebtInterestType.PERCENT -> (principalBaseCents.coerceAtLeast(0L).toDouble() * (rule.interestValue / 10_000.0)).roundToLong()
        }
    }

    /** Complete months elapsed from [rule.startDate] to [today] (0 if startDate is in the future). */
    fun accruedMonths(rule: DebtPersonInterestEntity?, today: LocalDate = LocalDate.now()): Int {
        if (rule == null || rule.interestType == DebtInterestType.NONE || rule.interestValue <= 0L) return 0
        return ChronoUnit.MONTHS.between(rule.startDate, today).coerceAtLeast(0L).toInt()
    }

    /**
     * Groups debts into ONE consolidated [PersonLedgerGroup] per (person, direction), including people
     * added before their first entry (from [interests]), adding monthly interest and deducting interest payments.
     */
    fun personGroups(
        debts: List<DebtEntity>,
        settlements: List<DebtSettlementEntity>,
        interests: List<DebtPersonInterestEntity>,
        today: LocalDate = LocalDate.now(),
    ): List<PersonLedgerGroup> {
        val ruleById = interests.associateBy { it.id }
        val settlementsByDebt = settlements.groupBy { it.debtId }
        val groupedDebts = debts.groupBy { personKey(it.personName) to it.direction }
            .filterKeys { it.first.isNotEmpty() }

        // Union all (personKey, direction) pairs from both debt entries and registered person records.
        val allKeys = LinkedHashSet<Pair<String, DebtDirection>>()
        allKeys.addAll(groupedDebts.keys)
        interests.forEach { r ->
            if (r.personKey.isNotEmpty()) allKeys.add(r.personKey to r.direction)
        }

        return allKeys
            .map { (key, dir) ->
                val list = groupedDebts[key to dir].orEmpty()
                val sorted = list.sortedWith(compareBy<DebtEntity> { it.isSettled }.thenByDescending { it.date }.thenByDescending { it.createdAt })
                val rule = ruleById["$key|${dir.name}"]
                val display = sorted.firstOrNull()?.personName?.trim()?.ifEmpty { null }
                    ?: rule?.personName?.trim()?.ifEmpty { null }
                    ?: key
                val totalPrincipal = list.sumOf { it.amountCents.coerceAtLeast(0L) }
                val principalCleared = list.sumOf { it.settledCents.coerceIn(0L, it.amountCents.coerceAtLeast(0L)) }
                val principalRem = (totalPrincipal - principalCleared).coerceAtLeast(0L)

                val personSettlements = list.flatMap { settlementsByDebt[it.id].orEmpty() }
                    .sortedWith(compareByDescending<DebtSettlementEntity> { it.date }.thenByDescending { it.createdAt })
                val interestPaid = personSettlements.filter { it.isInterest }.sumOf { it.amountCents.coerceAtLeast(0L) }

                val monthly = monthlyInterestCents(rule, principalRem)
                val months = accruedMonths(rule, today)
                val accrued = monthly * months.toLong()
                val interestRem = (accrued - interestPaid).coerceAtLeast(0L)
                val totalBalance = (principalRem + accrued - interestPaid).coerceAtLeast(0L)

                PersonLedgerGroup(
                    personKey = key,
                    displayName = display,
                    direction = dir,
                    totalPrincipalCents = totalPrincipal,
                    principalClearedCents = principalCleared,
                    principalRemainingCents = principalRem,
                    interestRule = rule,
                    monthlyInterestCents = monthly,
                    accruedMonths = months,
                    accruedInterestCents = accrued,
                    interestPaidCents = interestPaid,
                    interestRemainingCents = interestRem,
                    totalBalanceCents = totalBalance,
                    entries = sorted,
                    settlements = personSettlements,
                )
            }
            .sortedWith(compareByDescending<PersonLedgerGroup> { it.totalBalanceCents }.thenBy { it.displayName.lowercase() })
    }

    /** Overall totals across [groups], reflecting monthly interest added and interest payments deducted. */
    fun totalsFromGroups(groups: List<PersonLedgerGroup>): DebtTotals {
        var owedRem = 0L
        var iOweRem = 0L
        var owedCleared = 0L
        var iOweCleared = 0L
        var openOwed = 0
        var openIOwe = 0
        var settled = 0
        for (g in groups) {
            if (g.direction == DebtDirection.OWED_TO_ME) {
                owedRem += g.totalBalanceCents
                owedCleared += g.totalClearedCents
                if (g.isFullyCleared) settled++ else openOwed++
            } else {
                iOweRem += g.totalBalanceCents
                iOweCleared += g.totalClearedCents
                if (g.isFullyCleared) settled++ else openIOwe++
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

    /** Filters consolidated person groups for the active tab and search query. */
    fun filterGroups(
        groups: List<PersonLedgerGroup>,
        tab: DebtTab,
        query: String = "",
    ): List<PersonLedgerGroup> {
        val q = query.trim().lowercase()
        return groups.filter { g ->
            val inTab = when (tab) {
                DebtTab.OWED_TO_ME -> g.direction == DebtDirection.OWED_TO_ME && !g.isFullyCleared
                DebtTab.I_OWE -> g.direction == DebtDirection.I_OWE && !g.isFullyCleared
                DebtTab.SETTLED -> g.isFullyCleared
            }
            inTab && (q.isEmpty() ||
                g.displayName.lowercase().contains(q) ||
                g.entries.any { e -> e.reasonLabel.lowercase().contains(q) || e.reason.label.lowercase().contains(q) || e.note.lowercase().contains(q) })
        }
    }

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
     * Allocates a single lump-sum [paymentCents] across [entries] strictly oldest-first (`date ASC, createdAt ASC`).
     * Example: entries [500, 600, 900, 3000] with payment 1500 clears 500 (100%), 600 (100%), and 400 of 900 (500 left).
     */
    fun allocateFifoClearance(
        entries: List<DebtEntity>,
        paymentCents: Long,
        date: LocalDate = LocalDate.now(),
        note: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): FifoClearancePlan {
        if (paymentCents <= 0L) return FifoClearancePlan(emptyList(), 0L, 0L)
        val oldestFirst = entries
            .filter { !it.isSettled && it.remainingCents > 0L }
            .sortedWith(compareBy<DebtEntity> { it.date }.thenBy { it.createdAt })
        var left = paymentCents
        val applied = ArrayList<ClearanceResult>()
        for (entry in oldestFirst) {
            if (left <= 0L) break
            val res = applyClearance(entry, left, date, note, nowMs) ?: continue
            applied += res
            left -= res.actualClearedCents
        }
        val totalApplied = applied.sumOf { it.actualClearedCents }
        return FifoClearancePlan(applied = applied, totalAppliedCents = totalApplied, unallocatedCents = left.coerceAtLeast(0L))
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
            .filter { it.debtId == debt.id && !it.isInterest && it.amountCents > 0L }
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
