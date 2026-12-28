package com.jlees.mibudget.ui.purchases

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.displayName
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.icons.Brand
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.scan.ScanDraft
import com.jlees.mibudget.data.toScanResult
import com.jlees.mibudget.scan.ScanKind
import com.jlees.mibudget.ui.navigation.PurchaseEditRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/** A card or account a payment text named that isn't one of the payment methods yet. */
data class MethodHint(val bank: String?, val last4: String)

data class PurchaseForm(
    val id: String? = null,
    val merchant: String = "",
    val amountText: String = "",
    val isRefund: Boolean = false,
    val date: LocalDate = LocalDate.now(),
    val categoryId: String? = null,
    /** True once the user picked a category themselves — stop auto-suggesting. */
    val categoryTouched: Boolean = false,
    val suggestedCategoryId: String? = null,
    val note: String = "",
    /** Name snapshot (legacy free text, or the saved method's name). */
    val paymentMethod: String = "",
    val paymentMethodId: String? = null,
    /** True once the user picked a method — stop auto-suggesting. */
    val paymentTouched: Boolean = false,
    val brandKey: String? = null,
    val receiptFile: String? = null,
    val source: PurchaseSource = PurchaseSource.MANUAL,
    val subscriptionId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Alternatives found by the scanner. */
    val amountCandidates: List<Long> = emptyList(),
    val scanText: String? = null,
    val loaded: Boolean = false,
    /** How much of it was refunded, and when (kept through edits; changed with Refund). */
    val refundedCents: Long = 0,
    val refundedOn: LocalDate? = null,
    /** From a payment text or statement: a card or account none of the payment methods has (offered as "Add It"). */
    val methodHint: MethodHint? = null,
) {
    val amountCents: Long? get() = Money.parse(amountText)
    /** $0 is allowed (a freebie, or a fully discounted receipt). */
    val canSave: Boolean get() = merchant.isNotBlank() && (amountCents ?: -1) >= 0
    /**
     * The method last used at this merchant may be filled in: not once the user picked one, nor when a payment text named
     * a card of its own (that card, offered as "Add It", beats the merchant's usual one).
     */
    val suggestsPaymentMethod: Boolean get() = !paymentTouched && methodHint == null
}

