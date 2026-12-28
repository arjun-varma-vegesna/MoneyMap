package com.jlees.mibudget.ui.income

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.db.IncomeCategory
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.typeLabel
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

enum class IncomeSort(val label: String) {
    DATE_DESC("Newest First"),
    DATE_ASC("Oldest First"),
    AMOUNT_DESC("Amount: High to Low"),
    AMOUNT_ASC("Amount: Low to High"),
    TITLE("Name: A–Z"),
}

data class IncomeUiState(
    val loading: Boolean = true,
    val month: YearMonth = YearMonth.now(),
    val allTime: Boolean = false,
    val selectedType: String? = null,
    val sort: IncomeSort = IncomeSort.DATE_DESC,
    val availableTypes: List<String> = IncomeCategory.entries.map { it.label },
    val totalsByType: Map<String, Long> = emptyMap(),
    val summary: IncomeSummary = IncomeSummary(0, 0, 0, 0, 0, emptyList(), 0),
    val allIncomes: List<IncomeEntity> = emptyList(),
    val items: List<IncomeEntity> = emptyList(),
    val allTitles: List<String> = emptyList(),
    val paymentMethods: List<PaymentMethodEntity> = emptyList(),
)

class IncomeViewModel(private val c: AppContainer) : ViewModel() {
    val month = MutableStateFlow(YearMonth.now())
    val allTime = MutableStateFlow(false)
    val selectedType = MutableStateFlow<String?>(null)
    val sort = MutableStateFlow(IncomeSort.DATE_DESC)

    val state: StateFlow<IncomeUiState> = combine(
        c.repository.incomes,
        c.repository.incomeTitles,
        c.repository.paymentMethods,
        c.settings.settings,
        combine(month, allTime, selectedType, sort) { m, all, t, s -> listOf(m, all, t, s) },
    ) { incomes, titles, methods, settings, filterArgs ->
        val m = filterArgs[0] as YearMonth
        val all = filterArgs[1] as Boolean
        val typeFilter = filterArgs[2] as String?
        val currentSort = filterArgs[3] as IncomeSort
        val summary = IncomeMath.summarize(incomes, month = m, selectedMonthOnly = !all)
        val hiddenSet = settings.hiddenIncomeTypes.map { it.lowercase() }.toSet()
        val builtIn = IncomeCategory.entries.map { it.label }.filterNot { it.lowercase() in hiddenSet }
        val available = (builtIn + settings.customIncomeTypes.map { it.trim() }.filter { it.isNotEmpty() })
            .distinctBy { it.lowercase() }
            .ifEmpty { listOf(IncomeCategory.SALARY.label, IncomeCategory.OTHER.label) }

        val inPeriod = IncomeMath.filter(incomes, month = if (all) null else m)
        val totalsByType = inPeriod.groupBy { it.typeLabel }
            .mapValues { (_, list) -> list.sumOf { it.amountCents.coerceAtLeast(0L) } }

        val typeFiltered = if (typeFilter == null) inPeriod
        else inPeriod.filter { it.typeLabel.equals(typeFilter, ignoreCase = true) }

        val filtered = when (currentSort) {
            IncomeSort.DATE_DESC -> typeFiltered.sortedWith(compareByDescending<IncomeEntity> { it.date }.thenByDescending { it.createdAt })
            IncomeSort.DATE_ASC -> typeFiltered.sortedWith(compareBy<IncomeEntity> { it.date }.thenBy { it.createdAt })
            IncomeSort.AMOUNT_DESC -> typeFiltered.sortedByDescending { it.amountCents }
            IncomeSort.AMOUNT_ASC -> typeFiltered.sortedBy { it.amountCents }
            IncomeSort.TITLE -> typeFiltered.sortedBy { it.title.lowercase() }
        }

        IncomeUiState(
            loading = false,
            month = m,
            allTime = all,
            selectedType = typeFilter,
            sort = currentSort,
            availableTypes = available,
            totalsByType = totalsByType,
            summary = summary,
            allIncomes = incomes,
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
    fun selectType(type: String?) { selectedType.value = type }

    fun addIncomeType(raw: String) = viewModelScope.launch(c.failures) {
        val name = raw.trim()
        if (name.isEmpty()) return@launch
        c.settings.update { s ->
            val unhidden = s.hiddenIncomeTypes.filterNot { it.equals(name, ignoreCase = true) }
            val isBuiltIn = IncomeCategory.entries.any { it.label.equals(name, ignoreCase = true) }
            val custom = if (isBuiltIn || s.customIncomeTypes.any { it.equals(name, ignoreCase = true) }) {
                s.customIncomeTypes
            } else {
                s.customIncomeTypes + name
            }
            s.copy(customIncomeTypes = custom, hiddenIncomeTypes = unhidden)
        }
        com.jlees.mibudget.ui.common.Notices.show("Added income type \"$name\"")
    }

    fun deleteIncomeType(name: String) = viewModelScope.launch(c.failures) {
        c.settings.update { s ->
            val isBuiltIn = IncomeCategory.entries.any { it.label.equals(name, ignoreCase = true) }
            val custom = s.customIncomeTypes.filterNot { it.equals(name, ignoreCase = true) }
            val hidden = if (isBuiltIn && s.hiddenIncomeTypes.none { it.equals(name, ignoreCase = true) }) {
                s.hiddenIncomeTypes + name
            } else {
                s.hiddenIncomeTypes
            }
            s.copy(customIncomeTypes = custom, hiddenIncomeTypes = hidden)
        }
        if (selectedType.value.equals(name, ignoreCase = true)) selectedType.value = null
        com.jlees.mibudget.ui.common.Notices.show("Removed income type \"$name\"")
    }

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
