package com.jlees.mibudget.ui.debts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtInterestType
import com.jlees.mibudget.data.db.DebtSettlementEntity
import com.jlees.mibudget.domain.DebtLedger
import com.jlees.mibudget.domain.DebtTab
import com.jlees.mibudget.domain.DebtTotals
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.PersonLedgerGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class DebtSort(val label: String) {
    BALANCE_DESC("Balance: High to Low"),
    BALANCE_ASC("Balance: Low to High"),
    NAME("Name: A–Z"),
    ENTRIES("Most Entries"),
}

data class DebtsUiState(
    val loading: Boolean = true,
    val tab: DebtTab = DebtTab.OWED_TO_ME,
    val sort: DebtSort = DebtSort.BALANCE_DESC,
    val totals: DebtTotals = DebtTotals(0, 0, 0, 0, 0, 0, 0),
    val allGroups: List<PersonLedgerGroup> = emptyList(),
    val groups: List<PersonLedgerGroup> = emptyList(),
    val personNames: List<String> = emptyList(),
    val settlementsByDebt: Map<String, List<DebtSettlementEntity>> = emptyMap(),
)

class DebtsViewModel(private val c: AppContainer) : ViewModel() {
    val tab = MutableStateFlow(DebtTab.OWED_TO_ME)
    val sort = MutableStateFlow(DebtSort.BALANCE_DESC)

