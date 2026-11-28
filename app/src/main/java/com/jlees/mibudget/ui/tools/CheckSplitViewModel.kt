package com.jlees.mibudget.ui.tools

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.domain.Check
import com.jlees.mibudget.domain.CheckSplitter
import com.jlees.mibudget.domain.CustomKind
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.SplitItem
import com.jlees.mibudget.domain.SplitMode
import com.jlees.mibudget.domain.SplitPerson
import com.jlees.mibudget.domain.SplitResult
import com.jlees.mibudget.domain.TipSpec
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.io.File
import com.jlees.mibudget.ui.components.ScanTextSection
import com.jlees.mibudget.scan.NanoStatus
import com.jlees.mibudget.scan.ScanEngine
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce

/** The text boxes for the bill's summary lines, kept as typed. */
data class BillInputs(
    val subtotal: String = "",
    val tax: String = "",
    val fees: String = "",
    /** Custom tip amount (used when the tip is a fixed amount rather than a percentage). */
    val tipAmount: String = "",
)

@OptIn(FlowPreview::class)
class CheckSplitViewModel(private val c: AppContainer) : ViewModel() {
    private fun id() = UUID.randomUUID().toString()

    private val _inputs = MutableStateFlow(BillInputs())
    val inputs: StateFlow<BillInputs> = _inputs.asStateFlow()

    private val _check = MutableStateFlow(
        Check(people = listOf(SplitPerson(id(), ""), SplitPerson(id(), "")))
    )
    val check: StateFlow<Check> = _check.asStateFlow()

