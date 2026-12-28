package com.jlees.mibudget.ui.purchases

import androidx.compose.ui.semantics.Role
import com.jlees.mibudget.ui.common.ConnectedChoice
import com.jlees.mibudget.ui.common.FormGroup
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.MiChip
import com.jlees.mibudget.ui.common.SwitchField

import com.jlees.mibudget.ui.common.MiBottomPanel

import com.jlees.mibudget.ui.common.Sym

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.displayName
import com.jlees.mibudget.domain.AmountKind
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.domain.DatePreset
import com.jlees.mibudget.domain.DateRange
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.PurchaseFilter
import com.jlees.mibudget.domain.SortOrder
import com.jlees.mibudget.ui.components.AmountField
import com.jlees.mibudget.ui.components.CategoryPickerSheet
import com.jlees.mibudget.ui.components.MediumDate
import java.time.LocalDate
import com.jlees.mibudget.ui.components.toLocalDate
import java.time.ZoneOffset

/** Advanced filters. Edits a local copy; nothing changes until "Show results". */
@Composable
fun FilterSheet(
    initial: PurchaseFilter,
    /** What "Reset" goes back to: the category / payment method this list was opened for. */
    base: PurchaseFilter,
    tree: CategoryTree,
    paymentMethods: List<PaymentMethodEntity>,
    onApply: (PurchaseFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    var f by rememberSaveable { mutableStateOf(initial) }
    var minText by rememberSaveable { mutableStateOf(initial.minCents?.let(Money::toInput) ?: "") }
    var maxText by rememberSaveable { mutableStateOf(initial.maxCents?.let(Money::toInput) ?: "") }
    var pickCategory by rememberSaveable { mutableStateOf(false) }
    var pickRange by rememberSaveable { mutableStateOf(false) }

    MiBottomPanel(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filters", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    f = base; minText = base.minCents?.let(Money::toInput) ?: ""; maxText = base.maxCents?.let(Money::toInput) ?: ""
                }) { Text("Reset") }
            }

            Section("Date") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DatePreset.entries.forEach { p ->
                        MiChip(
                            if (p == DatePreset.CUSTOM && f.customRange != null && f.datePreset == p)
                                "${f.customRange!!.start.format(MediumDate)} – ${f.customRange!!.end.format(MediumDate)}"
                            else p.label,
                            f.datePreset == p,
                        ) { if (p == DatePreset.CUSTOM) pickRange = true else f = f.copy(datePreset = p) }
                    }
                }
            }

            Section("Categories") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // a chosen category: tap to take it off (the ✕ says so)
                    f.categoryIds.forEach { id ->
                        MiChip(tree.pathLabel(id).ifEmpty { "Deleted" }, false, leading = Sym.Close, role = Role.Button, onClickLabel = "Remove") { f = f.copy(categoryIds = f.categoryIds - id) }
                    }
                    MiChip("Add", false, leading = Sym.Add, role = Role.Button) { pickCategory = true }
                }
                Spacer(Modifier.height(8.dp))
                FormGroup {
                    SwitchField("Include Sub-Categories", f.includeSubcategories, { f = f.copy(includeSubcategories = it) }, icon = Sym.Folder)
                    SwitchField("Only Uncategorized", f.uncategorizedOnly, {
                        f = f.copy(uncategorizedOnly = it, categoryIds = if (it) emptySet() else f.categoryIds)
                    }, icon = Sym.Category)
                }
            }

            Section("Amount") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AmountField(minText, { minText = it }, Modifier.weight(1f), label = "Min", large = false)
                    AmountField(maxText, { maxText = it }, Modifier.weight(1f), label = "Max", large = false)
                }
                Spacer(Modifier.height(8.dp))
                ConnectedChoice(AmountKind.entries.map { it to it.label }, f.amountKind) { f = f.copy(amountKind = it) }
            }

            Section("Source") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PurchaseSource.entries.forEach { s ->
                        MiChip(sourceLabel(s), s in f.sources, role = Role.Checkbox) { f = f.copy(sources = if (s in f.sources) f.sources - s else f.sources + s) }
                    }
                }
            }

            if (paymentMethods.isNotEmpty()) Section("Payment Method") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    paymentMethods.forEach { m ->
                        val on = m.id in f.paymentMethodIds
                        MiChip(m.displayName, on, role = Role.Checkbox) { f = f.copy(paymentMethodIds = if (on) f.paymentMethodIds - m.id else f.paymentMethodIds + m.id) }
                    }
                }
            }

            Section("Receipt") {
                val opts = listOf<Pair<Boolean?, String>>(null to "Any", true to "Attached", false to "None")
                ConnectedChoice(opts, f.hasReceipt) { f = f.copy(hasReceipt = it) }
            }

            Section("Sort") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SortOrder.entries.forEach { s ->
                        MiChip(s.label, f.sort == s) { f = f.copy(sort = s) }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    onClick = {
                        onApply(f.copy(minCents = Money.parse(minText), maxCents = Money.parse(maxText)))
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Show Results") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (pickCategory) {
        CategoryPickerSheet(
            tree = tree,
            selectedId = null,
            allowNone = false,
            title = "Add Category Filter",
            onDismiss = { pickCategory = false },
            onSelect = { id -> if (id != null) f = f.copy(categoryIds = f.categoryIds + id, uncategorizedOnly = false); pickCategory = false },
        )
    }

    if (pickRange) {
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = f.customRange?.start?.toMillis(),
            initialSelectedEndDateMillis = f.customRange?.end?.toMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { pickRange = false },
            confirmButton = {
                TextButton(
                    enabled = state.selectedStartDateMillis != null,
                    onClick = {
                        val s = state.selectedStartDateMillis!!.toLocalDate()
                        val e = state.selectedEndDateMillis?.toLocalDate() ?: s
                        f = f.copy(datePreset = DatePreset.CUSTOM, customRange = DateRange(s, e))
                        pickRange = false
                    },
                ) { Text("Choose") }
            },
            dismissButton = { TextButton(onClick = { pickRange = false }) { Text("Cancel") } },
        ) {
            com.jlees.mibudget.ui.common.FollowStatusBar()
            DateRangePicker(state = state, modifier = Modifier.height(500.dp))
        }
    }
}

private fun LocalDate.toMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun sourceLabel(s: PurchaseSource) = when (s) {
    PurchaseSource.MANUAL -> "Manual"
    PurchaseSource.SCAN -> "Scanned"
    PurchaseSource.SUBSCRIPTION -> "Subscription"
    PurchaseSource.IMPORT -> "Imported"
    PurchaseSource.SMS -> "From Messages"
    PurchaseSource.STATEMENT -> "From a Statement"
}

/** A heading (as every mi. form's) over its choices. */
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    FormHeading(title, Modifier.padding(top = 6.dp, bottom = 10.dp))
    content()
}
