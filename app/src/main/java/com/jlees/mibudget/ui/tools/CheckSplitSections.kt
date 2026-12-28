// The check splitter's sections: the people, the items, the bill (tax and tip), each person's share, and the item dialog.
package com.jlees.mibudget.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import com.jlees.mibudget.ui.common.ChipChoice
import com.jlees.mibudget.ui.common.ClearableField
import com.jlees.mibudget.ui.common.ConnectedChoice
import com.jlees.mibudget.ui.common.FormAction
import com.jlees.mibudget.ui.common.FormGroup
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.FormNote
import com.jlees.mibudget.ui.common.FormRow
import com.jlees.mibudget.ui.common.LocalFieldColor
import com.jlees.mibudget.ui.common.LocalInGroup
import com.jlees.mibudget.ui.common.MiChip
import com.jlees.mibudget.ui.common.MiSwitch
import com.jlees.mibudget.ui.common.RowIcon
import com.jlees.mibudget.ui.common.SwitchField
import com.jlees.mibudget.ui.common.fieldShape
import com.jlees.mibudget.ui.components.DetailRow

import com.jlees.mibudget.ui.common.MiDialog

import com.jlees.mibudget.ui.common.Sym

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.domain.Check
import com.jlees.mibudget.domain.CheckSplitter
import com.jlees.mibudget.domain.CustomKind
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.PersonShare
import com.jlees.mibudget.domain.SplitItem
import com.jlees.mibudget.domain.SplitMode
import com.jlees.mibudget.domain.SplitPerson
import com.jlees.mibudget.domain.SplitResult
import com.jlees.mibudget.ui.components.AmountField

/** How the check is split (evenly, custom shares, by item), and for custom shares whether they're amounts or percents. */
@Composable
internal fun SplitSection(check: Check, vm: CheckSplitViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FormHeading("Split")
        FormGroup {
            FormRow(Sym.CallSplit, "How to Split") {
                ConnectedChoice(SplitMode.entries.map { it to it.label }, check.mode) { vm.setMode(it) }
            }
            if (check.mode == SplitMode.CUSTOM) FormRow(Sym.Tune, "Each Share As", "Before the tip") {
                ChipChoice(listOf(CustomKind.AMOUNT to "Amount", CustomKind.PERCENT to "Percent of Bill"), check.customKind, onPick = { vm.setCustomKind(it) })
            }
        }
    }
}

@Composable
internal fun PeopleSection(check: Check, vm: CheckSplitViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FormHeading("People")
        FormGroup {
            // a quick count (handy for "split evenly between 6"), then each person
            PeopleCountRow(check.people.size, onFewer = { vm.setPeopleCount(check.people.size - 1) }, onMore = { vm.addPerson() })
            check.people.forEachIndexed { i, p -> PersonRow(p, i, check, vm) }
            if (check.mode == SplitMode.CUSTOM) FormAction(Sym.CallSplit, "Split What's Left", "Between the people with no share yet") { vm.splitRemainingEvenly() }
        }
        FormNote("The tip is split between the people with Tip switched on.")
    }
}

@Composable
private fun PeopleCountRow(count: Int, onFewer: () -> Unit, onMore: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(fieldShape()).background(cs.surfaceContainerHighest).heightIn(min = 64.dp)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(Sym.Groups)
        Text(com.jlees.mibudget.domain.plural(count, "person", "people"), Modifier.weight(1f).padding(start = 16.dp), color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        FilledTonalIconButton(onClick = onFewer, enabled = count > 1) { Icon(Sym.Remove, "One fewer person") }
        FilledTonalIconButton(onClick = onMore) { Icon(Sym.Add, "Add a person") }
    }
}