    val result: StateFlow<SplitResult> = _check.map { CheckSplitter.split(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CheckSplitter.split(_check.value))

    val scanning = MutableStateFlow(false)
    /** e.g. "Found 7 items with Gemini Nano". */
    val scanSummary = MutableStateFlow<String?>(null)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    // ---------------------------------------------------------------- scanning

    /** The receipt photo (a private copy, so rescans and "pick up where you left off" work). */
    val image = MutableStateFlow<File?>(null)

    /** A new photo: keep a copy, then read it with the scanner chosen in Settings. */
    fun scan(uri: Uri) = viewModelScope.launch {
        scanning.value = true
        val copy = runCatching { store.keepImage(uri) }.getOrNull()
        if (copy != null) image.value = copy
        read(if (copy != null) Uri.fromFile(copy) else uri, engine = null)
    }

    /** Rescan: reads the same photo again with Google's text reader (ML Kit). */
    fun rescan() = rescanWith(ScanEngine.STANDARD)

    /** Advanced Rescan: reads it with Gemini Nano (on phones that have it). */
    fun advancedRescan() = rescanWith(ScanEngine.GEMINI_NANO)

    private fun rescanWith(engine: ScanEngine) = viewModelScope.launch {
        val file = image.value?.takeIf { it.isFile } ?: run {
            messages.tryEmit("That photo is gone. Scan it again")
            return@launch
        }
        scanning.value = true
        read(Uri.fromFile(file), engine)
    }

    private suspend fun read(uri: Uri, engine: ScanEngine?) {
        scanning.value = true
        runCatching { c.itemScanner.scan(uri, engine) }
            .onSuccess { outcome -> apply(outcome) }
            .onFailure { messages.tryEmit("Couldn't read that picture") }
        scanning.value = false
    }

    /** What the last scan read (for "View text"). */
    val scanText = MutableStateFlow<List<ScanTextSection>>(emptyList())

    private fun apply(outcome: com.jlees.mibudget.scan.ItemScanner.Outcome) {
        scanText.value = listOfNotNull(
            outcome.aiReply?.let { ScanTextSection("AI model's answer", it) },
            outcome.ocrText.takeIf { it.isNotBlank() }?.let { ScanTextSection("Google's text reader", it) },
        )
        // "5 Burgers $50" becomes five $10 burgers, so each can go to a different person.
        val r = outcome.receipt.splitUnits()
        if (r.isEmpty) {
            messages.tryEmit("No items found. Try a closer photo")
        } else {
            // Only replace what the scan actually found: a scan that read the totals but no items
            // keeps the items you typed, and your tip choice stays unless a real tip was printed.
            val foundTip = r.tipCents?.takeIf { it > 0 }
            _check.update { ch ->
                ch.copy(
                    items = if (r.items.isNotEmpty()) r.items.map { SplitItem(id(), it.name, it.priceCents, it.qty) } else ch.items,
                    subtotalOverride = r.subtotalCents ?: ch.subtotalOverride,
                    taxCents = r.taxCents ?: ch.taxCents,
                    feesCents = r.feesCents ?: ch.feesCents,
                    tip = if (foundTip != null) TipSpec(percent = null, amountCents = foundTip) else ch.tip,
                )
            }
            val before = _inputs.value
            _inputs.value = before.copy(
                subtotal = r.subtotalCents?.let(Money::toInput) ?: before.subtotal,
                tax = r.taxCents?.let(Money::toInput) ?: before.tax,
                fees = r.feesCents?.let(Money::toInput) ?: before.fees,
                tipAmount = foundTip?.let(Money::toInput) ?: before.tipAmount,
            )
            val n = r.items.size
            scanSummary.value = "Found ${com.jlees.mibudget.domain.plural(n, "item")} with ${outcome.readWith} — check them below."
        }
        outcome.note?.let { messages.tryEmit(it) }
    }

    // ---------------------------------------------------------------- rescan options

    data class RescanState(val nanoReady: Boolean = false)

    val rescanState = MutableStateFlow(RescanState())

    /** Re-checked whenever the screen is in view (Gemini Nano can become ready later). */
    /** True once Gemini Nano's answer can't change any more (ready, or not on this phone), so checking can stop. */
    suspend fun refreshRescan(): Boolean {
        val status = c.nanoScanner.status()
        rescanState.value = RescanState(nanoReady = status == NanoStatus.READY)
        return status.settled
    }

    // ---------------------------------------------------------------- saving progress

    private val store = SplitStore(c.context)

    /** A split saved from last time, offered as "pick up where you left off". */
    val resumeOffer = MutableStateFlow<SavedSplit?>(null)
    /** Saving starts once any "resume?" question is answered, so it can't overwrite the saved split. */
    private var saving = false

    init {
        viewModelScope.launch {
            val saved = store.load()
            if (saved != null && saved.isMeaningful) resumeOffer.value = saved else saving = true
            // Save as you go (debounced), so leaving the screen never loses your work.
            combine(_check, _inputs, image, scanSummary, scanText) { ch, inp, img, sum, txt -> SavedSplit.of(ch, inp, img, sum, txt) }
                .debounce(400)
                .collect { if (saving) store.save(it) }
        }
    }

    fun resume() {
        val saved = resumeOffer.value ?: return
        _check.value = saved.toCheck()
        _inputs.value = saved.toInputs()
        image.value = saved.image?.let(::File)?.takeIf { it.isFile }
        scanSummary.value = saved.summary
        scanText.value = saved.scanText.map { ScanTextSection(it.title, it.text) }
        resumeOffer.value = null
        saving = true
    }

    fun startFresh() {
        resumeOffer.value = null
        store.clear()
        saving = true
    }

    override fun onCleared() {
        // Last save on the way out (the debounced one may not have run yet), off the main thread: the save flushes to disk
        val last = if (saving) SavedSplit.of(_check.value, _inputs.value, image.value, scanSummary.value, scanText.value) else null
        c.appScope.launch {
            last?.let(store::saveNow)
            store.cleanupPhotos()
        }
    }

    // ---------------------------------------------------------------- people

    fun addPerson() = _check.update { it.copy(people = it.people + SplitPerson(id(), "")) }

    fun removePerson(personId: String) = _check.update { ch ->
        if (ch.people.size <= 1) ch
        else ch.copy(
            people = ch.people.filterNot { it.id == personId },
            items = ch.items.map { it.copy(people = it.people - personId) },
        )
    }

    /** Sets how many people are splitting (adds blank people or removes from the end). */
    fun setPeopleCount(n: Int) = _check.update { ch ->
        val target = n.coerceIn(1, 50)
        when {
            target > ch.people.size -> ch.copy(people = ch.people + (ch.people.size + 1..target).map { SplitPerson(id(), "") })
            target < ch.people.size -> {
                val keep = ch.people.take(target)
                val ids = keep.map { it.id }.toSet()
                ch.copy(people = keep, items = ch.items.map { it.copy(people = it.people.filter { p -> p in ids }.toSet()) })
            }
            else -> ch
        }
    }

    private fun updatePerson(personId: String, f: (SplitPerson) -> SplitPerson) =
        _check.update { ch -> ch.copy(people = ch.people.map { if (it.id == personId) f(it) else it }) }

    fun renamePerson(personId: String, name: String) = updatePerson(personId) { it.copy(name = name.take(30)) }
    fun setSharesTip(personId: String, on: Boolean) = updatePerson(personId) { it.copy(sharesTip = on) }
    fun setCustom(personId: String, text: String) =
        updatePerson(personId) { it.copy(custom = text.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(10)) }

    /** Custom split: give whatever's left to everyone who hasn't been given an amount yet. */
    fun splitRemainingEvenly() = _check.update { ch ->
        val empty = ch.people.filter { CheckSplitter.parseNumber(it.custom) == null }
        if (empty.isEmpty()) return@update ch
        val res = CheckSplitter.split(ch)
        val remaining = res.unassignedCents.coerceAtLeast(0)
        val each = if (ch.customKind == CustomKind.PERCENT) {
            val used = ch.people.sumOf { (CheckSplitter.parseNumber(it.custom)?.toDouble() ?: 0.0) }
            String.format(java.util.Locale.US, "%.2f", ((100.0 - used) / empty.size).coerceAtLeast(0.0))
        } else Money.toInput((remaining + empty.size - 1) / empty.size)
        ch.copy(people = ch.people.map { p -> if (p in empty) p.copy(custom = each) else p })
    }

    // ---------------------------------------------------------------- items

    fun saveItem(itemId: String?, name: String, priceCents: Long, qty: Int) = _check.update { ch ->
        val clean = name.trim().ifEmpty { "Item" }
        if (itemId == null) ch.copy(items = ch.items + SplitItem(id(), clean, priceCents, qty.coerceAtLeast(1)))
        else ch.copy(items = ch.items.map { if (it.id == itemId) it.copy(name = clean, priceCents = priceCents, qty = qty.coerceAtLeast(1)) else it })
    }

    fun removeItem(itemId: String) = _check.update { ch -> ch.copy(items = ch.items.filterNot { it.id == itemId }) }

    fun toggleAssignee(itemId: String, personId: String) = _check.update { ch ->
        ch.copy(items = ch.items.map { item ->
            if (item.id != itemId) item
            else item.copy(people = if (personId in item.people) item.people - personId else item.people + personId)
        })
    }

    /** Everyone shared it (or, if everyone already has it, clear it). */
    fun toggleEveryone(itemId: String) = _check.update { ch ->
        val all = ch.people.map { it.id }.toSet()
        ch.copy(items = ch.items.map { item ->
            if (item.id != itemId) item else item.copy(people = if (item.people.containsAll(all)) emptySet() else all)
        })
    }


    // ---------------------------------------------------------------- bill

    fun setSubtotal(text: String) {
        _inputs.update { it.copy(subtotal = text) }
        _check.update { it.copy(subtotalOverride = Money.parse(text)) }
    }

    fun setTax(text: String) {
        _inputs.update { it.copy(tax = text) }
        _check.update { it.copy(taxCents = Money.parse(text) ?: 0) }
    }

    fun setFees(text: String) {
        _inputs.update { it.copy(fees = text) }
        _check.update { it.copy(feesCents = Money.parse(text) ?: 0) }
    }

    fun setTipPercent(percent: Double) = _check.update { it.copy(tip = TipSpec(percent = percent)) }

    fun setTipAmount(text: String) {
        _inputs.update { it.copy(tipAmount = text) }
        _check.update { it.copy(tip = TipSpec(percent = null, amountCents = Money.parse(text) ?: 0)) }
    }

    fun setMode(mode: SplitMode) = _check.update { it.copy(mode = mode) }
    fun setCustomKind(kind: CustomKind) = _check.update { ch -> ch.copy(customKind = kind, people = ch.people.map { it.copy(custom = "") }) }
    fun setTipByOrder(on: Boolean) = _check.update { it.copy(tipByOrder = on) }

    /** Start over with two people and an empty bill. */
    fun reset() {
        _inputs.value = BillInputs()
        _check.value = Check(people = listOf(SplitPerson(id(), ""), SplitPerson(id(), "")))
        scanSummary.value = null
        scanText.value = emptyList()
        image.value?.delete()
        image.value = null
        store.clear()
    }

    /** Plain-text summary for sharing to a group chat. */
    fun summary(): String {
        val ch = _check.value
        val r = result.value
        return buildString {
            appendLine("Bill: ${Money.format(ch.totalCents)} (tip ${Money.format(ch.tipCents)})")
            r.shares.forEach { s ->
                append("• ${displayName(r.shares.indexOf(s), s.person)}: ${Money.format(s.totalCents)}")
                if (ch.mode == SplitMode.ITEMS && s.lines.isNotEmpty()) {
                    append(" — ")
                    append(s.lines.joinToString(", ") { (item, part) ->
                        val shared = item.people.size > 1 || item.people.isEmpty()
                        item.name + if (shared) " (shared ${CheckSplitter.format(part)})" else ""
                    })
                }
                appendLine()
            }
            if (r.roundingExtraCents > 0) appendLine("(Rounded up to the cent: +${Money.format(r.roundingExtraCents)})")
            append("Split with mi. Budget")
        }
    }
}

/** What to call someone in results: their name, or "Person 2" if they didn't type one. */
fun displayName(index: Int, p: SplitPerson): String = p.name.trim().ifEmpty { "Person ${index + 1}" }
