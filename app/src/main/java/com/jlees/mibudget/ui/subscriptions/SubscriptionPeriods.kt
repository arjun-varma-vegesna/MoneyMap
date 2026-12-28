// A subscription's price history: its past periods, the sheet to add or edit one, and the custom billing cycle row.
package com.jlees.mibudget.ui.subscriptions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import com.jlees.mibudget.ui.common.MiBottomPanel

import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.FormNote
import com.jlees.mibudget.ui.common.bleed

import androidx.compose.ui.draw.clip

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.navigationBarsPadding
import com.jlees.mibudget.data.db.SubscriptionPeriodEntity
import com.jlees.mibudget.data.db.cycle
import java.time.LocalDate
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.domain.BillingCycle
import com.jlees.mibudget.domain.CycleUnit
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.components.AmountField
import com.jlees.mibudget.ui.components.DateField
import com.jlees.mibudget.ui.components.MediumDate

/** Current period + earlier periods (e.g. student pricing), with "Add Earlier Period". */
@Composable
internal fun PriceHistorySection(form: SubscriptionForm, onEdit: (SubscriptionPeriodEntity) -> Unit, onAdd: () -> Unit) {
    FormHeading("Price History")
    FormNote("Earlier stretches with a different price or cycle. Past payments are logged at those prices.")
    val stopped = form.status == SubscriptionStatus.PAUSED || form.status == SubscriptionStatus.CANCELLED
    PeriodRow(
        title = "${form.amountCents?.let(Money::format) ?: "—"}${form.cycle.shortSuffix}",
        subtitle = "Current · from ${form.anchorDate.format(MediumDate)}" +
            (if (stopped && form.endDate != null) " to ${form.endDate.format(MediumDate)}" else " on"),
        highlight = true,
        onClick = null,
    )
    form.periods.sortedByDescending { it.startDate }.forEach { p ->
        PeriodRow(
            title = "${Money.format(p.amountCents)}${p.cycle.shortSuffix}" + if (p.label.isNotBlank()) " · ${p.label}" else "",
            subtitle = "${p.startDate.format(MediumDate)} – ${p.endDate.format(MediumDate)}",
            highlight = false,
            onClick = { onEdit(p) },
        )
    }
    FilledTonalButton(onClick = onAdd) {
        Icon(Sym.History, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Add Earlier Period")
    }
}

@Composable
private fun PeriodRow(title: String, subtitle: String, highlight: Boolean, onClick: (() -> Unit)?) {
    // a mi. list row: the price, "Current · from …" (the current one in primary), ✎ on the ones that can change
    val cs = MaterialTheme.colorScheme
    com.jlees.mibudget.ui.common.MiListRow(
        title = title,
        // the current stretch leads with "Current" in primary; earlier ones are just their dates
        lead = if (highlight) androidx.compose.ui.text.AnnotatedString("Current") else null,
        details = androidx.compose.ui.text.AnnotatedString(if (highlight) subtitle.removePrefix("Current · ") else subtitle),
        leading = {
            Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (highlight) cs.primaryContainer else cs.surfaceContainerLow), contentAlignment = Alignment.Center) {
                Icon(if (highlight) Sym.Autorenew else Sym.History, null, Modifier.size(22.dp), tint = if (highlight) cs.onPrimaryContainer else cs.onSurfaceVariant)
            }
        },
        modifier = Modifier.bleed(),
        onClick = onClick,
        trailing = if (onClick != null) { { Icon(Sym.Edit, "Edit", Modifier.size(20.dp), tint = cs.onSurfaceVariant) } } else null,
    )
}