/** A person, as a row: their name, their share (custom splits), whether they share the tip, and ✕. */
@Composable
private fun PersonRow(p: SplitPerson, index: Int, check: Check, vm: CheckSplitViewModel) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(fieldShape()).background(cs.surfaceContainerHighest)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // the fields sit on the row's colour, a step darker, as Settings' choices
        CompositionLocalProvider(LocalInGroup provides false, LocalFieldColor provides cs.surfaceContainer) {
            ClearableField(value = p.name, onChange = { vm.renamePerson(p.id, it) }, placeholder = displayName(index, p), modifier = Modifier.weight(1f), keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words), singleLine = true)
            if (check.mode == SplitMode.CUSTOM) {
                Spacer(Modifier.width(8.dp))
                ClearableField(value = p.custom, onChange = { vm.setCustom(p.id, it) }, placeholder = "", modifier = Modifier.width(96.dp), keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, prefix = if (check.customKind == CustomKind.AMOUNT) Money.symbol() else null, suffix = if (check.customKind == CustomKind.PERCENT) "%" else null)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(start = 8.dp)) {
            Text("Tip", color = cs.onSurfaceVariant, fontSize = 12.sp)
            MiSwitch(p.sharesTip) { vm.setSharesTip(p.id, it) }
        }
        IconButton(onClick = { vm.removePerson(p.id) }, enabled = check.people.size > 1) { Icon(Sym.Close, "Remove ${displayName(index, p)}", tint = cs.onSurfaceVariant) }
    }
}

/** An item, as a row: tap it to edit; splitting by item, the people who had it as chips under it. */
@Composable
internal fun ItemRow(item: SplitItem, check: Check, onEdit: () -> Unit, onToggle: (String) -> Unit, onEveryone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(fieldShape()).background(cs.surfaceContainerHighest)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Edit item", onClick = onEdit).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.qty > 1) Text("${item.qty}× ", color = cs.onSurfaceVariant, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(item.name, Modifier.weight(1f), color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                Money.format(item.priceCents), Modifier.padding(start = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold,
                color = if (item.priceCents < 0) cs.primary else cs.onSurface,
            )
        }
        if (check.mode == SplitMode.ITEMS) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                CompositionLocalProvider(LocalFieldColor provides cs.surfaceContainer) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val everyone = check.people.isNotEmpty() && item.people.containsAll(check.people.map { it.id })
                        MiChip("Everyone", everyone, leading = Sym.Groups, role = Role.Checkbox, onClick = onEveryone)
                        check.people.forEachIndexed { i, p -> MiChip(displayName(i, p), p.id in item.people, role = Role.Checkbox) { onToggle(p.id) } }
                    }
                }
                val n = item.people.count { id -> check.people.any { it.id == id } }
                if (n > 1) Text(
                    "${CheckSplitter.format(item.priceCents.toBigDecimal().divide(n.toBigDecimal(), java.math.MathContext.DECIMAL64))} each",
                    color = cs.onSurfaceVariant, fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
internal fun BillSection(check: Check, inputs: BillInputs, vm: CheckSplitViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FormHeading("Bill")
        FormGroup {
            if (check.mode == SplitMode.ITEMS) DetailRow(Sym.Receipt, "Subtotal (From Items)", Money.format(check.itemsCents))
            else AmountField(
                inputs.subtotal, vm::setSubtotal, Modifier.fillMaxWidth(), label = "Subtotal (Before Tax)", large = false, icon = Sym.Receipt,
                supportingText = if (inputs.subtotal.isBlank() && check.items.isNotEmpty()) "Using the items: ${Money.format(check.itemsCents)}" else null,
            )
            AmountField(inputs.tax, vm::setTax, Modifier.fillMaxWidth(), label = "Tax", large = false, icon = Sym.AccountBalance)
            AmountField(inputs.fees, vm::setFees, Modifier.fillMaxWidth(), label = "Fees", large = false, icon = Sym.ReceiptLong)
        }
        FormHeading("Tip")
        FormGroup {
            FormRow(Sym.Percent, "Tip", "${Money.format(check.tipCents)}" + (check.tip.percent?.let { " · ${it.toInt()}% of the subtotal" } ?: "")) {
                ChipChoice(
                    TipPresets.map { it to if (it == 0.0) "None" else "${it.toInt()}%" },
                    selected = TipPresets.firstOrNull { check.tip.amountCents == null && check.tip.percent == it },
                    onPick = { vm.setTipPercent(it) },
                )
            }
            AmountField(inputs.tipAmount, vm::setTipAmount, Modifier.fillMaxWidth(), label = "Or a Tip Amount", large = false, icon = Sym.Payments)
            if (check.mode == SplitMode.ITEMS) SwitchField(
                "Tip by Order", check.tipByOrder, vm::setTipByOrder,
                subtitle = if (check.tipByOrder) "Bigger orders tip more" else "Tippers split it evenly", icon = Sym.Tune,
            )
        }
    }
}