@OptIn(FlowPreview::class)
class PurchaseEditViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val route = handle.toRoute<PurchaseEditRoute>()
    val isNew = route.id == null

    /** Saved or discarded: stop offering to resume it. */
    private var finished = false

    /** Which receipt photos this visit created / the saved purchase owns (see [com.jlees.mibudget.data.ReceiptSession]). */
    private val photos = c.receiptSession()

    /** This editor has saved the current "resume" entry (so clearing the form may remove it). */
    private var ownsPending = false

    /** Set once the editor has loaded and started keeping an unfinished copy for "Resume". */
    private var startForm: PurchaseForm? = null

    private fun PurchaseEntity.toForm() = PurchaseForm(
        id = id, merchant = merchant, amountText = Money.toInput(kotlin.math.abs(amountCents)),
        isRefund = amountCents < 0, date = date, categoryId = categoryId, categoryTouched = true,
        note = note, paymentMethod = paymentMethod, paymentMethodId = paymentMethodId, paymentTouched = true,
        brandKey = brandKey, receiptFile = receiptFile,
        source = source, subscriptionId = subscriptionId, createdAt = createdAt, loaded = true,
        refundedCents = refundedCents, refundedOn = refundedOn,
    )

    private val cachedInitial = route.id?.let(c.repository::cachedPurchase)?.also { photos.stored = it.receiptFile }
    private val _form = MutableStateFlow(
        cachedInitial?.toForm() ?: PurchaseForm(
            categoryId = route.categoryId,
            categoryTouched = route.categoryId != null,
            date = com.jlees.mibudget.data.isoDate(route.date) ?: LocalDate.now(),
        )
    )
    val form: StateFlow<PurchaseForm> = _form.asStateFlow()

    val tree: StateFlow<CategoryTree> = c.repository.categoryTree.stateIn(viewModelScope, SharingStarted.Eagerly, c.repository.latestCategoryTree)
    val merchants = c.repository.merchants.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val paymentMethods = c.repository.paymentMethods.stateIn(viewModelScope, SharingStarted.Eagerly, c.repository.latestPaymentMethods)


    // ---------------------------------------------------------------- resume




    /**
     * While adding a new purchase, keep the form so leaving it can be undone with "Resume".
     * A blank editor you just glanced at doesn't replace an earlier unfinished one: saving starts
     * once you change something (or right away when it came from a scan or a resume).
     */
    private suspend fun keepForResume() {
        startForm = _form.value
        _form.debounce(300).collect { f -> if (!finished) keepNow(f) }
    }

    /** Saves [f] as the unfinished purchase if it's worth resuming. Returns whether it did. */
    private fun keepNow(f: PurchaseForm): Boolean {
        if (!f.loaded) return false
        // Anything you've entered counts — a name, price, date, category, payment method, icon,
        // note, photo or the refund switch — not just a price.
        val meaningful = f.userData() != blankForm().userData()
        if (!meaningful) {
            // Emptied out (e.g. a resumed one cleared and its photo removed): nothing left to resume.
            if (ownsPending || route.resume) c.pendingAdds.clear(ScanKind.PURCHASE, deleteReceipt = true)
            ownsPending = false
            return false
        }
        c.pendingAdds.put(ScanKind.PURCHASE, com.jlees.mibudget.data.PendingAdd(purchase = f.toPending()))
        ownsPending = true
        return true
    }

    /** A new purchase as it opens, before you've touched anything. */
    private fun blankForm() = PurchaseForm(
        categoryId = route.categoryId,
        date = com.jlees.mibudget.data.isoDate(route.date) ?: LocalDate.now(),
    )

    /** The fields you fill in (not bookkeeping like suggestions or timestamps). */
    private fun PurchaseForm.userData() = listOf(
        merchant.trim(), amountText.trim(), isRefund, date, categoryId, note.trim(),
        paymentMethodId, paymentMethod.trim(), brandKey, receiptFile,
    )

    /** Throw the unfinished purchase away (photo included). */
    fun discard(onDone: () -> Unit) {
        finished = true
        c.pendingAdds.clear(ScanKind.PURCHASE, deleteReceipt = true)
        photos.drop(_form.value.receiptFile)
        photos.abandon(keep = null)
        onDone()
    }

    override fun onCleared() {
        val f = _form.value
        when {
            // Editing a saved purchase and leaving without saving: drop photos attached meanwhile.
            !isNew -> photos.abandon(keep = null)
            finished -> photos.abandon(keep = null)
            // A new purchase you left: the "resume" entry keeps it (photo included) — written now,
            // since the debounced save may not have run yet.
            else -> photos.abandon(keep = if (startForm != null && keepNow(f)) f.receiptFile else null)
        }
    }

    private fun PurchaseForm.toPending() = com.jlees.mibudget.data.PendingPurchase(
        merchant = merchant, amountText = amountText, isRefund = isRefund, date = date.toString(),
        categoryId = categoryId, categoryTouched = categoryTouched, note = note,
        paymentMethod = paymentMethod, paymentMethodId = paymentMethodId, paymentTouched = paymentTouched,
        brandKey = brandKey, receiptFile = receiptFile, source = source.name,
        amountCandidates = amountCandidates, scanText = scanText.takeIf { source != PurchaseSource.SMS },
        hintBank = methodHint?.bank, hintLast4 = methodHint?.last4,
    )

    private fun com.jlees.mibudget.data.PendingPurchase.toForm() = PurchaseForm(
        merchant = merchant, amountText = amountText, isRefund = isRefund,
        date = com.jlees.mibudget.data.isoDate(date) ?: LocalDate.now(),
        categoryId = categoryId, categoryTouched = categoryTouched, note = note,
        paymentMethod = paymentMethod, paymentMethodId = paymentMethodId, paymentTouched = paymentTouched,
        brandKey = brandKey, receiptFile = receiptFile,
        source = com.jlees.mibudget.data.enumOr(source, PurchaseSource.MANUAL),
        amountCandidates = amountCandidates, scanText = scanText, loaded = true,
        methodHint = hintLast4?.let { MethodHint(hintBank, it) },
    )

    /** The item this editor was opened for doesn't exist (any more). */
    val notFound = kotlinx.coroutines.flow.MutableStateFlow(false)

    private suspend fun loadExisting(id: String) {
        val found = c.repository.activePurchase(id)
        notFound.value = found == null
        found?.let { p ->
            photos.stored = p.receiptFile
            _form.value = p.toForm()
        }
    }

    /** Leave edit mode without saving: put back what's stored. */
    fun reload() = viewModelScope.launch {
        photos.abandon(keep = null)
        route.id?.let { loadExisting(it) }
    }

    private var suggestJob: Job? = null

    fun setMerchant(v: String) {
        _form.update { it.copy(merchant = v) }
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch { delay(350); suggest() }
    }

    private suspend fun suggest() {
        val f = _form.value
        val s = c.repository.suggestCategory(f.merchant, f.brandKey)
        _form.update {
            if (!it.categoryTouched) it.copy(categoryId = s, suggestedCategoryId = s) else it.copy(suggestedCategoryId = s)
        }
        if (_form.value.suggestsPaymentMethod) {
            val pm = c.repository.suggestPaymentMethod(f.merchant)
            if (pm != null) _form.update { if (it.suggestsPaymentMethod) it.copy(paymentMethodId = pm) else it }
        }
    }

    fun setAmount(v: String) = _form.update { it.copy(amountText = v) }
    fun setRefund(v: Boolean) = _form.update { it.copy(isRefund = v) }
    fun setDate(v: LocalDate) = _form.update { it.copy(date = v) }
    fun setCategory(id: String?) = _form.update { it.copy(categoryId = id, categoryTouched = true) }
    fun setNote(v: String) = _form.update { it.copy(note = v) }
    fun setPaymentMethodId(id: String?) = _form.update { it.copy(paymentMethodId = id, paymentTouched = true, paymentMethod = if (id == null) "" else it.paymentMethod) }

    suspend fun createPaymentMethod(m: PaymentMethodEntity) = c.repository.savePaymentMethod(m)

    private var hintJob: Job? = null

    /**
     * "Add It": the card or account a payment text named becomes a payment method ("HDFC ••1234", its icon matched
     * from the bank's name) and is picked for this purchase.
     */
    fun addHintedMethod() {
        if (hintJob?.isActive == true) return
        val h = _form.value.methodHint ?: return
        hintJob = viewModelScope.launch(c.failures) {
            val name = h.bank ?: "Card"
            val icon = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                c.brands.matchPayment(name)?.takeIf { c.brands.hasIcon(it) }?.let { "brand:${it.id}" } ?: "generic:card"
            }
            val m = PaymentMethodEntity(name = name, icon = icon, last4 = h.last4, sortOrder = paymentMethods.value.size)
            c.repository.savePaymentMethod(m)
            _form.update { it.copy(paymentMethodId = m.id, paymentMethod = m.name, paymentTouched = true, methodHint = null) }
        }
    }
    suspend fun importPaymentIcon(uri: Uri): String = c.paymentIcons.importImage(uri)
    /** Icon picked in the icon sheet. Picking a logo also fills an empty name and the category. */
    fun setIcon(ref: String?, brand: Brand?) {
        _form.update { it.copy(brandKey = ref, merchant = if (brand != null && it.merchant.isBlank()) brand.name else it.merchant) }
        if (brand != null && !_form.value.categoryTouched) viewModelScope.launch {
            c.repository.categoryForBrand(brand)?.let { id ->
                _form.update { if (!it.categoryTouched) it.copy(categoryId = id, suggestedCategoryId = id) else it.copy(suggestedCategoryId = id) }
            }
        }
    }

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

    private var saveJob: Job? = null

    /**
     * Saves once: extra taps while a save is running (or after a new item was already added) are
     * ignored. A quick double tap used to add the same item twice.
     */
    fun save(onDone: () -> Unit) {
        if (saveJob?.isActive == true || (isNew && finished)) return
        saveJob = saveNow(onDone)
    }

    private fun saveNow(onDone: () -> Unit) = viewModelScope.launch(c.failures) {
        val f = _form.value
        // Deleted somewhere else while this was open: saving would bring it back.
        route.id?.let { id -> if (c.repository.activePurchase(id) == null) { notFound.value = true; return@launch } }
        val cents = f.amountCents ?: return@launch
        val base = PurchaseEntity(
            merchant = f.merchant.trim(),
            amountCents = if (f.isRefund) -cents else cents,
            date = f.date,
            categoryId = f.categoryId,
            note = f.note.trim(),
            paymentMethod = f.paymentMethodId?.let { id -> paymentMethods.value.firstOrNull { it.id == id }?.displayName } ?: f.paymentMethod.trim(),
            paymentMethodId = f.paymentMethodId,
            brandKey = f.brandKey,
            receiptFile = f.receiptFile,
            source = f.source,
            subscriptionId = f.subscriptionId,
            createdAt = f.createdAt,
        ).let { e ->
            // an edited amount keeps its refund, up to the new amount (Refunds.apply keeps it in range)
            if (f.refundedCents == 0L) e else com.jlees.mibudget.domain.Refunds.apply(e, f.refundedCents, f.refundedOn ?: LocalDate.now())
        }
        val saved = if (f.id != null) base.copy(id = f.id) else base
        c.repository.savePurchase(saved)
        photos.saved(f.receiptFile) // frees a replaced photo
        if (isNew) {
            finished = true
            c.pendingAdds.clear(ScanKind.PURCHASE, deleteReceipt = false) // the purchase owns the photo now
        } else {
            _form.update {
                it.copy(
                    merchant = saved.merchant,
                    amountText = Money.toInput(kotlin.math.abs(saved.amountCents)),
                    isRefund = saved.amountCents < 0,
                    note = saved.note,
                    paymentMethod = saved.paymentMethod,
                    refundedCents = saved.refundedCents,
                    refundedOn = saved.refundedOn,
                )
            }
        }
        onDone()
    }

    private var refundJob: Job? = null

    /**
     * Refunds [cents] of the stored purchase (0 takes the refund off), with Undo. It stays in history; only what's left
     * counts toward budgets and charts.
     */
    fun refund(cents: Long) {
        if (refundJob?.isActive == true) return
        refundJob = viewModelScope.launch(c.failures) {
            val id = _form.value.id ?: return@launch
            val before = c.repository.activePurchase(id) ?: run { notFound.value = true; return@launch }
            c.repository.refundPurchase(before, cents)
            loadExisting(id)
            val msg = when {
                cents == 0L -> "Refund removed"
                cents >= before.amountCents -> "Refunded ${before.merchant}"
                else -> "Refunded ${com.jlees.mibudget.domain.Money.format(cents)}"
            }
            val prevRefunded = before.refundedCents
            val prevRefundedOn = before.refundedOn
            val vmRef = java.lang.ref.WeakReference(this@PurchaseEditViewModel)
            com.jlees.mibudget.ui.common.Notices.undo(msg) {
                c.appScope.launch(c.failures) {
                    val latest = c.repository.activePurchase(id) ?: return@launch
                    val restored = if (prevRefunded == 0L) latest.copy(refundedCents = 0L, refundedOn = null)
                        else com.jlees.mibudget.domain.Refunds.apply(latest, prevRefunded, prevRefundedOn ?: LocalDate.now())
                    c.repository.savePurchase(restored)
                    vmRef.get()?.reload()
                }
            }
        }
    }

    fun delete(onDone: () -> Unit) {
        if (saveJob?.isActive == true) return
        saveJob = viewModelScope.launch(c.failures) {
            val id = _form.value.id ?: return@launch
            // Deleted at once, with Undo (it waits in Recently Deleted too), as everywhere in mi.
            val p = c.repository.activePurchase(id) ?: run { notFound.value = true; return@launch }
            c.repository.deletePurchase(p)
            com.jlees.mibudget.ui.common.Notices.undo("Deleted ${p.merchant}") {
                c.appScope.launch { c.repository.restoreFromTrash(listOf(p.id), emptyList()) }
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
                val p = c.pendingAdds.get(ScanKind.PURCHASE)?.purchase
                _form.value = p?.toForm() ?: _form.value.copy(loaded = true)
            } else if (route.fromScan) {
                // The scan screen's hand-off is in memory; if Android closed mi. Budget meanwhile, use the
                // scan saved for "resume" instead.
                val d = c.scanDraft.getAndSet(null) ?: c.pendingAdds.get(ScanKind.PURCHASE)?.scan?.let {
                    ScanDraft(it.toScanResult(c.brands::byId), it.receiptFile)
                }
                if (d != null) {
                    val r = d.result
                    val scanned = r.rawText.isNotBlank()
                    _form.update {
                        it.copy(
                            merchant = r.merchant ?: "",
                            amountText = r.amountCents?.let(Money::toInput) ?: "",
                            isRefund = r.isRefund,
                            date = r.date ?: LocalDate.now(),
                            receiptFile = d.receiptFile,
                            source = d.source ?: if (scanned) PurchaseSource.SCAN else PurchaseSource.MANUAL,
                            amountCandidates = r.amountCandidates,
                            scanText = r.rawText.ifBlank { null },
                            categoryTouched = false, // the scan's category is only suggested
                            loaded = true,
                        )
                    }
                    // a payment text names its card or account: picked when it's one of yours, else offered to add
                    d.last4?.let { last4 ->
                        val mine = c.repository.paymentMethods.first().firstOrNull { !it.archived && it.last4 == last4 }
                        _form.update {
                            if (mine != null) it.copy(paymentMethodId = mine.id, paymentMethod = mine.name, paymentTouched = true)
                            else it.copy(methodHint = MethodHint(d.bank, last4))
                        }
                    }
                    suggest()
                } else _form.update { it.copy(loaded = true) }
            } else _form.update { it.copy(loaded = true) }
            if (isNew) keepForResume()
        }
    }
}
