package com.jlees.mibudget.ui.loans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.db.LoanEntity
import com.jlees.mibudget.domain.LoanMath
import com.jlees.mibudget.domain.LoanStatement
import com.jlees.mibudget.domain.LoansSummary
import com.jlees.mibudget.domain.Money
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LoanSort(val label: String) {
    REMAINING_DESC("Remaining: High to Low"),
    EMI_DESC("EMI: High to Low"),
    RATE_DESC("Interest Rate: High to Low"),
    NAME("Name: A–Z"),
}

data class LoansUiState(
    val loading: Boolean = true,
    val sort: LoanSort = LoanSort.REMAINING_DESC,
    val statements: List<LoanStatement> = emptyList(),
    val summary: LoansSummary = LoansSummary(0, 0, 0, 0),
)

class LoansViewModel(private val c: AppContainer) : ViewModel() {
    val sort = MutableStateFlow(LoanSort.REMAINING_DESC)

    val state: StateFlow<LoansUiState> = combine(c.repository.loans, sort) { loans, currentSort ->
        val raw = loans.map { LoanMath.statement(it) }
        val statements = when (currentSort) {
            LoanSort.REMAINING_DESC -> raw.sortedWith(compareBy<LoanStatement> { it.isPaidOff }.thenByDescending { it.remainingPrincipalCents })
            LoanSort.EMI_DESC -> raw.sortedWith(compareBy<LoanStatement> { it.isPaidOff }.thenByDescending { it.loan.emiCents })
            LoanSort.RATE_DESC -> raw.sortedWith(compareBy<LoanStatement> { it.isPaidOff }.thenByDescending { it.loan.annualInterestRatePercent })
            LoanSort.NAME -> raw.sortedBy { it.loan.name.lowercase() }
        }
        LoansUiState(
            loading = false,
            sort = currentSort,
            statements = statements,
            summary = LoanMath.summarize(loans),
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoansUiState())

    fun saveLoan(loan: LoanEntity) = viewModelScope.launch(c.failures) {
        c.repository.saveLoan(loan)
    }

    fun stepMonthsCleared(loan: LoanEntity, delta: Int) = viewModelScope.launch(c.failures) {
        val updated = c.repository.stepLoanMonthsCleared(loan.id, delta) ?: return@launch
        val st = LoanMath.statement(updated)
        val msg = if (st.isPaidOff) "${updated.name} paid off!"
        else "${updated.name}: ${st.monthsCleared}/${st.totalTermMonths} mo · ${Money.format(st.remainingPrincipalCents)} left"
        com.jlees.mibudget.ui.common.Notices.undo(msg) {
            c.appScope.launch(c.failures) { c.repository.stepLoanMonthsCleared(loan.id, -delta) }
        }
    }

    fun deleteLoan(loan: LoanEntity) {
        c.appScope.launch(c.failures) {
            val undo = c.repository.deleteLoan(loan.id) ?: return@launch
            com.jlees.mibudget.ui.common.Notices.undo("Deleted ${loan.name}") {
                c.appScope.launch(c.failures) { undo() }
            }
        }
    }
}