@Composable
internal fun ResultsSection(check: Check, result: SplitResult) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FormHeading("Who Pays What")
        result.notes.forEach { Warning(it) }
        FormGroup {
            DetailRow(Sym.ReceiptLong, "Total", Money.format(check.totalCents))
            result.shares.forEachIndexed { i, s -> ShareRow(s, i, check) }
        }
        if (result.roundingExtraCents > 0) FormNote(
            "Everyone's share is rounded up to the cent, so the group pays ${Money.format(result.roundingExtraCents)} extra in total.",
        )
    }
}

/** One person's share, as a row: their initial, name and what it's made of, and the amount; by item, their items under it. */
@Composable
private fun ShareRow(s: PersonShare, index: Int, check: Check) {
    val cs = MaterialTheme.colorScheme
    val name = displayName(index, s.person)
    Column(Modifier.fillMaxWidth().clip(fieldShape()).background(cs.surfaceContainerHighest).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                Text(name.take(1).uppercase(), color = cs.onSecondaryContainer, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(name, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val parts = buildList {
                    add("${if (check.mode == SplitMode.ITEMS) "Items" else "Bill"} ${CheckSplitter.format(s.items)}")
                    if (s.taxAndFees.signum() != 0) add("tax & fees ${CheckSplitter.format(s.taxAndFees)}")
                    add(if (s.tip.signum() != 0) "tip ${CheckSplitter.format(s.tip)}" else "no tip")
                }
                Text(parts.joinToString(" · "), Modifier.padding(top = 2.dp), color = cs.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Text(Money.format(s.totalCents), color = cs.onSurface, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
        }
        if (check.mode == SplitMode.ITEMS && s.lines.isNotEmpty()) {
            Column(Modifier.padding(start = 56.dp, top = 6.dp)) {
                s.lines.forEach { (item, part) ->
                    Row {
                        val shared = part.compareTo(item.priceCents.toBigDecimal()) != 0
                        Text(item.name + if (shared) " (shared)" else "", Modifier.weight(1f), color = cs.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(CheckSplitter.format(part), color = cs.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ItemDialog(item: SplitItem?, onSave: (String, Long, Int) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(item?.name ?: "") }
    var price by rememberSaveable { mutableStateOf(item?.priceCents?.let { Money.toInput(kotlin.math.abs(it)) } ?: "") }
    var qty by rememberSaveable { mutableStateOf(item?.qty ?: 1) }
    var discount by rememberSaveable { mutableStateOf((item?.priceCents ?: 0) < 0) }
    val cents = Money.parse(price)
    MiDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item == null) "Add Item" else "Edit Item") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                com.jlees.mibudget.ui.common.LabeledField(label = "Name", value = name, onChange = { name = it.take(60) }, placeholder = "", modifier = Modifier.fillMaxWidth(), keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), singleLine = true)
                AmountField(price, { price = it }, Modifier.fillMaxWidth(), label = "Price (for all of them)", large = false)
                Row(
                    Modifier.fillMaxWidth().clip(fieldShape()).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Quantity", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    FilledTonalIconButton(onClick = { qty = (qty - 1).coerceAtLeast(1) }, enabled = qty > 1) { Icon(Sym.Remove, "Fewer") }
                    Text("$qty", Modifier.padding(horizontal = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    FilledTonalIconButton(onClick = { qty += 1 }) { Icon(Sym.Add, "More") }
                }
                SwitchField("Discount or Coupon", discount, { discount = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, (cents ?: 0) * if (discount) -1 else 1, qty) }, enabled = cents != null) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (item != null) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
