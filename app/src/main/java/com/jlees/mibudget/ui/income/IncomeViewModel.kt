package com.jlees.mibudget.ui.income

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.db.IncomeCategory
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.domain.IncomeMath
import com.jlees.mibudget.domain.IncomeSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

data class IncomeUiState(
    val loading: Boolean = true,
    val month: YearMonth = YearMonth.now(),
    val allTime: Boolean = false,
    val selectedCategory: IncomeCategory? = null,
    val summary: IncomeSummary = IncomeSummary(0, 0, 0, 0, 0, emptyList(), 0),
    val items: List<IncomeEntity> = emptyList(),
    val allTitles: List<String> = emptyList(),
    val paymentMethods: List<PaymentMethodEntity> = emptyList(),
)

class IncomeViewModel(private val c: AppContainer) : ViewModel() {
    val month = MutableStateFlow(YearMonth.now())
    val allTime = MutableStateFlow(false)
    val category = MutableStateFlow<IncomeCategory?>(null)

    val state: StateFlow<IncomeUiState> = combine(
        c.repository.incomes,
        c.repository.incomeTitles,
        c.repository.paymentMethods,
        combine(month, allTime, category, ::Triple),
    ) { incomes, titles, methods, (m, all, cat) ->
        val summary = IncomeMath.summarize(incomes, month = m, selectedMonthOnly = !all)
        val filtered = IncomeMath.filter(incomes, month = if (all) null else m, category = cat)
        IncomeUiState(
            loading = false,
            month = m,
            allTime = all,
            selectedCategory = cat,
            summary = summary,
            items = filtered,
            allTitles = titles,
            paymentMethods = methods,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), IncomeUiState())

    fun stepMonth(delta: Long) {
        allTime.value = false
        month.value = month.value.plusMonths(delta)
    }

    fun toggleAllTime(on: Boolean) { allTime.value = on }
    fun selectCategory(cat: IncomeCategory?) { category.value = cat }

    fun save(entity: IncomeEntity) = viewModelScope.launch(c.failures) {
        c.repository.saveIncome(entity)
    }

    suspend fun createPaymentMethod(m: PaymentMethodEntity) = c.repository.savePaymentMethod(m)
    suspend fun importPaymentIcon(uri: Uri): String = c.paymentIcons.importImage(uri)

    fun delete(income: IncomeEntity) {
        c.appScope.launch(c.failures) {
            val undo = c.repository.deleteIncome(income.id) ?: return@launch
            com.jlees.mibudget.ui.common.Notices.undo("Deleted ${income.title}") {
                c.appScope.launch(c.failures) { undo() }
            }
        }
    }

    fun exportFileName(): String = com.jlees.mibudget.domain.DataExport.suggestedFileName("csv", "income")

    fun exportCsv(uri: Uri) = viewModelScope.launch {
        val list = state.value.items
        try {
            withContext(Dispatchers.IO) {
                val csv = IncomeMath.toCsv(list, c.settings.current().currency)
                c.context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                } ?: throw java.io.IOException("Couldn't open file")
            }
            com.jlees.mibudget.ui.common.Notices.show("Exported ${com.jlees.mibudget.domain.plural(list.size, "income")} to CSV", done = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            com.jlees.mibudget.ui.common.Notices.show("Couldn't export income CSV")
        }
    }
}