    val state: StateFlow<DebtsUiState> = combine(
        c.repository.debts,
        c.repository.debtSettlements,
        c.repository.debtInterests,
        c.repository.debtPeople,
        combine(tab, sort, ::Pair),
    ) { debts, settlements, interests, names, (t, currentSort) ->
        val allGroups = DebtLedger.personGroups(debts, settlements, interests, LocalDate.now())
        val totals = DebtLedger.totalsFromGroups(allGroups)
        val filtered = DebtLedger.filterGroups(allGroups, tab = t)
        val visible = when (currentSort) {
            DebtSort.BALANCE_DESC -> filtered.sortedWith(compareByDescending<PersonLedgerGroup> { it.totalBalanceCents }.thenBy { it.displayName.lowercase() })
            DebtSort.BALANCE_ASC -> filtered.sortedWith(compareBy<PersonLedgerGroup> { it.totalBalanceCents }.thenBy { it.displayName.lowercase() })
            DebtSort.NAME -> filtered.sortedBy { it.displayName.lowercase() }
            DebtSort.ENTRIES -> filtered.sortedWith(compareByDescending<PersonLedgerGroup> { it.entries.size }.thenBy { it.displayName.lowercase() })
        }
        DebtsUiState(
            loading = false,
            tab = t,
            sort = currentSort,
            totals = totals,
            allGroups = allGroups,
            groups = visible,
            personNames = names,
            settlementsByDebt = settlements.groupBy { it.debtId },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DebtsUiState())

    fun selectTab(t: DebtTab) { tab.value = t }

    fun addPerson(personName: String, direction: DebtDirection, onAdded: (String) -> Unit = {}) = viewModelScope.launch(c.failures) {
        val id = c.repository.addDebtPerson(personName, direction) ?: return@launch
        tab.value = if (direction == DebtDirection.I_OWE) DebtTab.I_OWE else DebtTab.OWED_TO_ME
        onAdded(id)
    }

    fun deletePerson(group: PersonLedgerGroup) {
        c.appScope.launch(c.failures) {
            val undo = c.repository.deleteDebtPerson(group.personKey, group.direction) ?: return@launch
            com.jlees.mibudget.ui.common.Notices.undo("Deleted ${group.displayName}") {
                c.appScope.launch(c.failures) { undo() }
            }
        }
    }

    fun saveDebt(debt: DebtEntity) = viewModelScope.launch(c.failures) {
        c.repository.saveDebt(debt)
    }

    fun savePersonInterest(
        personName: String,
        direction: DebtDirection,
        type: DebtInterestType,
        value: Long,
        startDate: LocalDate,
    ) = viewModelScope.launch(c.failures) {
        c.repository.saveDebtPersonInterest(personName, direction, type, value, startDate)
        val msg = when (type) {
            DebtInterestType.NONE -> "Removed monthly interest for $personName"
            DebtInterestType.FIXED -> "Set ${Money.format(value)}/mo interest for $personName"
            DebtInterestType.PERCENT -> "Set ${value / 100.0}%/mo interest for $personName"
        }
        com.jlees.mibudget.ui.common.Notices.show(msg)
    }

    private var clearJob: Job? = null

    /**
     * Clears [clearCents] (partial or full) from [debt], immediately subtracting it from the remaining balance
     * and posting an Undo notice.
     */
    fun clearAmount(debt: DebtEntity, clearCents: Long, date: LocalDate = LocalDate.now(), note: String = "") {
        if (clearJob?.isActive == true) return
        clearJob = viewModelScope.launch(c.failures) {
            val res = c.repository.clearDebtAmount(debt.id, clearCents, date, note) ?: return@launch
            val msg = if (res.newRemainingCents == 0L) {
                "Cleared ${debt.personName} (${debt.reason.label}) in full"
            } else {
                "Cleared ${Money.format(res.actualClearedCents)} · ${Money.format(res.newRemainingCents)} left"
            }
            com.jlees.mibudget.ui.common.Notices.undo(msg) {
                c.appScope.launch(c.failures) { c.repository.undoDebtClearance(res.settlement.id) }
            }
        }
    }

    /** Allocates a single lump-sum payment across all open entries of [group] oldest-first (FIFO), with Undo. */
    fun clearPersonFifo(group: PersonLedgerGroup, paymentCents: Long, date: LocalDate = LocalDate.now(), note: String = "") {
        if (clearJob?.isActive == true) return
        clearJob = viewModelScope.launch(c.failures) {
            val res = c.repository.clearPersonFifo(group.personKey, group.direction, paymentCents, date, note) ?: return@launch
            val (plan, undo) = res
            val verb = if (group.direction == DebtDirection.OWED_TO_ME) "Received" else "Paid"
            val msg = "$verb ${Money.format(plan.totalAppliedCents)} across ${plan.applied.size} ${if (plan.applied.size == 1) "entry" else "entries"} (oldest first)"
            com.jlees.mibudget.ui.common.Notices.undo(msg) {
                c.appScope.launch(c.failures) { undo() }
            }
        }
    }

    /** Records an interest payment for a person, deducting [amountCents] directly from their balance. */
    fun recordInterestPayment(
        group: PersonLedgerGroup,
        amountCents: Long,
        date: LocalDate = LocalDate.now(),
        note: String = "",
    ) {
        val anchor = group.entries.firstOrNull() ?: return
        viewModelScope.launch(c.failures) {
            val s = c.repository.recordDebtInterestPayment(anchor.id, amountCents, date, note) ?: return@launch
            com.jlees.mibudget.ui.common.Notices.undo("Recorded ${Money.format(s.amountCents)} interest payment") {
                c.appScope.launch(c.failures) { c.repository.undoDebtClearance(s.id) }
            }
        }
    }

    /** Removes a past clearance or interest payment and recalculates the balance immediately. */
    fun removeSettlement(settlement: DebtSettlementEntity) = viewModelScope.launch(c.failures) {
        c.repository.undoDebtClearance(settlement.id)
        com.jlees.mibudget.ui.common.Notices.show("Restored ${Money.format(settlement.amountCents)} to balance")
    }

    fun deleteDebt(debt: DebtEntity) {
        c.appScope.launch(c.failures) {
            val undo = c.repository.deleteDebt(debt.id) ?: return@launch
            com.jlees.mibudget.ui.common.Notices.undo("Deleted ${debt.personName}") {
                c.appScope.launch(c.failures) { undo() }
            }
        }
    }
}
