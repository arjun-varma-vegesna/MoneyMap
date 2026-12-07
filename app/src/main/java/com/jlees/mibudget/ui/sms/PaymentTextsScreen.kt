// From Messages: the payment texts on this phone, for as far back as you pick each time. Tap one to check it in the
// purchase editor (filled in, as after a scan); a refund is applied to the purchase it refunds, with Undo. The same list
// opens from the start screen's "Found in Messages".
package com.jlees.mibudget.ui.sms

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.sms.FoundText
import com.jlees.mibudget.sms.toScanDraft
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.common.Sym
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** How far back the list looks: picked each time, at the top of the list. */
enum class TextRange(val label: String, val days: Long) { WEEK("7 Days", 7), MONTH("30 Days", 30), QUARTER("3 Months", 91) }

class PaymentTextsViewModel(private val c: AppContainer) : ViewModel() {
    val range = MutableStateFlow(TextRange.MONTH)
    /** Null while reading. */
    val found = MutableStateFlow<List<FoundText>?>(null)
    val permitted = MutableStateFlow(c.paymentTexts.hasPermission())
    val enabled = MutableStateFlow(true)

    init {
        // opening the list is seeing what's new: the start screen's card counts from here
        viewModelScope.launch(c.failures) { c.settings.update { it.copy(paymentTextsSeenAt = System.currentTimeMillis()) } }
    }

    private var loading: kotlinx.coroutines.Job? = null

    /**
     * Reads the inbox for the range picked: what the rules read shows at once, then Gemini Nano's reads of the rest join
     * it. A newer load (another range, coming back) replaces one still running, so an older range never lands last.
     */
    fun load() {
        loading?.cancel()
        loading = viewModelScope.launch {
            try {
                permitted.value = c.paymentTexts.hasPermission()
                enabled.value = c.settings.current().readPaymentTexts
                if (!permitted.value || !enabled.value) { found.value = emptyList(); return@launch }
                found.value = null
                val since = System.currentTimeMillis() - range.value.days * 86_400_000L
                found.value = c.paymentTexts.find(since, useAi = false).withoutDismissed()
                if (c.nanoScanner.readyAsScanner(c.settings)) found.value = c.paymentTexts.find(since, useAi = true).withoutDismissed()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                found.value = emptyList()
                com.jlees.mibudget.ui.common.Notices.show("Couldn't read messages")
            }
        }
    }

    fun setRange(r: TextRange) { if (r != range.value) { range.value = r; load() } }

    /** Asked and allowed (here or in Settings): reading turns on. */
    fun turnOn() = viewModelScope.launch(c.failures) { c.settings.update { it.copy(readPaymentTexts = true) }; load() }

    /** Dismissed while this list is open: a read that started before (Gemini Nano's, still going) doesn't bring them back. */
    private val dismissedHere = java.util.Collections.synchronizedSet(HashSet<String>())
    private fun List<FoundText>.withoutDismissed() = filterNot { it.id in dismissedHere }

    /** Not a purchase you want: it isn't offered again. */
    fun dismiss(t: FoundText) {
        dismissedHere += t.id
        found.update { it?.minus(t) }
        viewModelScope.launch(c.failures) { c.settings.update { it.copy(paymentTextsDismissed = it.paymentTextsDismissed + t.id) } }
    }

    /** A purchase from [t], handed to the editor the way a scan is (filled in, nothing saved until Add). */
    fun prepare(t: FoundText) { c.scanDraft.set(t.text.toScanDraft(t.body, c.brands)) }

    private var refundJob: kotlinx.coroutines.Job? = null

