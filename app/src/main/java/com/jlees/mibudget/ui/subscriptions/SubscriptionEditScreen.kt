package com.jlees.mibudget.ui.subscriptions

import com.jlees.mibudget.ui.common.scrollingPage
import com.jlees.mibudget.ui.common.MiDialog

import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.FormNote
import com.jlees.mibudget.ui.common.bleed

import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import com.jlees.mibudget.data.db.SubscriptionPeriodEntity
import com.jlees.mibudget.data.db.cycle
import java.time.LocalDate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.domain.BillingCycle
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.PriceField
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.components.AmountField
import com.jlees.mibudget.ui.components.ItemIconSheet
import com.jlees.mibudget.ui.components.IconSheetMode
import com.jlees.mibudget.ui.components.CategoryField
import com.jlees.mibudget.ui.common.ConfirmDialog
import com.jlees.mibudget.ui.components.DateField
import com.jlees.mibudget.ui.components.MediumDate
import com.jlees.mibudget.ui.components.ItemIcon
import com.jlees.mibudget.ui.components.ReceiptSection
import com.jlees.mibudget.ui.components.PaymentMethodField

@Composable
fun SubscriptionEditScreen(
    onBack: () -> Unit,
    onOpenPurchase: (String) -> Unit,
    vm: SubscriptionEditViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val form by vm.form.collectAsStateWithLifecycle()
    val notFound by vm.notFound.collectAsStateWithLifecycle()
    if (notFound) {
        com.jlees.mibudget.ui.components.ItemNotFound("Subscription Not Found", onBack)
        return
    }
    val tree by vm.tree.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    var brandPicker by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var showScanText by rememberSaveable { mutableStateOf(false) }
    var customCycle by rememberSaveable { mutableStateOf(false) }
    var showResume by rememberSaveable { mutableStateOf(false) }
    var editingPeriod by androidx.compose.runtime.remember { mutableStateOf<SubscriptionPeriodEntity?>(null) }
    val syncPrompt by vm.syncPrompt.collectAsStateWithLifecycle()
    val allMethods by vm.paymentMethods.collectAsStateWithLifecycle()
    // Existing subscriptions open as a read-only preview; the Edit button switches to the editor.
    var editing by rememberSaveable { mutableStateOf(vm.isNew) }
    val leaveEditing: () -> Unit = { vm.reload(); editing = false }
    // After saving an existing one, go back to its (refreshed) preview.
    val afterSave: () -> Unit = {
        if (vm.isNew) onBack() else { vm.reload(); editing = false }
    }
    val currentAfterSave by androidx.compose.runtime.rememberUpdatedState(afterSave)
    androidx.compose.runtime.LaunchedEffect(vm) { vm.saved.collect { currentAfterSave() } }

    // the summary and the editor are two pages: the editor slides in over the summary, and Back slides it away with
    // the finger (the system gesture or the Pill's swipe)
    val page: @Composable (Boolean) -> Unit = { asEditor ->
        com.jlees.mibudget.ui.common.MiScaffold(
            title = if (vm.isNew) "New Subscription" else if (asEditor) "Edit Subscription" else "Subscription",
            onBack = { if (asEditor && !vm.isNew) leaveEditing() else onBack() },
            // its actions (Edit, Delete; or Save) are the split Pill at the bottom, below. Leaving a new one keeps it for
            // "Resume"; the Pill's trash throws it away.
        ) { padding ->
            if (!asEditor) {
                SubscriptionPreview(
                    form, tree, history, allMethods,
                    receipt = form.receiptFile?.let(vm::receiptFile),
                    onOpenPurchase = onOpenPurchase,
                    modifier = Modifier.padding(top = padding.calculateTopPadding()), bottom = padding.calculateBottomPadding(),
                )
                return@MiScaffold
            }
            Column(
                Modifier.fillMaxSize().scrollingPage(padding, rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = com.jlees.mibudget.ui.common.PillSpace),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (form.fromScan) com.jlees.mibudget.ui.common.FormBanner(
                    Sym.DocumentScanner, "Filled In From Your Scan", "Check it over before you save.",
                    action = if (form.scanText != null) "View Text" else null, onAction = { showScanText = true },
                )

                // laid out as Settings: each section's rows one segmented block under its heading
                com.jlees.mibudget.ui.common.FormGroup {
                    // the service, with its picture (picked automatically as you type; tap it to choose another)
                    com.jlees.mibudget.ui.common.LabeledField(
                        label = "Service", value = form.name, onChange = vm::setName, placeholder = "Netflix, Spotify…",
                        keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = androidx.compose.ui.text.input.ImeAction.Next),
                        leading = {
                            com.jlees.mibudget.ui.common.IconTile(onClick = { brandPicker = true }) {
                                ItemIcon(form.brandKey, form.name.ifBlank { "?" }, form.categoryId?.let { tree.byId[it] }, size = 56.dp)
                            }
                        },
                    )
                    CategoryField(tree, form.categoryId, vm::setCategory, Modifier.fillMaxWidth())
                }
                val suggested = form.suggestedCategoryId
                if (suggested != null && suggested != form.categoryId) {
                    com.jlees.mibudget.ui.common.MiChip("Suggested: ${tree.byId[suggested]?.name ?: ""}", false, leading = Sym.AutoAwesome, role = androidx.compose.ui.semantics.Role.Button) { vm.setCategory(suggested) }
                }

                PriceSection(form, vm)

                FormHeading("Billing")
                val pastSummary by produceState(0 to 0L, form.anchorDate, form.cycleUnit, form.cycleCount, form.autoLog, form.status, form.trialEndDate, form.price, form.endDate, form.periods) {
                    value = vm.pastPaymentSummary()
                }
                val (pastCount, pastTotal) = pastSummary
                com.jlees.mibudget.ui.common.FormGroup {
                    val custom = customCycle || form.cycle !in BillingCycle.presets
                    com.jlees.mibudget.ui.common.FormRow(
                        Sym.Autorenew, "Billing Cycle",
                        subtitle = form.amountCents?.takeIf { form.cycle != BillingCycle.MONTHLY }?.let { cents ->
                            "≈ ${Money.format(form.cycle.monthlyCost(cents))} per month · ${Money.format(form.cycle.yearlyCost(cents))} per year"
                        },
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            com.jlees.mibudget.ui.common.ChipChoice(
                                BillingCycle.presets.map { it to it.label } + (null to "Custom"),
                                if (custom) null else form.cycle,
                                { p -> if (p == null) customCycle = true else { customCycle = false; vm.setCycle(p) } },
                            )
                            if (custom) CustomCycleRow(form.cycle, vm::setCycle)
                        }
                    }
                    DateField(if (form.status == SubscriptionStatus.TRIAL) "Started on (trial began)" else "Started on (first payment)", form.anchorDate, { it?.let(vm::setAnchor) }, Modifier.fillMaxWidth())
                    com.jlees.mibudget.ui.common.SwitchField(
                        "Next Payment Automatically", !form.nextDueOverridden, vm::setAutoNextDue,
                        subtitle = if (!form.nextDueOverridden) "${form.nextDueDate.format(MediumDate)} · ${dueLabel(form.nextDueDate).removePrefix("renews ")}"
                        else "Pick the next payment date yourself",
                        icon = Sym.Event,
                    )
                    if (form.nextDueOverridden) {
                        DateField("Next payment", form.nextDueDate, { it?.let(vm::setNextDue) }, Modifier.fillMaxWidth())
                    }
                }
                if (vm.isNew && pastCount > 0) FormNote(
                    "${com.jlees.mibudget.domain.plural(pastCount, "past payment")} since the start date will be added to your purchases" +
                        (if (pastTotal > 0L) " (${Money.format(pastTotal)} total)" else "") + ".",
                )

                FormHeading("Status")
                val stopped = form.status == SubscriptionStatus.PAUSED || form.status == SubscriptionStatus.CANCELLED
                com.jlees.mibudget.ui.common.FormGroup {
                    com.jlees.mibudget.ui.common.FormRow(Sym.Routine, "Status", subtitle = if (stopped) "Billing stops after the date below. Nothing before it changes." else null) {
                        com.jlees.mibudget.ui.common.ConnectedChoice(SubscriptionStatus.entries.map { it to it.label }, form.status) { s ->
                            val goingLive = s == SubscriptionStatus.ACTIVE || s == SubscriptionStatus.TRIAL
                            // Turning a stopped subscription back on = resume on a date (keeps the past intact).
                            if (goingLive && vm.needsResume) showResume = true else vm.setStatus(s)
                        }
                    }
                    if (stopped) DateField("Last billed / stopped on", form.endDate, { it?.let(vm::setEndDate) }, Modifier.fillMaxWidth())
                    if (form.status == SubscriptionStatus.TRIAL) DateField("Trial ends", form.trialEndDate, vm::setTrialEnd, Modifier.fillMaxWidth(), allowClear = true)
                }
                if (stopped && !vm.isNew) FilledTonalButton(onClick = { showResume = true }) {
                    Icon(Sym.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Resume on a Date…")
                }

                FormHeading("Payments")
                val defaultDays by vm.defaultReminderDays.collectAsStateWithLifecycle()
                val methods by vm.paymentMethods.collectAsStateWithLifecycle()
                com.jlees.mibudget.ui.common.FormGroup {
                    com.jlees.mibudget.ui.common.SwitchField(
                        "Auto-log Payments", form.autoLog, vm::setAutoLog,
                        subtitle = "A purchase on each billing date, so it counts toward your budgets", icon = Sym.Payments,
                    )
                    com.jlees.mibudget.ui.common.FormRow(Sym.Notifications, "Renewal Reminder") {
                        com.jlees.mibudget.ui.common.ChipChoice(
                            listOf<Pair<Int?, String>>(
                                null to "Default (${daysLabel(defaultDays)})",
                                0 to "On the day", 1 to "1 day before", 3 to "3 days before", 7 to "1 week before", -1 to "Off",
                            ),
                            form.reminderDays, vm::setReminderDays,
                        )
                    }
                    PaymentMethodField(
                        methods = methods,
                        selectedId = form.paymentMethodId,
                        legacyName = form.paymentMethod,
                        onSelect = vm::setPaymentMethodId,
                        onCreate = vm::createPaymentMethod,
                        importIcon = vm::importPaymentIcon,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    com.jlees.mibudget.ui.common.LabeledField(label = "Notes", value = form.note, onChange = vm::setNote, placeholder = "Account email, plan, how to cancel…", modifier = Modifier.fillMaxWidth(), minLines = 1, singleLine = false, icon = Sym.Notes)
                    ReceiptSection(form.receiptFile?.let(vm::receiptFile), vm::attachReceipt, vm::removeReceipt)
                }

                PriceHistorySection(form, onEdit = { editingPeriod = it }, onAdd = {
                    editingPeriod = SubscriptionPeriodEntity(
                        subscriptionId = form.id ?: "",
                        startDate = form.anchorDate.minusMonths(6),
                        endDate = form.anchorDate.minusDays(1),
                        amountCents = form.amountCents ?: 0,
                        cycleUnit = form.cycleUnit,
                        cycleCount = form.cycleCount,
                    )
                })

                if (!vm.isNew) {
                    FormHeading("Payment History")
                    FormNote("${com.jlees.mibudget.domain.plural(history.count, "payment")} · ${Money.format(history.total)} total")
                    // the same rows as every purchase list
                    history.recent.forEach { p ->
                        com.jlees.mibudget.ui.purchases.PurchaseListItem(
                            p, p.categoryId?.let { tree.byId[it] }, method = null, onClick = { onOpenPurchase(p.id) }, modifier = Modifier.bleed(),
                        )
                    }
                    FilledTonalButton(onClick = { vm.logPaymentNow() }) {
                        Icon(Sym.Payments, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Log a Payment")
                    }
                }
            }
        }
    }
    com.jlees.mibudget.ui.common.EditorPages(editing, canLeave = !vm.isNew, onLeave = leaveEditing, summary = { page(false) }, editor = { page(true) })

    if (brandPicker) {
        ItemIconSheet(
            mode = IconSheetMode.MERCHANT,
            name = form.name,
            current = form.brandKey,
            category = form.categoryId?.let { tree.byId[it] },
            importImage = vm::importPaymentIcon,
            onSelect = { ref, brand -> vm.setIcon(ref, brand); brandPicker = false },
            onDismiss = { brandPicker = false },
        )
    }
    // the page's split Pill, grown out of the list page's Pill: Delete | Edit on the summary; Delete (or Discard, for a
    // new one) | Save while editing. Delete is always at the far left, the main action at the far right. Swiping it right goes back (out of editing first).
    com.jlees.mibudget.ui.common.ActionPill(com.jlees.mibudget.ui.common.ActionPillSpec(
        segments = if (!editing) listOf(
            com.jlees.mibudget.ui.common.PillSegment("Delete", Sym.Delete, danger = true) { vm.delete(onBack) },
            com.jlees.mibudget.ui.common.PillSegment("Edit", Sym.Edit, main = true) { editing = true },
        ) else listOf(
            if (vm.isNew) com.jlees.mibudget.ui.common.PillSegment("Discard This Subscription", Sym.Delete, danger = true) { confirmDiscard = true }
            else com.jlees.mibudget.ui.common.PillSegment("Delete", Sym.Delete, danger = true) { vm.delete(onBack) },
            com.jlees.mibudget.ui.common.PillSegment(if (vm.isNew) "Add Subscription" else "Save Changes", Sym.Check, main = true, enabled = form.canSave) { vm.save() },
        ),
        onBack = { if (editing && !vm.isNew) leaveEditing() else onBack() },
        backPops = !(editing && !vm.isNew),
    ))
    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard This Subscription?",
            text = "What you've entered (and any scanned picture) will be deleted. This can't be undone.",
            confirmLabel = "Discard",
            destructive = true,
            onConfirm = { confirmDiscard = false; vm.discard(onBack) },
            onDismiss = { confirmDiscard = false },
        )
    }
    if (showResume) {
        ResumeDialog(
            currentTotal = form.price.total,
            onDismiss = { showResume = false },
            onResume = { date, total -> vm.resume(date, total); showResume = false },
        )
    }
    editingPeriod?.let { p ->
        PeriodSheet(
            initial = p,
            isNew = form.periods.none { it.id == p.id },
            currentStart = form.anchorDate,
            onSave = { vm.upsertPeriod(it); editingPeriod = null },
            onDelete = { vm.removePeriod(p.id); editingPeriod = null },
            onDismiss = { editingPeriod = null },
        )
    }

    syncPrompt?.let { p ->
        MiDialog(
            onDismissRequest = vm::cancelSync,
            title = { Text("Update Past Payments?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("This subscription already has logged payments. Apply your changes to them too?")
                    Spacer(Modifier.height(4.dp))
                    p.changes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "\"Only future\" saves the subscription but leaves every past payment exactly as it is.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { vm.answerSync(applyToPast = true) }) { Text("Update Past") } },
            dismissButton = { TextButton(onClick = { vm.answerSync(applyToPast = false) }) { Text("Only Future") } },
        )
    }
    if (showScanText) com.jlees.mibudget.ui.components.ScanTextDialog(
        listOf(com.jlees.mibudget.ui.components.ScanTextSection("Google's text reader", form.scanText ?: "")),
        onDismiss = { showScanText = false },
    )
}

/**
 * Three linked boxes: base price + fees & taxes = total charged.
 * Base or fees edited → total recalculates. Total edited → fees recalculate. Base is never overwritten.
 */
@Composable
private fun PriceSection(form: SubscriptionForm, vm: SubscriptionEditViewModel) {
    val p = form.price
    fun hint(f: PriceField) = if (p.hasDerived && p.derived == f && p.text(f).isNotBlank()) "Calculated" else null
    FormHeading("Price")
    com.jlees.mibudget.ui.common.FormGroup {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            AmountField(
                p.base, { vm.setPrice(PriceField.BASE, it) }, Modifier.weight(1f),
                label = "Base price", large = false, supportingText = hint(PriceField.BASE), imeAction = androidx.compose.ui.text.input.ImeAction.Next,
            )
            AmountField(
                p.fees, { vm.setPrice(PriceField.FEES, it) }, Modifier.weight(1f),
                label = "+ Fees & taxes", large = false, supportingText = hint(PriceField.FEES), imeAction = androidx.compose.ui.text.input.ImeAction.Next,
            )
        }
        AmountField(
            p.total, { vm.setPrice(PriceField.TOTAL, it) }, Modifier.fillMaxWidth(),
            label = "Total charged ${form.cycle.perLabel}",
            supportingText = hint(PriceField.TOTAL) ?: "What's actually charged (this gets logged)",
            icon = Sym.Payments,
        )
    }
}

/** Resume a paused/cancelled subscription on a date, optionally at a new price. */
@Composable
private fun ResumeDialog(currentTotal: String, onDismiss: () -> Unit, onResume: (LocalDate, String?) -> Unit) {
    var date by rememberSaveable { mutableStateOf<LocalDate?>(LocalDate.now()) }
    var total by rememberSaveable { mutableStateOf(currentTotal) }
    MiDialog(
        onDismissRequest = onDismiss,
        title = { Text("Resume Subscription") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "The earlier run is kept as price history and its payments stay exactly as they are. Billing restarts on this date.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                DateField("Resumes on", date, { date = it }, Modifier.fillMaxWidth())
                AmountField(total, { total = it }, Modifier.fillMaxWidth(), label = "Total charged going forward", large = false)
            }
        },
        confirmButton = {
            TextButton(enabled = date != null, onClick = { date?.let { onResume(it, total.ifBlank { null }) } }) { Text("Resume") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
