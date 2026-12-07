// Borrows & Lends section: track people who owe you (with reason) and people you need to give, with partial & full
// clearance that immediately subtracts cleared amounts from the remaining balance. Strictly separate from Spends & Income.
package com.jlees.mibudget.ui.debts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtReason
import com.jlees.mibudget.data.db.DebtSettlementEntity
import com.jlees.mibudget.data.db.isSettled
import com.jlees.mibudget.data.db.reasonLabel
import com.jlees.mibudget.data.db.remainingCents
import com.jlees.mibudget.domain.DebtLedger
import com.jlees.mibudget.domain.DebtTab
import com.jlees.mibudget.domain.DebtTotals
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.common.BarButton
import com.jlees.mibudget.ui.common.BoneRows
import com.jlees.mibudget.ui.common.ChipChoice
import com.jlees.mibudget.ui.common.ConnectedChoice
import com.jlees.mibudget.ui.common.EmptyLine
import com.jlees.mibudget.ui.common.FormBanner
import com.jlees.mibudget.ui.common.FormGroup
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.FormRow
import com.jlees.mibudget.ui.common.LabeledField
import com.jlees.mibudget.ui.common.LocalSettings
import com.jlees.mibudget.ui.common.LocalSheetQuery
import com.jlees.mibudget.ui.common.MiBottomPanel
import com.jlees.mibudget.ui.common.MiCard
import com.jlees.mibudget.ui.common.MiChip
import com.jlees.mibudget.ui.common.MiScaffold
import com.jlees.mibudget.ui.common.PanelTitle
import com.jlees.mibudget.ui.common.PillSpec
import com.jlees.mibudget.ui.common.SheetFabs
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.common.listGap
import com.jlees.mibudget.ui.common.listRow
import com.jlees.mibudget.ui.components.AmountField
import com.jlees.mibudget.ui.components.DateField
import com.jlees.mibudget.ui.components.MediumDate
import com.jlees.mibudget.ui.components.ProgressBar
import com.jlees.mibudget.ui.components.dayLabel
import java.time.LocalDate

