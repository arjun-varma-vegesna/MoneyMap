package com.jlees.mibudget.ui.purchases

import com.jlees.mibudget.data.db.spentCents
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.AppSettings
import com.jlees.mibudget.data.ChartType
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.data.db.isLive
import com.jlees.mibudget.data.db.monthlyCents
import com.jlees.mibudget.domain.BudgetPeriod
import com.jlees.mibudget.domain.BudgetStatus
import com.jlees.mibudget.domain.Budgets
import com.jlees.mibudget.domain.Renewals
import java.time.temporal.ChronoUnit
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.domain.DatePreset
import com.jlees.mibudget.domain.DateRange
import com.jlees.mibudget.domain.PurchaseFilter
import com.jlees.mibudget.ui.components.ChartSlice
import com.jlees.mibudget.ui.navigation.PurchasesRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class DayGroup(val date: LocalDate, val total: Long, val items: List<PurchaseEntity>)

data class UpcomingRenewal(val subscription: SubscriptionEntity, val date: LocalDate)

/** The "dashboard" bits shown above the list on the main Purchases tab (formerly the Home tab). */
data class PaymentMethodSpend(
    val method: PaymentMethodEntity,
    val spentCents: Long,
) {
    val overLimit: Boolean get() = method.monthlyLimitCents?.let { it > 0L && spentCents > it } == true
}

data class Overview(
    val monthSpent: Long = 0,
    /** Spending last month up to the same day of the month, for a fair comparison. */
    val lastMonthToDate: Long = 0,
    val monthlyBudget: Long = 0,
    val budgetedSpent: Long = 0,
    val daysLeftInMonth: Int = 0,
    val budgets: List<BudgetStatus> = emptyList(),
    val budgetCount: Int = 0,
    val upcoming: List<UpcomingRenewal> = emptyList(),
    val upcomingTotal: Long = 0,
    val trialsEndingSoon: List<SubscriptionEntity> = emptyList(),
    val week: List<Pair<LocalDate, Long>> = emptyList(),
    /** Isolated Income total for this month (never mixed into Spends or Budgets). */
    val monthIncomeCents: Long = 0,
    /** Isolated Borrows & Lends open totals (never mixed into Spends or Income). */
    val owedToMeRemainingCents: Long = 0,
    val iOweRemainingCents: Long = 0,
    /** Isolated Loan EMI totals (never mixed into Spends, Income, or Borrows). */
    val totalMonthlyEmiCents: Long = 0,
    val activeLoanCount: Int = 0,
    /** Current month's spend per saved payment method (for the Payment Modes card & limit highlights). */
    val paymentMethodSpends: List<PaymentMethodSpend> = emptyList(),
) {
    val budgetRemaining: Long get() = monthlyBudget - budgetedSpent
    val perDayLeft: Long get() = if (daysLeftInMonth > 0) budgetRemaining.coerceAtLeast(0) / daysLeftInMonth else 0
    /** Percent change vs last month to date, or null when there's nothing to compare. */
    val deltaPercent: Int?
        get() = if (lastMonthToDate <= 0) null else (((monthSpent - lastMonthToDate) * 100) / lastMonthToDate).toInt()
}

data class PurchasesUiState(
    val loading: Boolean = true,
    val tree: CategoryTree = CategoryTree.EMPTY,
    val settings: AppSettings = AppSettings(),
    val filter: PurchaseFilter = PurchaseFilter(),
    val groups: List<DayGroup> = emptyList(),
    val total: Long = 0,
    val count: Int = 0,
    val slices: List<ChartSlice> = emptyList(),
    val daily: List<Pair<LocalDate, Long>> = emptyList(),
    val uncategorizedCount: Int = 0,
    val paymentMethods: List<PaymentMethodEntity> = emptyList(),
    /** [paymentMethods] by id, so each row doesn't search the list. */
    val methodsById: Map<String, PaymentMethodEntity> = emptyMap(),
    /** Ids of the purchases currently listed (bulk actions only ever act on these). */
    val visibleIds: Set<String> = emptySet(),
    /** Is anything filtered beyond what this screen was opened for? (shows "Clear all") */
    val canClear: Boolean = false,
    val rangeLabel: String = "",
    /** The category the chart is currently drilled into (when exactly one is filtered). */
    val chartParent: String? = null,
    val overview: Overview = Overview(),
    val today: LocalDate = LocalDate.now(),
)

class PurchasesViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val route = handle.toRoute<PurchasesRoute>()
    val isScoped = route.categoryId != null || route.uncategorized || route.paymentMethodId != null

    /** Payment texts since the list was last opened that aren't purchases yet (the start screen's "Found in Messages"). */
    val foundTexts = kotlinx.coroutines.flow.MutableStateFlow(0)
    private var countedAt = 0L
    private var countedFor: FoundTextsKey? = null

    /**
     * Counts again on coming back to the start screen, at most once a minute (it reads the inbox), but always when what
     * it depends on changed: the list was opened (that clears the card), or reading was turned on or allowed.
     */
    fun refreshFoundTexts() {
        if (isScoped) return
        viewModelScope.launch(c.failures) {
            val s = c.settings.current()
            val key = FoundTextsKey(s.paymentTextsSeenAt, s.readPaymentTexts, c.paymentTexts.hasPermission())
            val now = System.currentTimeMillis()
            if (!foundTextsDue(countedFor, countedAt, key, now)) return@launch
            foundTexts.value = c.paymentTexts.newCount()
            countedAt = now; countedFor = key
        }
    }

    /** What this screen was opened for: "Clear all" and "Reset" come back here, not to everything. */
    val baseFilter = PurchaseFilter(
        categoryIds = setOfNotNull(route.categoryId),
        uncategorizedOnly = route.uncategorized,
        paymentMethodIds = setOfNotNull(route.paymentMethodId),
        datePreset = if (isScoped) DatePreset.ALL else DatePreset.THIS_MONTH,
    )
    private val filter = MutableStateFlow(baseFilter)

    /**
     * The search box text. It updates on every keystroke; the list follows a moment after you stop
     * typing, so typing stays smooth with thousands of purchases.
     */
    val query = MutableStateFlow("")

    init {
        viewModelScope.launch { searchFollowsTyping() }
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private suspend fun searchFollowsTyping() =
        query.debounce(250).collect { q -> filter.update { if (it.query == q) it else it.copy(query = q) } }

    fun setQuery(q: String) { query.value = q }

    /** Everything you've picked, including purchases a filter has since hidden. */
    private val picked = MutableStateFlow<Set<String>>(emptySet())

    private data class AuxiliaryData(
        val methods: List<PaymentMethodEntity>,
        val subs: List<SubscriptionEntity>,
        val incomes: List<IncomeEntity>,
        val debts: List<DebtEntity>,
        val loans: List<com.jlees.mibudget.data.db.LoanEntity>,
    )

    val state: StateFlow<PurchasesUiState> = combine(
        c.repository.purchases,
        c.repository.categoryTree,
        c.settings.settings,
        filter,
        combine(
            c.repository.paymentMethods,
            c.repository.subscriptions,
            c.repository.incomes,
            c.repository.debts,
            c.repository.loans,
            ::AuxiliaryData,
        ),
    ) { purchases, tree, settings, f, aux ->
        build(purchases, tree, settings, f, aux.methods, aux.subs, aux.incomes, aux.debts, aux.loans)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PurchasesUiState())

    /**
     * The selection as far as it's on screen: purchases hidden by a search or filter (or deleted
     * elsewhere) aren't counted, moved or deleted.
     */
    val selection: StateFlow<Set<String>> = combine(picked, state) { s, st ->
        if (s.isEmpty()) s else s.intersect(st.visibleIds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private fun build(
        purchases: List<PurchaseEntity>,
        tree: CategoryTree,
        settings: AppSettings,
        f: PurchaseFilter,
        methods: List<PaymentMethodEntity>,
        subs: List<SubscriptionEntity>,
        incomes: List<IncomeEntity>,
        debts: List<DebtEntity>,
        loans: List<com.jlees.mibudget.data.db.LoanEntity>,
    ): PurchasesUiState {
        val today = LocalDate.now()
        val list = f.apply(purchases, tree, today, settings.firstDayOfWeek)
        val groups = if (f.sort == com.jlees.mibudget.domain.SortOrder.DATE_DESC || f.sort == com.jlees.mibudget.domain.SortOrder.DATE_ASC) {
            list.groupBy { it.date }.map { (d, items) -> DayGroup(d, items.sumOf { it.spentCents }, items) }
        } else {
            listOf(DayGroup(LocalDate.MIN, list.sumOf { it.spentCents }, list))
        }

        // ---- chart ----
        val parent = f.categoryIds.singleOrNull()?.takeIf { f.includeSubcategories }
        // Top-level categories first; tapping one splits it into its sub-categories, and so on.
        val bucketed = list.groupBy { p -> com.jlees.mibudget.domain.ChartBuckets.bucket(tree, p.categoryId, parent) }
        val slices = bucketed.map { (key, items) ->
            val cat = key?.let { tree.byId[it] }
            ChartSlice(
                key = key,
                label = when {
                    cat == null -> "Uncategorized"
                    key == parent -> "${cat.name} (direct)"
                    else -> cat.name
                },
                value = items.sumOf { it.spentCents },
                color = cat?.let { Color(it.color) } ?: Color.Unspecified, // the chart draws it in the outline colour
            )
        }.sortedByDescending { it.value }

        val range = f.datePreset.range(today, settings.firstDayOfWeek, f.customRange)
            ?: list.minOfOrNull { it.date }?.let { DateRange(it, today) }
        val daily = range?.let { r ->
            val start = if (r.days > 400) r.end.minusDays(399) else r.start
            val end = if (r.end.isAfter(today)) today else r.end
            val byDay = list.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.spentCents } }
            generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }
                .map { it to (byDay[it] ?: 0L) }.toList()
        } ?: emptyList()

        return PurchasesUiState(
            loading = false,
            tree = tree,
            settings = settings,
            filter = f,
            groups = groups,
            total = list.sumOf { it.spentCents },
            count = list.size,
            slices = slices,
            daily = daily,
            uncategorizedCount = purchases.count { it.categoryId == null || it.categoryId !in tree.byId },
            paymentMethods = methods,
            methodsById = methods.associateBy { it.id },
            visibleIds = list.mapTo(HashSet(list.size)) { it.id },
            canClear = f.clearedTo(baseFilter) != f,
            rangeLabel = f.datePreset.phrase(f.customRange, today),
            chartParent = parent,
            overview = if (isScoped) Overview() else overview(purchases, subs, incomes, debts, loans, methods, tree, settings, today),
            today = today,
        )
    }

    private fun overview(
        purchases: List<PurchaseEntity>,
        subs: List<SubscriptionEntity>,
        incomes: List<IncomeEntity>,
        debts: List<DebtEntity>,
        loans: List<com.jlees.mibudget.data.db.LoanEntity>,
        methods: List<PaymentMethodEntity>,
        tree: CategoryTree,
        settings: AppSettings,
        today: LocalDate,
    ): Overview {
        val month = BudgetPeriod.MONTHLY.rangeContaining(today)
        val lastMonthStart = month.start.minusMonths(1)
        val lastMonthToDate = DateRange(lastMonthStart, minOf(lastMonthStart.plusDays((today.dayOfMonth - 1).toLong()), month.start.minusDays(1)))
        val inMonth = purchases.filter { it.date in month }
        // Overall monthly budget = top-level budgets only (a child's budget is part of its parent's).
        val statuses = Budgets.statuses(tree, purchases, today, settings.firstDayOfWeek)
        val topBudgets = statuses.filter { s -> tree.path(s.category.id).dropLast(1).none { it.budgetCents != null } }
        val budgetedIds = topBudgets.flatMap { tree.subtreeIds(it.category.id) }.toSet()
        val byDay = purchases.filter { !it.date.isBefore(today.minusDays(6)) && !it.date.isAfter(today) }
            .groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.spentCents } }
        val upcoming = Renewals.byDate(subs, DateRange(today, today.plusDays(14)), today)
            .flatMap { (d, list) -> list.map { UpcomingRenewal(it, d) } }.sortedBy { it.date }
        return Overview(
            monthSpent = inMonth.sumOf { it.spentCents },
            lastMonthToDate = purchases.filter { it.date in lastMonthToDate }.sumOf { it.spentCents },
            monthlyBudget = topBudgets.sumOf { Math.round(it.budgetCents * it.category.budgetPeriod.perMonth) },
            budgetedSpent = inMonth.filter { it.categoryId in budgetedIds }.sumOf { it.spentCents },
            daysLeftInMonth = (ChronoUnit.DAYS.between(today, month.end) + 1).toInt(),
            budgets = statuses.sortedByDescending { it.fraction }.take(3),
            budgetCount = statuses.size,
            upcoming = upcoming.take(5),
            upcomingTotal = upcoming.sumOf { it.subscription.amountCents },
            // Trials ending within a week, plus ended ones still marked as trials (being charged now).
            // Trials that ended over a month ago aren't news any more.
            trialsEndingSoon = subs.filter {
                it.status == SubscriptionStatus.TRIAL && it.trialEndDate != null &&
                    !it.trialEndDate.isAfter(today.plusDays(7)) && !it.trialEndDate.isBefore(today.minusDays(30))
            },
            week = (6 downTo 0).map { today.minusDays(it.toLong()) }.map { it to (byDay[it] ?: 0L) },
            // Strictly independent section totals (never added to or subtracted from Spends/Budgets).
            monthIncomeCents = com.jlees.mibudget.domain.IncomeMath.summarize(incomes, java.time.YearMonth.from(today)).monthTotalCents,
            owedToMeRemainingCents = com.jlees.mibudget.domain.DebtLedger.totals(debts).owedToMeRemainingCents,
            iOweRemainingCents = com.jlees.mibudget.domain.DebtLedger.totals(debts).iOweRemainingCents,
            totalMonthlyEmiCents = com.jlees.mibudget.domain.LoanMath.summarize(loans, today).totalMonthlyEmiCents,
            activeLoanCount = com.jlees.mibudget.domain.LoanMath.summarize(loans, today).activeLoanCount,
            paymentMethodSpends = methods
                .filterNot { it.archived }
                .map { m ->
                    val spent = inMonth.filter { it.paymentMethodId == m.id }.sumOf { it.spentCents }
                    PaymentMethodSpend(m, spent)
                }
                .filter { it.spentCents > 0L || (it.method.monthlyLimitCents ?: 0L) > 0L }
                .sortedWith(compareByDescending<PaymentMethodSpend> { it.overLimit }.thenByDescending { it.spentCents }),
        )
    }

    fun setFilter(f: PurchaseFilter) {
        filter.update { f }
        query.value = f.query
    }

    fun updateFilter(transform: (PurchaseFilter) -> PurchaseFilter) {
        // Apply to the latest search text, which may not have reached the filter yet.
        filter.update { transform(it.copy(query = query.value)) }
        query.value = filter.value.query
    }

    /** "Clear all" / "Clear Filters": back to what this screen was opened for. */
    fun clearFilters() = setFilter(filter.value.clearedTo(baseFilter))

    /** The Pill swiped sideways: a month back (-1) or forward (+1). False when there's nothing that way (the future). */
    fun stepMonth(dir: Int): Boolean {
        val next = com.jlees.mibudget.domain.MonthNav.step(filter.value, LocalDate.now(), dir) ?: return false
        // a month is a new view: drilled-in categories stay, the chart's focus too
        setFilter(next.copy(query = query.value))
        return true
    }

    fun rememberSearch(q: String) = viewModelScope.launch { c.settings.rememberSearch(q) }
    fun forgetSearch(q: String) { viewModelScope.launch { c.settings.forgetSearch(q) } }

    /**
     * A row swiped away: to Recently Deleted, with Undo. The write runs in the app's scope (leaving the screen doesn't
     * stop it), and Undo waits for it, so an instant Undo can't lose to a delete still being written.
     */
    fun deleteOne(p: PurchaseEntity) {
        val write = c.appScope.launch { c.repository.deletePurchase(p) }
        com.jlees.mibudget.ui.common.Notices.undo("Deleted ${p.merchant}") { c.appScope.launch { write.join(); c.repository.restorePurchases(listOf(p)) } }
    }

    /** A row swiped the other way: refunded in full (it stays in history), with Undo (which waits for the refund). */
    fun refundOne(p: PurchaseEntity) {
        val write = c.appScope.launch { c.repository.refundPurchase(p) }
        val prevRefunded = p.refundedCents
        val prevRefundedOn = p.refundedOn
        com.jlees.mibudget.ui.common.Notices.undo("Refunded ${p.merchant}") {
            c.appScope.launch(c.failures) {
                write.join()
                val latest = c.repository.activePurchase(p.id) ?: return@launch
                val restored = if (prevRefunded == 0L) latest.copy(refundedCents = 0L, refundedOn = null)
                    else com.jlees.mibudget.domain.Refunds.apply(latest, prevRefunded, prevRefundedOn ?: LocalDate.now())
                c.repository.savePurchase(restored)
            }
        }
    }

    fun setChartType(t: ChartType) = viewModelScope.launch { c.settings.update { it.copy(chartType = t) } }

    /** Quick-toggles Privacy Mode (masking amounts with ••••). */
    fun toggleHideAmounts() = viewModelScope.launch(c.failures) {
        c.settings.update { it.copy(hideAmounts = !it.hideAmounts) }
    }

    /** Suggested CSV filename for the currently filtered purchases view. */
    fun exportFilteredFileName(): String =
        com.jlees.mibudget.domain.DataExport.suggestedFileName("csv", state.value.rangeLabel)

    /** Exports the currently visible/filtered purchases to a formula-safe RFC 4180 CSV file. */
    fun exportFilteredCsv(uri: android.net.Uri) = viewModelScope.launch {
        val snapshot = state.value
        val items = snapshot.groups.flatMap { it.items }
        try {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                val csv = com.jlees.mibudget.domain.DataExport.toCsv(items, snapshot.tree, snapshot.settings.currency)
                c.context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                } ?: throw java.io.IOException("Couldn't open file")
            }
            com.jlees.mibudget.ui.common.Notices.show("Exported ${com.jlees.mibudget.domain.plural(items.size, "purchase")} to CSV", done = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            com.jlees.mibudget.ui.common.Notices.show("Couldn't export CSV")
        }
    }

    /** Tapping a chart slice drills into that category (or uncategorized). */
    fun drillInto(slice: ChartSlice) = filter.update { f ->
        if (slice.key == null) f.copy(categoryIds = emptySet(), uncategorizedOnly = true)
        else if (slice.key == f.categoryIds.singleOrNull()) f // "direct" slice: already there
        else f.copy(categoryIds = setOf(slice.key), uncategorizedOnly = false, includeSubcategories = true)
    }

    /** Back out one level of chart drill-down. */
    fun drillUp() = filter.update { f ->
        val current = f.categoryIds.singleOrNull()
        val parent = current?.let { state.value.tree.byId[it]?.parentId }
        f.copy(categoryIds = setOfNotNull(parent), uncategorizedOnly = false)
    }

    // ---- selection / bulk actions ----
    fun toggleSelect(id: String) = picked.update { s ->
        // Start from what's visible, so a hidden pick doesn't come back when a filter changes.
        val visible = if (s.isEmpty()) s else s.intersect(state.value.visibleIds)
        if (id in visible) visible - id else visible + id
    }
    fun clearSelection() = picked.update { emptySet() }

    fun categorizeSelected(categoryId: String?) = viewModelScope.launch(c.failures) {
        val ids = selection.value.toList()
        if (ids.isNotEmpty()) c.repository.setCategory(ids, categoryId)
        clearSelection()
    }

    /**
     * Deletes the selected purchases (to Recently Deleted), in one transaction, with Undo. Undo waits for the delete, so
     * a restored purchase can't be deleted again by a delete still being written. Their photos stay with them in
     * Recently Deleted and go when they're purged.
     */
    fun deleteSelected(all: List<PurchaseEntity>) {
        val ids = selection.value
        val batch = all.filter { it.id in ids }
        if (batch.isEmpty()) { clearSelection(); return }
        val write = c.appScope.launch { c.repository.deletePurchases(batch) }
        clearSelection()
        com.jlees.mibudget.ui.common.Notices.undo("Deleted ${com.jlees.mibudget.domain.plural(batch.size, "purchase")}") {
            c.appScope.launch { write.join(); c.repository.restorePurchases(batch) }
        }
    }
}

/** What the start screen's "Found in Messages" count depends on: when the list was last opened, the setting, the permission. */
data class FoundTextsKey(val seenAt: Long, val on: Boolean, val permitted: Boolean)

/** Whether to count payment texts again: anything [key] holds changed since [last], else at most once a minute. */
fun foundTextsDue(last: FoundTextsKey?, lastAt: Long, key: FoundTextsKey, now: Long): Boolean =
    key != last || now - lastAt >= 60_000L