    /** Money that came in, applied as a refund of the purchase it matches (on top of any refund already there), with Undo. */
    fun refund(t: FoundText) {
        if (refundJob?.isActive == true) return
        val p = t.refundOf ?: return
        refundJob = viewModelScope.launch(c.failures) {
            val latest = c.repository.activePurchase(p.id) ?: run { load(); return@launch }
            val nextRefund = (latest.refundedCents + t.text.amountCents).coerceAtMost(latest.amountCents)
            c.repository.refundPurchase(latest, nextRefund)
            val prevRefunded = latest.refundedCents
            val prevRefundedOn = latest.refundedOn
            val vmRef = java.lang.ref.WeakReference(this@PaymentTextsViewModel)
            com.jlees.mibudget.ui.common.Notices.undo("Refunded ${latest.merchant}") {
                c.appScope.launch(c.failures) {
                    val cur = c.repository.activePurchase(latest.id) ?: return@launch
                    val restored = if (prevRefunded == 0L) cur.copy(refundedCents = 0L, refundedOn = null)
                        else com.jlees.mibudget.domain.Refunds.apply(cur, prevRefunded, prevRefundedOn ?: java.time.LocalDate.now())
                    c.repository.savePurchase(restored)
                    vmRef.get()?.load()
                }
            }
            load()
        }
    }
}

@Composable
fun PaymentTextsScreen(onBack: () -> Unit, onEdit: () -> Unit, vm: PaymentTextsViewModel = viewModel(factory = AppViewModels.Factory)) {
    val found by vm.found.collectAsStateWithLifecycle()
    val range by vm.range.collectAsStateWithLifecycle()
    val permitted by vm.permitted.collectAsStateWithLifecycle()
    val enabled by vm.enabled.collectAsStateWithLifecycle()
    val ask = rememberSmsAsk { vm.turnOn() }
    // read again when coming back (a purchase just added from the list is marked; permission given in Android's settings)
    LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { vm.load() }
    val cs = MaterialTheme.colorScheme
    com.jlees.mibudget.ui.common.MiScaffold(title = "Payment Texts", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (!permitted || !enabled) {
                item {
                    com.jlees.mibudget.ui.common.EmptyLine(Sym.Sms, "Read Your Payment Texts", action = {
                        androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Text("mi. Budget can find bank and payment texts on this phone and offer them as purchases. Nothing leaves your phone.",
                                Modifier.padding(horizontal = 32.dp, vertical = 8.dp), color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            Button(onClick = ask, Modifier.padding(top = 8.dp)) { Text("Allow") }
                        }
                    })
                }
                return@LazyColumn
            }
            item {
                com.jlees.mibudget.ui.common.ConnectedChoice(TextRange.entries.map { it to it.label }, range,
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) { vm.setRange(it) }
            }
            val list = found
            when {
                list == null -> item { com.jlees.mibudget.ui.common.BoneRows(4) }
                list.isEmpty() -> item { com.jlees.mibudget.ui.common.EmptyLine(Sym.Sms, "No Payment Texts") }
                else -> items(list, key = { it.id }) { t -> TextRow(t, onOpen = {
                    if (t.refundOf != null) vm.refund(t) else { vm.prepare(t); onEdit() }
                }, onDismiss = { vm.dismiss(t) }) }
            }
        }
    }
}

/** One payment text: who and how much, its card and day, and whether it's already a purchase or a refund. */
@Composable
private fun TextRow(t: FoundText, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val p = t.text
    com.jlees.mibudget.ui.common.MiListRow(
        title = t.refundOf?.let { "Refund · ${it.merchant}" } ?: p.merchant ?: p.bank ?: "Payment",
        lead = buildAnnotatedString {
            withStyle(SpanStyle(color = cs.primary)) { append((if (p.out) "" else "+") + Money.format(p.amountCents)) }
        },
        details = buildAnnotatedString {
            append(listOfNotNull(
                if (t.added) "Added" else null,
                p.originalCents?.let { o -> p.currency?.let { Money.formatIn(o, it) } },
                p.bank?.let { b -> p.last4?.let { "$b ••$it" } ?: b } ?: p.last4?.let { "••$it" },
                com.jlees.mibudget.ui.components.dayLabel(p.date),
                if (p.byAi) "Read by Gemini Nano" else null,
            ).joinToString(" · "))
        },
        leading = { com.jlees.mibudget.ui.components.ItemIcon(null, t.refundOf?.merchant ?: p.merchant ?: p.bank ?: "?", null) },
        onClick = onOpen,
        dim = t.added,
        trailing = { IconButton(onClick = onDismiss) { Icon(Sym.Close, "Dismiss", tint = cs.onSurfaceVariant) } },
    )
}
