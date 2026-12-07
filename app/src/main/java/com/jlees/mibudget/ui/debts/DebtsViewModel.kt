package com.jlees.mibudget.ui.debts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtReason
import com.jlees.mibudget.data.db.DebtSettlementEntity
import com.jlees.mibudget.domain.DebtLedger
import com.jlees.mibudget.domain.DebtTab
import com.jlees.mibudget.domain.DebtTotals
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.PersonBalance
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

data class DebtsUiState(
    val loading: Boolean = true,
    val tab: DebtTab = DebtTab.OWED_TO_ME,
    val selectedPersonKey: String? = null,
    val selectedReason: DebtReason? = null,
    val totals: DebtTotals = DebtTotals(0, 0, 0, 0, 0, 0, 0),
    val people: List<PersonBalance> = emptyList(),
    val personNames: List<String> = emptyList(),
    val items: List<DebtEntity> = emptyList(),
    val settlementsByDebt: Map<String, List<DebtSettlementEntity>> = emptyMap(),
)

class DebtsViewModel(private val c: AppContainer) : ViewModel() {
    val tab = MutableStateFlow(DebtTab.OWED_TO_ME)
    val selectedPersonKey = MutableStateFlow<String?>(null)
    val selectedReason = MutableStateFlow<DebtReason?>(null)

    val state: StateFlow<DebtsUiState> = combine(
        c.repository.debts,
        c.repository.debtSettlements,
        c.repository.debtPeople,
        combine(tab, selectedPersonKey, selectedReason, ::Triple),
    ) { debts, settlements, names, (t, personKey, reason) ->
        val totals = DebtLedger.totals(debts)
        val people = DebtLedger.byPerson(debts)
        val filtered = DebtLedger.filter(debts, tab = t, personKeyFilter = personKey, reasonFilter = reason)
        DebtsUiState(
            loading = false,
            tab = t,
            selectedPersonKey = personKey,
            selectedReason = reason,
            totals = totals,
            people = people,
            personNames = names,
            items = filtered,
            settlementsByDebt = settlements.groupBy { it.debtId },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DebtsUiState())

    fun selectTab(t: DebtTab) { tab.value = t }

    fun togglePerson(key: String) {
        selectedPersonKey.value = if (selectedPersonKey.value == key) null else key
    }

    fun selectReason(reason: DebtReason?) { selectedReason.value = reason }

    fun saveDebt(debt: DebtEntity) = viewModelScope.launch(c.failures) {
        c.repository.saveDebt(debt)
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
                "Cleared ${debt.personName} in full"
            } else {
                "Cleared ${Money.format(res.actualClearedCents)} · ${Money.format(res.newRemainingCents)} left"
            }
            com.jlees.mibudget.ui.common.Notices.undo(msg) {
                c.appScope.launch(c.failures) { c.repository.undoDebtClearance(res.settlement.id) }
            }
        }
    }

    /** Removes a past clearance entry and recalculates the debt's remaining balance immediately. */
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