/** Add / edit an earlier period of the subscription (its own dates, price and cycle). */
@Composable
internal fun PeriodSheet(
    initial: SubscriptionPeriodEntity,
    isNew: Boolean,
    currentStart: LocalDate,
    onSave: (SubscriptionPeriodEntity) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var label by rememberSaveable { mutableStateOf(initial.label) }
    var start by rememberSaveable { mutableStateOf(initial.startDate) }
    var end by rememberSaveable { mutableStateOf(initial.endDate) }
    var total by rememberSaveable { mutableStateOf(Money.toInput(initial.amountCents)) }
    var cycle by rememberSaveable { mutableStateOf(initial.cycle) }
    var customPeriodCycle by rememberSaveable { mutableStateOf(initial.cycle !in BillingCycle.presets) }
    val cents = Money.parse(total)
    val valid = !end.isBefore(start) && (cents ?: 0) > 0
    MiBottomPanel(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isNew) "Add Earlier Period" else "Edit Period", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (!isNew) IconButton(onClick = onDelete) { Icon(Sym.Delete, "Delete Period") }
            }
            com.jlees.mibudget.ui.common.LabeledField(label = "Label (optional)", value = label, onChange = { label = it }, placeholder = "e.g. Student plan", modifier = Modifier.fillMaxWidth(), keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = androidx.compose.ui.text.input.ImeAction.Next), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DateField("From", start, { it?.let { d -> start = d } }, Modifier.weight(1f))
                DateField("To", end, { it?.let { d -> end = d } }, Modifier.weight(1f))
            }
            if (end.isBefore(start)) Text("\"To\" must be on or after \"From\".", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (!end.isBefore(currentStart)) Text(
                "This overlaps the current period (from ${currentStart.format(MediumDate)}); the current price wins on overlapping dates.",
                color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall,
            )
            AmountField(total, { total = it }, Modifier.fillMaxWidth(), label = "Total charged per billing", large = false)
            Text("Billing Cycle", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BillingCycle.presets.forEach { p ->
                    com.jlees.mibudget.ui.common.MiChip(p.label, cycle == p && !customPeriodCycle) { customPeriodCycle = false; cycle = p }
                }
                com.jlees.mibudget.ui.common.MiChip("Custom", customPeriodCycle || cycle !in BillingCycle.presets) { customPeriodCycle = true }
            }
            if (customPeriodCycle || cycle !in BillingCycle.presets) CustomCycleRow(cycle) { cycle = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    enabled = valid,
                    onClick = {
                        onSave(
                            initial.copy(
                                label = label.trim(), startDate = start, endDate = end, amountCents = cents ?: 0,
                                cycleUnit = cycle.unit, cycleCount = cycle.count,
                            )
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Save") }
            }
            Text(
                "Changes are applied when you save the subscription.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

fun daysLabel(days: Int): String = when {
    days < 0 -> "off"
    days == 0 -> "on the day"
    days == 1 -> "1 day before"
    days == 7 -> "1 week before"
    else -> "$days days before"
}

/**
 * "Every [N] [months]". The number is edited as text, so it can be cleared while you type a new one;
 * the cycle only changes once it's a valid count (1 up to the unit's maximum).
 */
@Composable
internal fun CustomCycleRow(cycle: BillingCycle, onChange: (BillingCycle) -> Unit) {
    var text by rememberSaveable(cycle.unit) { mutableStateOf(cycle.count.toString()) }
    // Follow outside changes (e.g. a scan filled it in), but not while the box is mid-edit.
    LaunchedEffect(cycle.count) { if (text.toIntOrNull() != cycle.count && text.isNotEmpty()) text = cycle.count.toString() }
    val n = text.toIntOrNull()
    val tooBig = n != null && n > cycle.unit.maxCount
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Every", color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        com.jlees.mibudget.ui.common.ClearableField(value = text, onChange = { v ->
                text = v.filter(Char::isDigit).take(3)
                text.toIntOrNull()?.takeIf { it in 1..cycle.unit.maxCount }?.let { onChange(BillingCycle(cycle.unit, it)) }
            }, placeholder = "", modifier = Modifier.width(80.dp).semantics { contentDescription = "Number of ${cycle.unit.plural}" }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = androidx.compose.ui.text.input.ImeAction.Done), singleLine = true, isError = text.isEmpty() || n == 0 || tooBig)
        Spacer(Modifier.width(8.dp))
        UnitMenu(cycle.unit, cycle.count) { u -> onChange(BillingCycle(u, u.clamp(cycle.count))) }
    }
    if (tooBig) Text(
        "Up to ${cycle.unit.maxCount} ${cycle.unit.plural}",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun UnitMenu(unit: CycleUnit, count: Int, onSelect: (CycleUnit) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { open = true }) { Text(if (count == 1) unit.singular else unit.plural) }
        com.jlees.mibudget.ui.common.MiMenu(expanded = open, onDismissRequest = { open = false }) {
            CycleUnit.entries.forEach { u ->
                DropdownMenuItem(text = { Text(u.plural) }, onClick = { onSelect(u); open = false })
            }
        }
    }
}
