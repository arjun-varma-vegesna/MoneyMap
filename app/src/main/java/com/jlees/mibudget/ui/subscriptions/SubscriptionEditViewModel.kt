package com.jlees.mibudget.ui.subscriptions

import kotlinx.coroutines.flow.flowOn
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.displayName
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionPeriodEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.data.db.cycle
import com.jlees.mibudget.data.db.spentCents
import com.jlees.mibudget.domain.BillingCycle
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.icons.Brand
import com.jlees.mibudget.domain.PriceField
import com.jlees.mibudget.domain.PriceInputs
import com.jlees.mibudget.domain.PriceMath
import com.jlees.mibudget.ui.navigation.SubscriptionEditRoute
import com.jlees.mibudget.reminders.RenewalReminders
import com.jlees.mibudget.data.HistorySync
import com.jlees.mibudget.domain.Renewals
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import java.time.LocalDate
import com.jlees.mibudget.scan.ScanKind
import com.jlees.mibudget.scan.ScanDraft
import com.jlees.mibudget.data.toScanResult

@OptIn(kotlinx.coroutines.FlowPreview::class)
class SubscriptionEditViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val route = handle.toRoute<SubscriptionEditRoute>()
    val isNew = route.id == null

    /** Saved or discarded: stop offering to resume it. */
    private var finished = false

    /** Which receipt photos this visit created / the saved subscription owns (see [com.jlees.mibudget.data.ReceiptSession]). */
    private val photos = c.receiptSession()

    /** This editor has saved the current "resume" entry (so clearing the form may remove it). */
    private var ownsPending = false

    /** Set once the editor has loaded and started keeping an unfinished copy for "Resume". */
    private var startForm: SubscriptionForm? = null

    /** The subscription as it was when the editor opened (null for a new one). Declared before init. */
    private var original: SubscriptionEntity? = null
    private var originalPeriods: List<SubscriptionPeriodEntity> = emptyList()

    private fun SubscriptionEntity.toForm(periods: List<SubscriptionPeriodEntity> = emptyList()) = SubscriptionForm(
        endDate = endDate,
        periods = periods,
        id = id, name = name,
        price = PriceInputs.from(listPriceCents, feesCents ?: listPriceCents?.let { amountCents - it }, amountCents),
        cycleUnit = cycleUnit,
        cycleCount = cycleCount, anchorDate = anchorDate, nextDueDate = nextDueDate,
        // Auto stays on unless the saved date is off the start-date rhythm (i.e. was set by hand).
        nextDueOverridden = nextDueDate != cycle.nextOnOrAfter(anchorDate, nextDueDate),
        categoryId = categoryId, categoryTouched = true, brandKey = brandKey, status = status,
        autoLog = autoLog, trialEndDate = trialEndDate, paymentMethod = paymentMethod, paymentMethodId = paymentMethodId, note = note,
        receiptFile = receiptFile, createdAt = createdAt, reminderDays = reminderDays,
    )

    private val cachedInitial = route.id?.let(c.repository::cachedSubscription)?.also {
        original = it
        photos.stored = it.receiptFile
    }
    private val _form = MutableStateFlow(cachedInitial?.toForm() ?: SubscriptionForm())
    val form: StateFlow<SubscriptionForm> = _form.asStateFlow()
    val tree: StateFlow<CategoryTree> = c.repository.categoryTree.stateIn(viewModelScope, SharingStarted.Eagerly, c.repository.latestCategoryTree)

    val history: StateFlow<PaymentHistory> = c.repository.purchases.map { all ->
        val mine = all.filter { it.subscriptionId != null && it.subscriptionId == route.id }
        PaymentHistory(mine.size, mine.sumOf { it.spentCents }, mine.take(6)) // what was paid, less refunds
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, PaymentHistory(0, 0, emptyList()))

    // ---------------------------------------------------------------- resume

    /**
     * While adding a new subscription, keep the form so leaving it can be undone with "Resume".
     * A blank editor you just glanced at doesn't replace an earlier unfinished one.
     */
    private suspend fun keepForResume() {
        startForm = _form.value
        _form.debounce(300).collect { f -> if (!finished) keepNow(f) }
    }

    /** Saves [f] as the unfinished subscription if it's worth resuming. Returns whether it did. */
    private fun keepNow(f: SubscriptionForm): Boolean {
        // Anything you've entered counts (name, price, schedule, dates, category, status, icon,
        // payment method, reminder, note, photo, price history) — not just a price.
        val meaningful = f.userData() != SubscriptionForm().userData()
        if (!meaningful) {
            // Emptied out (e.g. a resumed one cleared and its photo removed): nothing left to resume.
            if (ownsPending || route.resume) c.pendingAdds.clear(ScanKind.SUBSCRIPTION, deleteReceipt = true)
            ownsPending = false
            return false
        }
        c.pendingAdds.put(ScanKind.SUBSCRIPTION, com.jlees.mibudget.data.PendingAdd(subscription = f.toPending()))
        ownsPending = true
        return true
    }

    /** Throw the unfinished subscription away (photo included). */
    fun discard(onDone: () -> Unit) {
        finished = true
        c.pendingAdds.clear(ScanKind.SUBSCRIPTION, deleteReceipt = true)
        photos.drop(_form.value.receiptFile)
        photos.abandon(keep = null)
        onDone()
    }

    override fun onCleared() {
        val f = _form.value
        when {
            // Editing a saved subscription and leaving without saving: drop photos attached meanwhile.
            !isNew || finished -> photos.abandon(keep = null)
            // A new subscription you left: the "resume" entry keeps it (photo included) — written
            // now, since the debounced save may not have run yet.
            else -> photos.abandon(keep = if (startForm != null && keepNow(f)) f.receiptFile else null)
        }
    }

    /** Auto "Next payment": the next billing date, never inside a free trial (billing starts when it ends). */
    private fun recompute() = _form.update {
        if (it.nextDueOverridden) it
        else {
            val today = LocalDate.now()
            val next = com.jlees.mibudget.domain.Renewals.nextPaidDate(it.anchorDate, it.cycle, it.trialEndDate, it.status, today)
            // An open-ended trial has no charge date yet; keep the trial-free rhythm as a placeholder.
            it.copy(nextDueDate = next ?: it.cycle.nextOnOrAfter(it.anchorDate, today))
        }
    }

    private var suggestJob: Job? = null
    private suspend fun suggest() {
        val f = _form.value
        val s = c.repository.suggestCategory(f.name, f.brandKey)
        _form.update { if (!it.categoryTouched) it.copy(categoryId = s, suggestedCategoryId = s) else it.copy(suggestedCategoryId = s) }
    }

    fun setName(v: String) {
        _form.update { it.copy(name = v) }
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch { delay(350); suggest() }
    }

    /** Edit one of the three price boxes; the calculated one updates automatically. */
    fun setPrice(field: PriceField, text: String) = _form.update { it.copy(price = PriceMath.edit(it.price, field, text)) }
    fun setCycle(cycle: BillingCycle) { _form.update { it.copy(cycleUnit = cycle.unit, cycleCount = cycle.count) }; recompute() }
    fun setAnchor(d: LocalDate) { _form.update { it.copy(anchorDate = d) }; recompute() }
    fun setNextDue(d: LocalDate) = _form.update { it.copy(nextDueDate = d, nextDueOverridden = true) }

    /** Toggle automatic next-payment calculation (on by default). */
    fun setAutoNextDue(auto: Boolean) {
        _form.update { it.copy(nextDueOverridden = !auto) }
        recompute()
    }
    fun setCategory(id: String?) = _form.update { it.copy(categoryId = id, categoryTouched = true) }
    /** Icon picked in the icon sheet. Picking a logo also fills an empty name and the category. */
    fun setIcon(ref: String?, brand: Brand?) {
        _form.update { it.copy(brandKey = ref, name = if (brand != null && it.name.isBlank()) brand.name else it.name) }
        if (brand != null && !_form.value.categoryTouched) viewModelScope.launch {
            c.repository.categoryForBrand(brand)?.let { id ->
                _form.update { if (!it.categoryTouched) it.copy(categoryId = id, suggestedCategoryId = id) else it.copy(suggestedCategoryId = id) }
            }
        }
    }
    fun setStatus(s: SubscriptionStatus) {
        _form.update { SubscriptionEditRules.withStatus(it, s, LocalDate.now()) }
        recompute()
    }

    fun setEndDate(d: LocalDate) = _form.update { it.copy(endDate = d) }

    /** True when switching this saved subscription back on should go through "Resume" (it has a stop date). */
    val needsResume: Boolean
        get() = original != null && _form.value.endDate != null &&
            (_form.value.status == SubscriptionStatus.PAUSED || _form.value.status == SubscriptionStatus.CANCELLED)

    /**
     * Resume a paused/cancelled subscription on [date] (e.g. Dec 15) without creating a new one and
     * without touching the past: the run that ended becomes a history period, and the current
     * period restarts on [date] with the price in the form (change it in the dialog if it's different now).
     */
    fun resume(date: LocalDate, totalText: String?) {
        _form.update { SubscriptionEditRules.resumed(it, date, totalText, original?.amountCents) }
        recompute()
    }

    /** Add or replace an earlier period in the price history. */
    fun upsertPeriod(p: SubscriptionPeriodEntity) = _form.update { f ->
        f.copy(periods = (f.periods.filter { it.id != p.id } + p).sortedBy { it.startDate })
    }

    fun removePeriod(id: String) = _form.update { f -> f.copy(periods = f.periods.filter { it.id != id }) }
    fun setAutoLog(v: Boolean) = _form.update { it.copy(autoLog = v) }
    fun setTrialEnd(d: LocalDate?) {
        _form.update { it.copy(trialEndDate = d) }
        recompute() // the first charge moves with the end of the trial
    }
    val paymentMethods: StateFlow<List<PaymentMethodEntity>> =
        c.repository.paymentMethods.stateIn(viewModelScope, SharingStarted.Eagerly, c.repository.latestPaymentMethods)

    fun setPaymentMethodId(id: String?) = _form.update { it.copy(paymentMethodId = id, paymentMethod = if (id == null) "" else it.paymentMethod) }
    suspend fun createPaymentMethod(m: PaymentMethodEntity) = c.repository.savePaymentMethod(m)
    suspend fun importPaymentIcon(uri: Uri): String = c.paymentIcons.importImage(uri)
    fun setNote(v: String) = _form.update { it.copy(note = v) }
    fun setReminderDays(v: Int?) = _form.update { it.copy(reminderDays = v) }

    val defaultReminderDays: StateFlow<Int> = c.settings.settings.map { it.reminderDaysBefore }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 1)
    fun attachReceipt(uri: Uri) = viewModelScope.launch {
        try {
            val name = photos.attach(uri, current = _form.value.receiptFile)
            _form.update { it.copy(receiptFile = name) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            com.jlees.mibudget.ui.common.Notices.show("Couldn't attach that photo")
        }
    }
    fun removeReceipt() {
        photos.drop(_form.value.receiptFile)
        _form.update { it.copy(receiptFile = null) }
    }
    fun receiptFile(name: String) = c.receipts.file(name)

    /** Shown when saving an edit would change already-logged payments; the user must confirm. */
    data class SyncPrompt(
        val entity: SubscriptionEntity,
        val periods: List<SubscriptionPeriodEntity>,
        val plan: HistorySync,
        val changes: List<String>,
    )

    /**
     * "Saved" as a one-shot event the screen reacts to. (It used to be a callback kept here, which
     * pointed at the old screen after a rotation, so the editor never closed.)
     */
    private val _saved = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.BUFFERED)
    val saved: kotlinx.coroutines.flow.Flow<Unit> = _saved.receiveAsFlow()

    private val _syncPrompt = MutableStateFlow<SyncPrompt?>(null)
    val syncPrompt: StateFlow<SyncPrompt?> = _syncPrompt.asStateFlow()

    /** How many past payments (and their exact total across price periods) would be logged for the current form. */
    suspend fun pastPaymentSummary(): Pair<Int, Long> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val f = _form.value
        if (!f.autoLog) return@withContext 0 to 0L
        val e = f.toEntity(paymentMethods.value)
        val dates = Renewals.paidDates(e, f.periods.map { it.copy(subscriptionId = e.id) }, LocalDate.now())
        dates.size to dates.values.sum()
    }

    /** How many past payments would be logged for the current form (for the hint under the start date). */
    suspend fun pastPaymentCount(): Int = pastPaymentSummary().first

    /** The item this editor was opened for doesn't exist (any more). */
    val notFound = kotlinx.coroutines.flow.MutableStateFlow(false)

    private suspend fun loadExisting(id: String) {
        val found = c.repository.activeSubscription(id)
        notFound.value = found == null
        found?.let { s ->
            original = s
            val periods = c.repository.periodsFor(s.id)
            originalPeriods = periods
            photos.stored = s.receiptFile
            _form.value = s.toForm(periods)
        }
    }

    /** Leave edit mode without saving (or refresh after saving): show what's stored. */
    fun reload() = viewModelScope.launch {
        photos.abandon(keep = null)
        route.id?.let { loadExisting(it) }
    }

    private var saveJob: Job? = null

    /**
     * Saves once: extra taps while a save is running (or after a new item was already added) are
     * ignored. A quick double tap used to add the same item twice.
     */
    fun save() {
        if (saveJob?.isActive == true || (isNew && finished) || _syncPrompt.value != null) return
        saveJob = saveNow()
    }

    private fun saveNow() = viewModelScope.launch(c.failures) {
        val f = _form.value
        if (!f.canSave) return@launch
        // Deleted somewhere else while this was open: saving would bring it back.
        route.id?.let { id -> if (c.repository.activeSubscription(id) == null) { notFound.value = true; return@launch } }
        val entity = f.toEntity(paymentMethods.value)
        val periods = f.periods.map { it.copy(subscriptionId = entity.id) }
        val logEnabled = true
        val plan = c.repository.planHistorySync(entity, periods, logEnabled)
        val before = original
        if (before == null || plan.isEmpty) {
            // New subscription: backfill its past payments straight away (that's what the start date means).
            persist(entity, periods, syncHistory = true)
        } else {
            _syncPrompt.value = SyncPrompt(entity, periods, plan, SubscriptionEditRules.describeChanges(before, entity, plan, periodsChanged = _form.value.periods.map { it.copy(subscriptionId = "") } != originalPeriods.map { it.copy(subscriptionId = "") }))
        }
    }

    /** User answered the "update past payments?" prompt. */
    fun answerSync(applyToPast: Boolean) {
        if (saveJob?.isActive == true) return
        val p = _syncPrompt.value ?: return
        _syncPrompt.value = null
        saveJob = viewModelScope.launch(c.failures) {
            if (applyToPast) {
                persist(p.entity, p.periods, syncHistory = true)
            } else {
                // "Only Future": if the price or schedule changed, keep the old terms as a history period
                // up to the next unbilled date, and start the new terms from there. Past payments untouched.
                val (entity, periods) = SubscriptionEditRules.splitForFuture(original, p.entity, p.periods, _form.value.nextDueOverridden, LocalDate.now())
                persist(entity, periods, syncHistory = false)
            }
        }
    }

    /** Dismissed the prompt — nothing is saved. */
    fun cancelSync() {
        _syncPrompt.value = null
    }

    private suspend fun persist(
        entity: SubscriptionEntity,
        periods: List<SubscriptionPeriodEntity>,
        syncHistory: Boolean,
    ) {
        // Subscription, price history and the logged-payment changes are written together (and the
        // payment changes worked out again at that moment), so nothing ends up half-saved or doubled.
        c.repository.saveSubscriptionWithHistory(entity, periods, syncHistory)
        photos.saved(entity.receiptFile) // frees a replaced photo
        // Log anything due from here on and move the next payment date forward.
        c.repository.processDueSubscriptions()
        // Re-check reminders right away (e.g. a subscription that renews tomorrow).
        RenewalReminders.checkNow(c.context)
        if (isNew) {
            finished = true
            c.pendingAdds.clear(ScanKind.SUBSCRIPTION, deleteReceipt = false) // the subscription owns the photo now
        }
        _saved.trySend(Unit)
    }

    private var logJob: Job? = null

    /** Manually record a payment today (e.g. auto-log is off, or a one-off extra charge). */
    fun logPaymentNow() {
        if (logJob?.isActive == true) return
        logJob = viewModelScope.launch(c.failures) {
            val f = _form.value
            val id = f.id ?: return@launch
            val methodName = f.paymentMethodId?.let { pid ->
                paymentMethods.value.firstOrNull { it.id == pid }?.displayName
            } ?: f.paymentMethod.trim()
            val logged = (
                PurchaseEntity(
                    merchant = f.name, amountCents = f.amountCents ?: return@launch, date = LocalDate.now(),
                    categoryId = f.categoryId, brandKey = f.brandKey, paymentMethod = methodName, paymentMethodId = f.paymentMethodId,
                    // MANUAL (not SUBSCRIPTION) so later schedule/price syncs never touch it.
                    source = PurchaseSource.MANUAL, subscriptionId = id, note = "Logged manually",
                )
            )
            c.repository.savePurchase(logged)
            com.jlees.mibudget.ui.common.Notices.undo("Logged a payment") { c.appScope.launch { c.repository.removePurchase(logged.id) } }
        }
    }

    fun delete(onDone: () -> Unit) {
        if (saveJob?.isActive == true) return
        saveJob = viewModelScope.launch(c.failures) {
            val id = _form.value.id ?: return@launch
            // Deleted at once, with Undo (it waits in Recently Deleted too). Payments already logged stay.
            val s = c.repository.activeSubscription(id) ?: run { notFound.value = true; return@launch }
            c.repository.deleteSubscription(s)
            com.jlees.mibudget.ui.common.Notices.undo("Deleted ${s.name}") {
                c.appScope.launch { c.repository.restoreFromTrash(emptyList(), listOf(s.id)) }
            }
            finished = true
            photos.deleted()
            onDone()
        }
    }

    // Last in the class on purpose: the load below can finish before its first suspension (a quick database read),
    // so everything it touches (notFound, the form, the originals) must already be set up. Kotlin runs property
    // initialisers and init blocks top to bottom; above them, opening a saved item crashed on a null.
    init {
        viewModelScope.launch {
            val id = route.id
            if (id != null) {
                loadExisting(id)
            } else if (route.resume) {
                c.pendingAdds.get(ScanKind.SUBSCRIPTION)?.subscription?.let { _form.value = it.toForm() }
                recompute()
            } else {
                // In-memory hand-off from the scan screen, or (if Android closed mi. Budget meanwhile) the
                // scan saved for "resume".
                if (route.fromScan) (c.scanDraft.getAndSet(null) ?: c.pendingAdds.get(ScanKind.SUBSCRIPTION)?.scan?.let {
                    ScanDraft(it.toScanResult(c.brands::byId), it.receiptFile)
                })?.let { d ->
                    val r = d.result
                    val cycle = r.cycle ?: BillingCycle.MONTHLY
                    val today = LocalDate.now()
                    // Best anchor: the charge date on the receipt, else the next billing date.
                    val anchor = r.date ?: r.nextBillingDate ?: today
                    val next = r.nextBillingDate ?: cycle.nextOnOrAfter(anchor, today)
                    _form.update {
                        it.copy(
                            name = r.merchant ?: "",
                            // A scanned amount is what was actually charged → it goes in the total box.
                            price = PriceInputs.from(null, null, r.amountCents),
                            cycleUnit = cycle.unit, cycleCount = cycle.count,
                            anchorDate = anchor,
                            nextDueDate = next,
                            nextDueOverridden = r.nextBillingDate != null,
                            status = if (r.trialEndDate != null) SubscriptionStatus.TRIAL else SubscriptionStatus.ACTIVE,
                            trialEndDate = r.trialEndDate,
                            receiptFile = d.receiptFile,
                            fromScan = r.rawText.isNotBlank(),
                            scanText = r.rawText.ifBlank { null },
                        )
                    }
                    suggest()
                }
                recompute()
            }
            if (isNew) keepForResume()
        }
    }
}