@Composable
fun DebtsScreen(
    onBack: (() -> Unit)? = null,
    vm: DebtsViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val hidden = LocalSettings.current.hideAmounts
    val hostedQuery = LocalSheetQuery.current
    var ownQuery by rememberSaveable { mutableStateOf("") }
    val q = (hostedQuery ?: ownQuery).trim()

    var editing by remember { mutableStateOf<Pair<DebtEntity, Boolean>?>(null) }
    var clearing by remember { mutableStateOf<DebtEntity?>(null) }

    val shown = remember(state.items, q) {
        if (q.isEmpty()) state.items
        else DebtLedger.filter(state.items, tab = state.tab, personKeyFilter = null, reasonFilter = null, query = q)
    }

    MiScaffold(
        title = "Borrows & Lends",
        onBack = onBack,
        pill = PillSpec("Search People or Reasons", onTap = {}, query = ownQuery, onQuery = { ownQuery = it }),
        fabs = SheetFabs(
            BarButton(Sym.Add, "Add Borrow or Lend") {
                val defaultDir = if (state.tab == DebtTab.I_OWE) DebtDirection.I_OWE else DebtDirection.OWED_TO_ME
                editing = DebtEntity(
                    personName = "",
                    direction = defaultDir,
                    amountCents = 0L,
                    reason = DebtReason.FOOD,
                    date = LocalDate.now(),
                ) to true
            },
        ),
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (state.loading) {
                item(key = "skeleton") { BoneRows(5) }
                return@LazyColumn
            }

            // Dual independent summary cards: Owed to Me vs I Owe (cleared amounts always subtracted)
            item(key = "summary") {
                DebtSummaryCards(
                    totals = state.totals,
                    hidden = hidden,
                    activeTab = state.tab,
                    onPickTab = vm::selectTab,
                )
            }

            // Owed to Me | I Owe | Cleared switcher
            item(key = "tabs") {
                val t = state.totals
                Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    ConnectedChoice(
                        listOf(
                            DebtTab.OWED_TO_ME to "Owed (${t.openOwedToMeCount})",
                            DebtTab.I_OWE to "I Owe (${t.openIOweCount})",
                            DebtTab.SETTLED to "Cleared (${t.settledCount})",
                        ),
                        state.tab,
                    ) { vm.selectTab(it) }
                }
            }

            // Per-person quick filter strip when people have open balances
            val activePeople = state.people.filter { it.openCount > 0 || state.tab == DebtTab.SETTLED }
            if (activePeople.isNotEmpty()) {
                item(key = "people-strip") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.selectedPersonKey != null) {
                            MiChip("All People", false, leading = Sym.Close) { vm.togglePerson(state.selectedPersonKey!!) }
                        }
                        activePeople.forEach { pb ->
                            val selected = state.selectedPersonKey == pb.personKey
                            val balText = when {
                                state.tab == DebtTab.OWED_TO_ME && pb.owedToMeRemainingCents > 0L ->
                                    "${pb.displayName} · ${Money.displayCompact(pb.owedToMeRemainingCents, hidden)}"
                                state.tab == DebtTab.I_OWE && pb.iOweRemainingCents > 0L ->
                                    "${pb.displayName} · ${Money.displayCompact(pb.iOweRemainingCents, hidden)}"
                                else -> pb.displayName
                            }
                            MiChip(balText, selected) { vm.togglePerson(pb.personKey) }
                        }
                    }
                }
            }

            if (shown.isEmpty()) {
                item(key = "empty") {
                    val emptyMsg = when {
                        q.isNotEmpty() || state.selectedPersonKey != null -> "No Matching Entries"
                        state.tab == DebtTab.OWED_TO_ME -> "Nobody Owes You Right Now"
                        state.tab == DebtTab.I_OWE -> "You Don't Owe Anyone Right Now"
                        else -> "No Cleared Records Yet"
                    }
                    EmptyLine(
                        Sym.Groups,
                        emptyMsg,
                        action = if (q.isEmpty() && state.selectedPersonKey == null && state.tab != DebtTab.SETTLED) {
                            {
                                Button(onClick = {
                                    val dir = if (state.tab == DebtTab.I_OWE) DebtDirection.I_OWE else DebtDirection.OWED_TO_ME
                                    editing = DebtEntity(
                                        personName = "",
                                        direction = dir,
                                        amountCents = 0L,
                                        reason = DebtReason.FOOD,
                                        date = LocalDate.now(),
                                    ) to true
                                }) {
                                    Text(if (state.tab == DebtTab.I_OWE) "Add Someone I Owe" else "Add Who Owes Me")
                                }
                            }
                        } else null,
                    )
                }
            } else {
                items(shown, key = { it.id }) { debt ->
                    DebtRow(
                        debt = debt,
                        hidden = hidden,
                        onOpen = { editing = debt to false },
                        onClear = { clearing = debt },
                    )
                }
            }
        }
    }

    clearing?.let { debt ->
        ClearDebtSheet(
            debt = debt,
            settlements = state.settlementsByDebt[debt.id].orEmpty(),
            hidden = hidden,
            onClear = { amount, date, note ->
                vm.clearAmount(debt, amount, date, note)
                clearing = null
            },
            onRemoveSettlement = { vm.removeSettlement(it) },
            onDismiss = { clearing = null },
        )
    }

    editing?.let { (initial, isNew) ->
        DebtEditSheet(
            initial = initial,
            isNew = isNew,
            knownPeople = state.personNames,
            settlements = if (isNew) emptyList() else state.settlementsByDebt[initial.id].orEmpty(),
            hidden = hidden,
            onSave = { vm.saveDebt(it); editing = null },
            onClearClick = if (isNew || initial.isSettled) null else ({ editing = null; clearing = initial }),
            onRemoveSettlement = { vm.removeSettlement(it) },
            onDelete = if (isNew) null else ({ vm.deleteDebt(initial); editing = null }),
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun DebtSummaryCards(
    totals: DebtTotals,
    hidden: Boolean,
    activeTab: DebtTab,
    onPickTab: (DebtTab) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MiCard(
            Modifier.weight(1f),
            onClick = { onPickTab(DebtTab.OWED_TO_ME) },
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Sym.ArrowForward, null, Modifier.size(16.dp), tint = cs.primary)
                    Spacer(Modifier.width(6.dp))
                    Text("Owed to Me", style = MaterialTheme.typography.labelLarge, color = if (activeTab == DebtTab.OWED_TO_ME) cs.primary else cs.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    Money.display(totals.owedToMeRemainingCents, hidden),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = cs.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (totals.owedToMeClearedCents > 0L) "${Money.display(totals.owedToMeClearedCents, hidden)} cleared"
                    else com.jlees.mibudget.domain.plural(totals.openOwedToMeCount, "open"),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        MiCard(
            Modifier.weight(1f),
            onClick = { onPickTab(DebtTab.I_OWE) },
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Sym.ArrowBack, null, Modifier.size(16.dp), tint = cs.error)
                    Spacer(Modifier.width(6.dp))
                    Text("I Owe", style = MaterialTheme.typography.labelLarge, color = if (activeTab == DebtTab.I_OWE) cs.error else cs.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    Money.display(totals.iOweRemainingCents, hidden),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = cs.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (totals.iOweClearedCents > 0L) "${Money.display(totals.iOweClearedCents, hidden)} cleared"
                    else com.jlees.mibudget.domain.plural(totals.openIOweCount, "open"),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DebtRow(
    debt: DebtEntity,
    hidden: Boolean,
    onOpen: () -> Unit,
    onClear: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val owedToMe = debt.direction == DebtDirection.OWED_TO_ME
    val accent = when {
        debt.isSettled -> cs.onSurfaceVariant
        owedToMe -> cs.primary
        else -> cs.error
    }
    val badgeBg = when {
        debt.isSettled -> cs.surfaceContainerHighest
        owedToMe -> cs.primaryContainer
        else -> cs.errorContainer
    }
    val badgeFg = when {
        debt.isSettled -> cs.onSurfaceVariant
        owedToMe -> cs.onPrimaryContainer
        else -> cs.onErrorContainer
    }
    val initialChar = debt.personName.trim().firstOrNull()?.uppercase() ?: "?"

    Column(
        Modifier.fillMaxWidth().padding(bottom = listGap())
            .listRow().clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                if (debt.isSettled) Icon(Sym.Check, null, Modifier.size(22.dp), tint = badgeFg)
                else Text(initialChar, color = badgeFg, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    debt.personName,
                    color = cs.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (debt.isSettled) {
                        "Cleared · ${Money.display(debt.amountCents, hidden)}"
                    } else {
                        "${Money.display(debt.remainingCents, hidden)} left" +
                            if (debt.settledCents > 0L) " of ${Money.display(debt.amountCents, hidden)}" else ""
                    },
                    color = accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(
                        debt.reasonLabel,
                        dayLabel(debt.date),
                        debt.dueDate?.takeIf { !debt.isSettled }?.let { "Due ${it.format(MediumDate)}" },
                    ).joinToString(" · "),
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!debt.isSettled) {
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onClear,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text("Clear", fontWeight = FontWeight.SemiBold)
                }
            }
        }
        // When partially cleared, show a crisp clearance progress bar so the subtraction is visually obvious
        if (!debt.isSettled && debt.settledCents > 0L && debt.amountCents > 0L) {
            Spacer(Modifier.height(8.dp))
            val clearedFraction = (debt.settledCents.toFloat() / debt.amountCents.toFloat()).coerceIn(0f, 1f)
            ProgressBar(clearedFraction, accent)
            Spacer(Modifier.height(4.dp))
            Text(
                "${Money.display(debt.settledCents, hidden)} cleared so far",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

/**
 * Sheet to clear part or all of a Borrow/Lend entry, showing live subtraction preview of the new remaining amount.
 */
@Composable
private fun ClearDebtSheet(
    debt: DebtEntity,
    settlements: List<DebtSettlementEntity>,
    hidden: Boolean,
    onClear: (amountCents: Long, date: LocalDate, note: String) -> Unit,
    onRemoveSettlement: (DebtSettlementEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val remaining = debt.remainingCents
    var amountText by rememberSaveable { mutableStateOf(Money.toInput(remaining)) }
    var date by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var note by rememberSaveable { mutableStateOf("") }

    val typedCents = Money.parse(amountText)
    val effectiveClear = typedCents?.coerceIn(0L, remaining) ?: 0L
    val newRemaining = (remaining - effectiveClear).coerceAtLeast(0L)
    val canConfirm = typedCents != null && typedCents > 0L

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle("Clear Balance · ${debt.personName}")
            Text(
                buildString {
                    append(if (debt.direction == DebtDirection.OWED_TO_ME) "Owed to you" else "You owe")
                    append(" · ${debt.reasonLabel} · Remaining: ${Money.display(remaining, hidden)}")
                    if (debt.settledCents > 0L) append(" (of ${Money.display(debt.amountCents, hidden)})")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Quick amount picks: Full or Half
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiChip("Full (${Money.display(remaining, hidden)})", typedCents == remaining) {
                    amountText = Money.toInput(remaining)
                }
                if (remaining >= 200L) {
                    val half = remaining / 2L
                    MiChip("Half (${Money.display(half, hidden)})", typedCents == half) {
                        amountText = Money.toInput(half)
                    }
                }
            }

            FormGroup {
                AmountField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = if (debt.direction == DebtDirection.OWED_TO_ME) "Amount received back" else "Amount you gave back",
                    icon = Sym.Payments,
                )
                DateField("Cleared on", date, { it?.let { date = it } }, Modifier.fillMaxWidth())
                LabeledField(
                    label = "Note (optional)",
                    value = note,
                    onChange = { note = it },
                    placeholder = "Cash, UPI, Bank transfer…",
                    icon = Sym.Notes,
                )
            }

            // Live subtraction preview so user immediately sees the new balance
            if (canConfirm) {
                FormBanner(
                    icon = if (newRemaining == 0L) Sym.Check else Sym.Payments,
                    title = if (newRemaining == 0L) "Fully Cleared" else "New Remaining: ${Money.display(newRemaining, hidden)}",
                    text = "${Money.display(remaining, hidden)} − ${Money.display(effectiveClear, hidden)} = ${Money.display(newRemaining, hidden)}",
                )
            }

            if (settlements.isNotEmpty()) {
                FormHeading("Previous Clearances")
                settlements.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${Money.display(s.amountCents, hidden)} · ${dayLabel(s.date)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (s.note.isNotBlank()) {
                                Text(s.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { onRemoveSettlement(s) }) {
                            Icon(Sym.Undo, "Undo this clearance", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = canConfirm,
                    onClick = { onClear(effectiveClear, date, note.trim()) },
                ) {
                    Text(if (newRemaining == 0L) "Mark Cleared" else "Clear ${Money.display(effectiveClear, hidden)}")
                }
            }
        }
    }
}

/** Add or Edit a Borrow/Lend entry with direction, person picker, amount, reason selector, due date & clearance history. */
@Composable
private fun DebtEditSheet(
    initial: DebtEntity,
    isNew: Boolean,
    knownPeople: List<String>,
    settlements: List<DebtSettlementEntity>,
    hidden: Boolean,
    onSave: (DebtEntity) -> Unit,
    onClearClick: (() -> Unit)?,
    onRemoveSettlement: (DebtSettlementEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var direction by rememberSaveable { mutableStateOf(initial.direction) }
    var personName by rememberSaveable { mutableStateOf(initial.personName) }
    var amountText by rememberSaveable { mutableStateOf(if (initial.amountCents > 0L) Money.toInput(initial.amountCents) else "") }
    var reason by rememberSaveable { mutableStateOf(initial.reason) }
    var customReason by rememberSaveable { mutableStateOf(initial.customReason) }
    var date by rememberSaveable { mutableStateOf(initial.date) }
    var dueDate by rememberSaveable { mutableStateOf(initial.dueDate) }
    var note by rememberSaveable { mutableStateOf(initial.note) }

    val parsedCents = Money.parse(amountText)
    val canSave = personName.isNotBlank() && parsedCents != null && parsedCents > 0L

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle(if (isNew) "Add Borrow / Lend" else "Edit Entry")

            ConnectedChoice(
                listOf(
                    DebtDirection.OWED_TO_ME to "Owed to Me",
                    DebtDirection.I_OWE to "I Need to Give",
                ),
                direction,
            ) { direction = it }

            FormGroup {
                LabeledField(
                    label = "Person",
                    value = personName,
                    onChange = { personName = it },
                    placeholder = "Friend, roommate, colleague…",
                    icon = Sym.Groups,
                    keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                AmountField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "Amount",
                    icon = Sym.Payments,
                )
            }

            if (knownPeople.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    knownPeople.take(8).forEach { name ->
                        MiChip(name, personName.equals(name, ignoreCase = true)) { personName = name }
                    }
                }
            }

            FormGroup {
                FormRow(Sym.Category, "Reason") {
                    ChipChoice(
                        DebtReason.entries.map { it to it.label },
                        reason,
                        onPick = { reason = it },
                    )
                }
                LabeledField(
                    label = "Specific Reason (optional)",
                    value = customReason,
                    onChange = { customReason = it },
                    placeholder = "e.g. Dinner split, Movie tickets, Rent…",
                    icon = Sym.Edit,
                    keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                DateField("Date", date, { it?.let { date = it } }, Modifier.fillMaxWidth())
                DateField("Due Date (optional)", dueDate, { dueDate = it }, Modifier.fillMaxWidth(), allowClear = true)
                LabeledField(
                    label = "Notes",
                    value = note,
                    onChange = { note = it },
                    placeholder = "Any extra details…",
                    icon = Sym.Notes,
                    singleLine = false,
                )
            }

            if (!isNew && onClearClick != null) {
                FilledTonalButton(onClick = onClearClick, modifier = Modifier.fillMaxWidth()) {
                    Icon(Sym.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Clear / Record Payment (${Money.display(initial.remainingCents, hidden)} left)")
                }
            }

            if (settlements.isNotEmpty()) {
                FormHeading("Clearance History")
                settlements.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Cleared ${Money.display(s.amountCents, hidden)} · ${dayLabel(s.date)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (s.note.isNotBlank()) {
                                Text(s.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { onRemoveSettlement(s) }) {
                            Icon(Sym.Undo, "Undo clearance", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = canSave,
                    onClick = {
                        val cents = parsedCents ?: return@Button
                        onSave(
                            initial.copy(
                                personName = personName.trim(),
                                direction = direction,
                                amountCents = cents,
                                settledCents = initial.settledCents.coerceIn(0L, cents),
                                reason = reason,
                                customReason = customReason.trim(),
                                date = date,
                                dueDate = dueDate,
                                note = note.trim(),
                            ),
                        )
                    },
                ) { Text(if (isNew) "Add" else "Save") }
            }
        }
    }
}
