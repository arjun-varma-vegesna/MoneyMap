package com.jlees.mibudget.ui.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.data.db.isLive
import com.jlees.mibudget.data.db.monthlyCents
import com.jlees.mibudget.data.db.yearlyCents
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.domain.RecurringCandidate
import com.jlees.mibudget.domain.RecurringDetector
import com.jlees.mibudget.domain.Renewals
import com.jlees.mibudget.domain.SpendingInsights
import com.jlees.mibudget.domain.SubscriptionPriceChange
import com.jlees.mibudget.scan.ScanDraft
import com.jlees.mibudget.scan.ScanKind
import com.jlees.mibudget.scan.ScanResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import java.time.LocalDate

enum class SubTab(val label: String) { ACTIVE("Active"), PAUSED("Paused"), CANCELLED("Cancelled"), ALL("All") }
enum class SubSort(val label: String) { NEXT_DUE("Next Payment"), PRICE("Monthly Cost"), NAME("Name") }

data class SubscriptionsUiState(
    val loading: Boolean = true,
    val tree: CategoryTree = CategoryTree.EMPTY,
    val tab: SubTab = SubTab.ACTIVE,
    val sort: SubSort = SubSort.NEXT_DUE,
    val list: List<SubscriptionEntity> = emptyList(),
    val upcoming: List<SubscriptionEntity> = emptyList(),
    val monthlyTotal: Long = 0,
    val yearlyTotal: Long = 0,
    val liveCount: Int = 0,
    val trialsEndingSoon: List<SubscriptionEntity> = emptyList(),
    /** Free trials that have reached their end (now being charged) but are still marked as trials. */
    val trialsEnded: List<SubscriptionEntity> = emptyList(),
    /** Untracked recurring charges detected from purchase history. */
    val recurringSuggestions: List<RecurringCandidate> = emptyList(),
    /** Live subscriptions whose recent real-world charge differs from the stored price. */
    val priceChanges: List<SubscriptionPriceChange> = emptyList(),
    val counts: Map<SubTab, Int> = emptyMap(),
    val remindersOn: Boolean = true,
)

class SubscriptionsViewModel(private val c: AppContainer) : ViewModel() {
    /** "Keep It" on an ended trial: it becomes a normal Active subscription. */
    fun keepAfterTrial(id: String) = viewModelScope.launch(c.failures) { c.repository.keepAfterTrial(id) }

    /** Stages a detected recurring charge so the new-subscription editor opens pre-filled. */
    fun prepareTrackRecurring(candidate: RecurringCandidate) {
        c.scanDraft.set(
            ScanDraft(
                result = ScanResult(
                    kind = ScanKind.SUBSCRIPTION,
                    merchant = candidate.displayMerchant,
                    brand = null,
                    amountCents = candidate.typicalAmountCents,
                    date = candidate.firstDate,
                    cycle = candidate.cycle,
                    nextBillingDate = candidate.nextExpectedDate,
                    trialEndDate = null,
                    amountCandidates = listOf(candidate.typicalAmountCents),
                    subscriptionScore = 10,
                    rawText = "",
                ),
                receiptFile = null,
            )
        )
    }

    /** Hides a recurring-charge suggestion permanently so it isn't offered again. */
    fun dismissRecurring(merchantKey: String) = viewModelScope.launch(c.failures) {
        c.settings.update { it.copy(dismissedRecurringMerchants = it.dismissedRecurringMerchants + merchantKey) }
    }

    val tab = MutableStateFlow(SubTab.ACTIVE)
    val sort = MutableStateFlow(SubSort.NEXT_DUE)

    val state: StateFlow<SubscriptionsUiState> = combine(
        combine(c.repository.subscriptions, c.repository.purchases, ::Pair),
        c.repository.categoryTree, tab, sort, c.settings.settings,
    ) { (subs, purchases), tree, t, s, settings ->
        val today = LocalDate.now()
        val live = subs.filter { it.isLive }
        fun inTab(x: SubscriptionEntity, tab: SubTab) = when (tab) {
            SubTab.ACTIVE -> x.isLive
            SubTab.PAUSED -> x.status == SubscriptionStatus.PAUSED
            SubTab.CANCELLED -> x.status == SubscriptionStatus.CANCELLED
            SubTab.ALL -> true
        }
        val filtered = subs.filter { inTab(it, t) }
        SubscriptionsUiState(
            loading = false,
            tree = tree,
            tab = t,
            sort = s,
            list = when (s) {
                SubSort.NEXT_DUE -> filtered.sortedBy { it.nextDueDate }
                SubSort.PRICE -> filtered.sortedByDescending { it.monthlyCents }
                SubSort.NAME -> filtered.sortedBy { it.name.lowercase() }
            },
            // Real charges only: nothing during a free trial.
            upcoming = live.filter { sub ->
                val paidFrom = Renewals.paidFrom(sub, today)
                paidFrom != null && !sub.nextDueDate.isBefore(paidFrom) && !sub.nextDueDate.isAfter(today.plusDays(14))
            }.sortedBy { it.nextDueDate },
            monthlyTotal = live.sumOf { it.monthlyCents },
            yearlyTotal = live.sumOf { it.yearlyCents },
            liveCount = live.size,
            trialsEndingSoon = subs.filter {
                it.status == SubscriptionStatus.TRIAL && it.trialEndDate != null &&
                    it.trialEndDate.isAfter(today) && !it.trialEndDate.isAfter(today.plusDays(7))
            },
            trialsEnded = subs.filter { Renewals.trialEnded(it, today) }.sortedBy { it.trialEndDate },
            recurringSuggestions = RecurringDetector.detect(
                purchases = purchases,
                subscriptions = subs,
                today = today,
                dismissedMerchants = settings.dismissedRecurringMerchants,
                maxResults = 3,
            ),
            priceChanges = SpendingInsights.detectPriceChanges(
                subscriptions = subs,
                purchases = purchases,
                today = today,
            ),
            counts = SubTab.entries.associateWith { tb -> subs.count { inTab(it, tb) } },
            remindersOn = settings.renewalReminders,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SubscriptionsUiState())
}
