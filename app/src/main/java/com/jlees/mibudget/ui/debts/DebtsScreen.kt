package com.jlees.mibudget.ui.debts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtInterestType
import com.jlees.mibudget.data.db.DebtReason
import com.jlees.mibudget.data.db.DebtSettlementEntity
import com.jlees.mibudget.data.db.isSettled
import com.jlees.mibudget.data.db.reasonLabel
import com.jlees.mibudget.data.db.remainingCents
import com.jlees.mibudget.domain.DebtLedger
import com.jlees.mibudget.domain.DebtTab
import com.jlees.mibudget.domain.DebtTotals
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.PersonLedgerGroup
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
import com.jlees.mibudget.ui.common.OneLine
import com.jlees.mibudget.ui.common.PanelTitle
import com.jlees.mibudget.ui.common.PillSpec
import com.jlees.mibudget.ui.common.SheetFabs
import com.jlees.mibudget.ui.common.AutoScrollAmount
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.common.copyOnLongPress
import com.jlees.mibudget.ui.common.listGap
import com.jlees.mibudget.ui.common.listRow
import com.jlees.mibudget.ui.components.AmountField
import com.jlees.mibudget.ui.components.DateField
import com.jlees.mibudget.ui.components.ProgressBar
import com.jlees.mibudget.ui.components.dayLabel
import java.time.LocalDate
import java.util.Locale

@Composable
fun DebtsScreen(
    onBack: (() -> Unit)? = null,
    onOpenPerson: ((personKey: String, direction: String) -> Unit)? = null,
    vm: DebtsViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val hidden = LocalSettings.current.hideAmounts
    val hostedQuery = LocalSheetQuery.current
    var ownQuery by rememberSaveable { mutableStateOf("") }
    val q = (hostedQuery ?: ownQuery).trim()

    // Active person detail sheet: pair of (personKey, directionName)
    var openPersonId by rememberSaveable { mutableStateOf<String?>(null) }
    val openPerson = remember(state.allGroups, openPersonId) {
        openPersonId?.let { keyDir ->
            state.allGroups.firstOrNull { "${it.personKey}|${it.direction.name}" == keyDir }
        }
    }

    var addingPerson by rememberSaveable { mutableStateOf(false) }
    var sortMenu by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<DebtEntity, Boolean>?>(null) }
    var clearing by remember { mutableStateOf<DebtEntity?>(null) }
    var editingInterestFor by remember { mutableStateOf<PersonLedgerGroup?>(null) }
    var payingInterestFor by remember { mutableStateOf<PersonLedgerGroup?>(null) }

    val shown = remember(state.groups, q) {
        if (q.isEmpty()) state.groups
        else DebtLedger.filterGroups(state.groups, tab = state.tab, query = q)
    }

    com.jlees.mibudget.ui.common.PanIn(com.jlees.mibudget.data.PanArea.BORROWS) {
    MiScaffold(
        title = "Borrows",
        onBack = onBack,
        actions = {
            IconButton(onClick = { sortMenu = true }) { Icon(Sym.Sort, "Sort") }
            com.jlees.mibudget.ui.common.MiMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                DebtSort.entries.forEach { s ->
                    DropdownMenuItem(text = { Text(s.label) }, onClick = { vm.sort.value = s; sortMenu = false })
                }
            }
        },
        pill = PillSpec("Search People or Reasons", onTap = {}, query = ownQuery, onQuery = { ownQuery = it }),
        fabs = SheetFabs(
            BarButton(Sym.Add, "Add Person") {
                addingPerson = true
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

            // Dual independent summary cards: Owed to Me vs I Owe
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

            if (shown.isEmpty()) {
                item(key = "empty") {
                    val (title, sub) = when (state.tab) {
                        DebtTab.OWED_TO_ME -> "Nobody owes you right now" to "Tap + to add someone who owes you money"
                        DebtTab.I_OWE -> "You don't owe anyone" to "Tap + to add someone you need to give money to"
                        DebtTab.SETTLED -> "No cleared people yet" to "People appear here once their full balance is cleared"
                    }
                    EmptyLine(
                        icon = Sym.Groups,
                        text = if (q.isNotEmpty()) "No matching people" else title,
                    )
                }
            } else {
                // Single consolidated pill card per person (Screenshot 1 card style)
                items(shown, key = { "${it.personKey}|${it.direction.name}" }) { group ->
                    PersonGroupRow(
                        group = group,
                        hidden = hidden,
                        onOpen = {
                            if (onOpenPerson != null) {
                                onOpenPerson(group.personKey, group.direction.name)
                            } else {
                                openPersonId = "${group.personKey}|${group.direction.name}"
                            }
                        },
                    )
                }
            }
        }
    }
    }

    if (addingPerson) {
        val defaultDir = if (state.tab == DebtTab.I_OWE) DebtDirection.I_OWE else DebtDirection.OWED_TO_ME
        AddPersonSheet(
            initialDirection = defaultDir,
            knownPeople = state.personNames,
            onAdd = { name, dir ->
                addingPerson = false
                vm.addPerson(name, dir)
            },
            onDismiss = { addingPerson = false },
        )
    }

    // Person Detail Sheet (add amounts/reasons, progress bar %, explicit cleared/received amounts, monthly interest & delete)
    openPerson?.let { group ->
        PersonDetailSheet(
            group = group,
            hidden = hidden,
            onAddAmount = {
                editing = DebtEntity(
                    personName = group.displayName,
                    direction = group.direction,
                    amountCents = 0L,
                    reason = DebtReason.FOOD,
                    date = LocalDate.now(),
                ) to true
            },
            onEditEntry = { entry -> editing = entry to false },
            onClearEntry = { entry -> clearing = entry },
            onDeleteEntry = { entry -> vm.deleteDebt(entry) },
            onDeletePerson = {
                openPersonId = null
                vm.deletePerson(group)
            },
            onConfigureInterest = { editingInterestFor = group },
            onRecordInterestPayment = { payingInterestFor = group },
            onRemoveSettlement = { s -> vm.removeSettlement(s) },
            onDismiss = { openPersonId = null },
        )
    }

    // Partial or Full Principal Clearance Sheet
    clearing?.let { debt ->
        ClearDebtSheet(
            debt = debt,
            settlements = state.settlementsByDebt[debt.id].orEmpty().filter { !it.isInterest },
            hidden = hidden,
            onClear = { clearCents, date, note ->
                vm.clearAmount(debt, clearCents, date, note)
                clearing = null
            },
            onRemoveSettlement = { s -> vm.removeSettlement(s) },
            onDismiss = { clearing = null },
        )
    }

    // Per-Person Monthly Interest Config Sheet
    editingInterestFor?.let { group ->
        PersonInterestSheet(
            group = group,
            hidden = hidden,
            onSave = { type, value, startDate ->
                vm.savePersonInterest(group.displayName, group.direction, type, value, startDate)
                editingInterestFor = null
            },
            onDismiss = { editingInterestFor = null },
        )
    }

    // Record Interest Payment Sheet
    payingInterestFor?.let { group ->
        InterestPaymentSheet(
            group = group,
            hidden = hidden,
            onPay = { amountCents, date, note ->
                vm.recordInterestPayment(group, amountCents, date, note)
                payingInterestFor = null
            },
            onDismiss = { payingInterestFor = null },
        )
    }

    // Add / Edit Single Amount + Reason Sheet
    editing?.let { (initial, isNew) ->
        DebtEditSheet(
            initial = initial,
            isNew = isNew,
            knownPeople = state.personNames,
            settlements = state.settlementsByDebt[initial.id].orEmpty().filter { !it.isInterest },
            hidden = hidden,
            onSave = { updated ->
                vm.saveDebt(updated)
                editing = null
            },
            onClearClick = if (!isNew && !initial.isSettled) {
                { editing = null; clearing = initial }
            } else null,
            onRemoveSettlement = { s -> vm.removeSettlement(s) },
            onDelete = if (isNew) null else {
                { vm.deleteDebt(initial); editing = null }
            },
            onDismiss = { editing = null },
        )
    }
}

/** Full-screen page when opening a person in Borrows (matches MiScaffold header size & font of previous page). */
@Composable
fun DebtPersonScreen(
    personKey: String,
    directionName: String,
    onBack: () -> Unit,
    vm: DebtsViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val hidden = LocalSettings.current.hideAmounts
    val cs = MaterialTheme.colorScheme
    val dir = DebtDirection.entries.firstOrNull { it.name == directionName } ?: DebtDirection.OWED_TO_ME
    val group = remember(state.allGroups, personKey, dir) {
        state.allGroups.firstOrNull { it.personKey == personKey && it.direction == dir }
    }

    var editing by remember { mutableStateOf<Pair<DebtEntity, Boolean>?>(null) }
    var clearing by remember { mutableStateOf<DebtEntity?>(null) }
    var lumpSumClearing by remember { mutableStateOf(false) }
    var editingInterest by remember { mutableStateOf(false) }
    var payingInterest by remember { mutableStateOf(false) }

    val title = group?.displayName ?: personKey.replaceFirstChar { it.uppercase() }
    val isOwedToMe = dir == DebtDirection.OWED_TO_ME
    val accent = when {
        group?.isFullyCleared == true -> cs.tertiary
        isOwedToMe -> cs.primary
        else -> cs.error
    }
    val clearedWord = if (isOwedToMe) "Received" else "Paid"

    com.jlees.mibudget.ui.common.PanIn(com.jlees.mibudget.data.PanArea.BORROWS) {
    MiScaffold(
        title = title,
        onBack = onBack,
        actions = {
            if (group != null) {
                IconButton(onClick = { vm.deletePerson(group); onBack() }) {
                    Icon(Sym.Delete, "Delete person", tint = cs.error)
                }
            }
        },
        fabs = if (group != null) {
            SheetFabs(
                BarButton(Sym.Add, "Add Entry") {
                    editing = DebtEntity(
                        personName = group.displayName,
                        direction = group.direction,
                        amountCents = 0L,
                        reason = DebtReason.FOOD,
                        date = LocalDate.now(),
                    ) to true
                },
            )
        } else null,
    ) { padding ->
        if (group == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyLine(Sym.Groups, "Person removed")
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = padding.calculateTopPadding() + 4.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "balance") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (isOwedToMe) "Owes you" else "You need to give",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                        )
                        MiCard(Modifier.fillMaxWidth(), color = cs.surfaceContainerHighest) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                DetailLine("Total Principal", Money.display(group.totalPrincipalCents, hidden))
                                DetailLine("Principal $clearedWord", Money.display(group.principalClearedCents, hidden))
                                DetailLine("Principal Remaining", Money.display(group.principalRemainingCents, hidden), bold = true)
                                if (group.interestRule != null && group.interestRule.interestType != DebtInterestType.NONE) {
                                    HorizontalDivider(Modifier.padding(vertical = 2.dp))
                                    DetailLine(
                                        "Monthly Interest (${interestRuleLabel(group.interestRule, hidden)})",
                                        "${Money.display(group.monthlyInterestCents, hidden)}/mo",
                                    )
                                    DetailLine(
                                        "Accrued Interest (${group.accruedMonths} mo)",
                                        Money.display(group.accruedInterestCents, hidden),
                                    )
                                    if (group.interestPaidCents > 0L) {
                                        DetailLine("Interest Paid", "−${Money.display(group.interestPaidCents, hidden)}")
                                    }
                                } else if (group.interestPaidCents > 0L) {
                                    DetailLine("Interest Paid", "−${Money.display(group.interestPaidCents, hidden)}")
                                }
                                HorizontalDivider(Modifier.padding(vertical = 2.dp))
                                DetailLine(
                                    "Remaining Balance",
                                    Money.display(group.totalBalanceCents, hidden),
                                    bold = true,
                                    valueColor = accent,
                                )
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { lumpSumClearing = true },
                                enabled = group.principalRemainingCents > 0L,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Sym.Payments, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("One-Time Payment", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(onClick = { editingInterest = true }, modifier = Modifier.weight(1f)) {
                                Icon(Sym.Percent, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Interest", maxLines = 1)
                            }
                        }
                    }
                }

                item(key = "entries-hdr") {
                    FormHeading("Entries (${group.entries.size})")
                }

                if (group.entries.isEmpty()) {
                    item(key = "no-entries") {
                        EmptyLine(Sym.Payments, "No entries yet · Tap + to add amount & reason")
                    }
                } else {
                    items(group.entries, key = { it.id }) { entry ->
                        val rem = entry.remainingCents
                        val cleared = entry.settledCents
                        val fraction = if (entry.amountCents > 0L) (cleared.toFloat() / entry.amountCents.toFloat()).coerceIn(0f, 1f) else 0f
                        val pct = (fraction * 100f).toInt()
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(24.dp))
                                .background(cs.surfaceContainerHighest)
                                .clickable { editing = entry to false }
                                .padding(16.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    OneLine(entry.reasonLabel, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    OneLine(
                                        "${dayLabel(entry.date)} · Total ${Money.display(entry.amountCents, hidden)}" +
                                            if (entry.note.isNotBlank()) " · ${entry.note}" else "",
                                        color = cs.onSurfaceVariant,
                                        fontSize = 12.sp,
                                    )
                                }
                                if (!entry.isSettled) {
                                    Spacer(Modifier.width(6.dp))
                                    FilledTonalButton(
                                        onClick = { clearing = entry },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp),
                                    ) {
                                        Text("Clear", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                IconButton(onClick = { vm.deleteDebt(entry) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Sym.Delete, "Delete entry", Modifier.size(18.dp), tint = cs.error)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                ProgressBar(fraction, if (entry.isSettled) cs.tertiary else accent, Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "$pct%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (entry.isSettled) cs.tertiary else accent,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (entry.isSettled) {
                                    "$clearedWord ${Money.display(cleared, hidden)} of ${Money.display(entry.amountCents, hidden)} (100%)"
                                } else {
                                    "$clearedWord ${Money.display(cleared, hidden)} · Left ${Money.display(rem, hidden)}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (entry.isSettled) cs.tertiary else accent,
                            )
                        }
                    }
                }

                if (group.settlements.isNotEmpty()) {
                    item(key = "history-hdr") {
                        FormHeading("Clearance & Interest History (${group.settlements.size})")
                    }
                    items(group.settlements, key = { "s-${it.id}" }) { s ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(cs.surfaceContainerHighest)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "−${Money.display(s.amountCents, hidden)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = cs.tertiary,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (s.isInterest) "Interest" else "Principal",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (s.isInterest) cs.secondary else cs.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "· ${dayLabel(s.date)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                if (s.note.isNotBlank()) {
                                    Text(s.note, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                }
                            }
                            IconButton(onClick = { vm.removeSettlement(s) }) {
                                Icon(Sym.Undo, "Undo payment", tint = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    }

    if (group != null && lumpSumClearing) {
        LumpSumClearSheet(
            group = group,
            hidden = hidden,
            onConfirm = { amountCents, date, note ->
                vm.clearPersonFifo(group, amountCents, date, note)
                lumpSumClearing = false
            },
            onDismiss = { lumpSumClearing = false },
        )
    }

    if (group != null && editingInterest) {
        CombinedInterestSheet(
            group = group,
            hidden = hidden,
            onSaveRule = { type, value, startDate ->
                vm.savePersonInterest(group.displayName, group.direction, type, value, startDate)
                editingInterest = false
            },
            onPayInterest = { amountCents, date, note ->
                vm.recordInterestPayment(group, amountCents, date, note)
                editingInterest = false
            },
            onDismiss = { editingInterest = false },
        )
    }

    if (group != null && payingInterest) {
        InterestPaymentSheet(
            group = group,
            hidden = hidden,
            onPay = { amountCents, date, note ->
                vm.recordInterestPayment(group, amountCents, date, note)
                payingInterest = false
            },
            onDismiss = { payingInterest = false },
        )
    }

    clearing?.let { debt ->
        ClearDebtSheet(
            debt = debt,
            settlements = state.settlementsByDebt[debt.id].orEmpty().filter { !it.isInterest },
            hidden = hidden,
            onClear = { clearCents, date, note ->
                vm.clearAmount(debt, clearCents, date, note)
                clearing = null
            },
            onRemoveSettlement = { s -> vm.removeSettlement(s) },
            onDismiss = { clearing = null },
        )
    }

    editing?.let { (initial, isNew) ->
        DebtEditSheet(
            initial = initial,
            isNew = isNew,
            knownPeople = state.personNames,
            settlements = state.settlementsByDebt[initial.id].orEmpty().filter { !it.isInterest },
            hidden = hidden,
            onSave = { updated -> vm.saveDebt(updated); editing = null },
            onClearClick = if (!isNew && !initial.isSettled) { { editing = null; clearing = initial } } else null,
            onRemoveSettlement = { s -> vm.removeSettlement(s) },
            onDelete = if (isNew) null else { { vm.deleteDebt(initial); editing = null } },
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
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SummaryCard(
            title = "Owed to Me",
            amount = Money.display(totals.owedToMeRemainingCents, hidden),
            subtitle = if (totals.owedToMeClearedCents > 0L) "Cleared ${Money.displayCompact(totals.owedToMeClearedCents, hidden)}"
            else "${totals.openOwedToMeCount} ${if (totals.openOwedToMeCount == 1) "person" else "people"}",
            bg = if (activeTab == DebtTab.OWED_TO_ME) cs.primaryContainer else cs.surfaceContainerHighest,
            ink = if (activeTab == DebtTab.OWED_TO_ME) cs.onPrimaryContainer else cs.onSurface,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            onClick = { onPickTab(DebtTab.OWED_TO_ME) },
        )
        SummaryCard(
            title = "I Need to Give",
            amount = Money.display(totals.iOweRemainingCents, hidden),
            subtitle = if (totals.iOweClearedCents > 0L) "Cleared ${Money.displayCompact(totals.iOweClearedCents, hidden)}"
            else "${totals.openIOweCount} ${if (totals.openIOweCount == 1) "person" else "people"}",
            bg = if (activeTab == DebtTab.I_OWE) cs.errorContainer else cs.surfaceContainerHighest,
            ink = if (activeTab == DebtTab.I_OWE) cs.onErrorContainer else cs.onSurface,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            onClick = { onPickTab(DebtTab.I_OWE) },
        )
    }
}

@Composable
private fun SummaryCard(
    title: String,
    amount: String,
    subtitle: String,
    bg: Color,
    ink: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    MiCard(modifier, color = bg, onClick = onClick) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = 0.8f), maxLines = 1)
            Spacer(Modifier.height(4.dp))
            AutoScrollAmount(
                value = amount,
                color = ink,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                onClick = onClick,
            )
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Single pill card per person (Screenshot 1 card style) showing remaining balance, received/cleared total & reasons. */
@Composable
private fun PersonGroupRow(
    group: PersonLedgerGroup,
    hidden: Boolean,
    onOpen: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isOwedToMe = group.direction == DebtDirection.OWED_TO_ME
    val accent = when {
        group.isFullyCleared -> cs.tertiary
        isOwedToMe -> cs.primary
        else -> cs.error
    }
    val initials = group.displayName.split(" ").filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(cs.surfaceContainerHighest)
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(initials, color = accent, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                OneLine(group.displayName, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (group.entries.isEmpty()) {
                    Text(
                        "No entries yet · Tap to add amount",
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                } else {
                    val reasons = group.entries.map { it.reasonLabel }.distinct().take(3).joinToString(", ")
                    val entryCount = "${group.entries.size} ${if (group.entries.size == 1) "entry" else "entries"}"
                    OneLine("$entryCount · $reasons", color = cs.onSurfaceVariant, fontSize = 12.sp)
                    val clearedWord = if (isOwedToMe) "Received" else "Paid"
                    val details = buildList {
                        if (group.totalClearedCents > 0L) add("$clearedWord ${Money.display(group.totalClearedCents, hidden)}")
                        if (group.monthlyInterestCents > 0L) add("Interest ${interestRuleLabel(group.interestRule, hidden)}")
                        if (group.interestRemainingCents > 0L) add("+${Money.display(group.interestRemainingCents, hidden)} accrued")
                    }.joinToString(" · ")
                    if (details.isNotEmpty()) {
                        OneLine(details, color = cs.primary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                val balText = if (group.isFullyCleared) "Cleared" else Money.display(group.totalBalanceCents, hidden)
                AutoScrollAmount(balText, color = accent, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, onClick = onOpen)
                if (group.entries.isNotEmpty()) {
                    val totalText = Money.display(group.totalPrincipalCents, hidden)
                    Text(
                        "of $totalText",
                        color = cs.onSurfaceVariant,
                        fontSize = 11.sp,
                        maxLines = 1,
                        modifier = Modifier.copyOnLongPress(totalText, onClick = onOpen),
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Icon(Sym.KeyboardArrowRight, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
        }
    }
}

/** Lump-sum payment sheet: allocates a single payment across a person's open entries oldest-first (FIFO) with live preview. */
@Composable
private fun LumpSumClearSheet(
    group: PersonLedgerGroup,
    hidden: Boolean,
    onConfirm: (Long, LocalDate, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val isOwedToMe = group.direction == DebtDirection.OWED_TO_ME
    var amountText by rememberSaveable(group.personKey) { mutableStateOf("") }
    var date by rememberSaveable(group.personKey) { mutableStateOf(LocalDate.now()) }
    var note by rememberSaveable(group.personKey) { mutableStateOf("") }

    val parsed = Money.parse(amountText) ?: 0L
    val plan = remember(group.entries, parsed, date, note) {
        DebtLedger.allocateFifoClearance(group.entries, parsed, date, note)
    }

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle(if (isOwedToMe) "Receive from ${group.displayName}" else "Pay ${group.displayName}")
            Text(
                "Total Remaining: ${Money.display(group.principalRemainingCents, hidden)} · Cleared oldest entry first",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiChip("Full (${Money.display(group.principalRemainingCents, hidden)})", parsed == group.principalRemainingCents) {
                    amountText = Money.toInput(group.principalRemainingCents)
                }
                if (group.principalRemainingCents >= 200L) {
                    val half = group.principalRemainingCents / 2L
                    MiChip("Half (${Money.display(half, hidden)})", parsed == half) {
                        amountText = Money.toInput(half)
                    }
                }
            }

            FormGroup {
                AmountField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = if (isOwedToMe) "Amount received" else "Amount paid",
                    icon = Sym.Payments,
                )
                DateField("Date", date, { it?.let { date = it } }, Modifier.fillMaxWidth())
                LabeledField(
                    label = "Note (optional)",
                    value = note,
                    onChange = { note = it },
                    placeholder = "UPI, Cash, Bank transfer…",
                    icon = Sym.Notes,
                )
            }

            if (plan.applied.isNotEmpty()) {
                val previewLines = plan.applied.joinToString("\n") { res ->
                    val status = if (res.newRemainingCents == 0L) "Cleared 100%" else "${Money.display(res.newRemainingCents, hidden)} left"
                    "• ${res.updatedDebt.reasonLabel} (${dayLabel(res.updatedDebt.date)}): −${Money.display(res.actualClearedCents, hidden)} ($status)"
                }
                FormBanner(
                    icon = Sym.Check,
                    title = "Applies to ${plan.applied.size} ${if (plan.applied.size == 1) "entry" else "entries"} (oldest first)",
                    text = previewLines,
                )
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = plan.applied.isNotEmpty(),
                    onClick = { onConfirm(plan.totalAppliedCents, date, note.trim()) },
                ) {
                    Text(if (plan.totalAppliedCents > 0L) "Apply ${Money.display(plan.totalAppliedCents, hidden)}" else "Apply")
                }
            }
        }
    }
}

/** Add ONLY a person first; once added they appear in the list and tapping them lets you add entries. */
@Composable
private fun AddPersonSheet(
    initialDirection: DebtDirection,
    knownPeople: List<String>,
    onAdd: (String, DebtDirection) -> Unit,
    onDismiss: () -> Unit,
) {
    var direction by rememberSaveable { mutableStateOf(initialDirection) }
    var personName by rememberSaveable { mutableStateOf("") }

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle("Add Person")
            ConnectedChoice(
                listOf(
                    DebtDirection.OWED_TO_ME to "Owed to Me",
                    DebtDirection.I_OWE to "I Owe",
                ),
                direction,
            ) { direction = it }

            FormGroup {
                LabeledField(
                    label = "Person Name",
                    value = personName,
                    onChange = { personName = it },
                    placeholder = "Friend, roommate, colleague…",
                    icon = Sym.Groups,
                    keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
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

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = personName.isNotBlank(),
                    onClick = { onAdd(personName.trim(), direction) },
                ) {
                    Text("Add Person")
                }
            }
        }
    }
}

private fun interestRuleLabel(rule: com.jlees.mibudget.data.db.DebtPersonInterestEntity?, hidden: Boolean): String {
    if (rule == null || rule.interestType == DebtInterestType.NONE || rule.interestValue <= 0L) return "None"
    return when (rule.interestType) {
        DebtInterestType.NONE -> "None"
        DebtInterestType.FIXED -> "${Money.display(rule.interestValue, hidden)}/mo"
        DebtInterestType.PERCENT -> {
            val pct = String.format(Locale.US, "%.2f", rule.interestValue / 100.0).trimEnd('0').trimEnd('.')
            "$pct%/mo"
        }
    }
}

/** Opened when tapping a person's name: add amounts/reasons, see explicit cleared amounts, configure monthly interest & record interest payments. */
@Composable
private fun PersonDetailSheet(
    group: PersonLedgerGroup,
    hidden: Boolean,
    onAddAmount: () -> Unit,
    onEditEntry: (DebtEntity) -> Unit,
    onClearEntry: (DebtEntity) -> Unit,
    onDeleteEntry: (DebtEntity) -> Unit,
    onDeletePerson: () -> Unit,
    onConfigureInterest: () -> Unit,
    onRecordInterestPayment: () -> Unit,
    onRemoveSettlement: (DebtSettlementEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isOwedToMe = group.direction == DebtDirection.OWED_TO_ME
    val accent = if (group.isFullyCleared) cs.tertiary else if (isOwedToMe) cs.primary else cs.error
    val clearedWord = if (isOwedToMe) "Received" else "Paid"

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle(group.displayName)
            Text(
                if (isOwedToMe) "Owes you" else "You need to give",
                style = MaterialTheme.typography.labelLarge,
                color = accent,
            )

            // Consolidated balance card
            MiCard(Modifier.fillMaxWidth(), color = cs.surfaceContainerHighest) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailLine("Total Principal", Money.display(group.totalPrincipalCents, hidden))
                    DetailLine("Principal Cleared", Money.display(group.principalClearedCents, hidden))
                    DetailLine("Principal Remaining", Money.display(group.principalRemainingCents, hidden), bold = true)
                    if (group.interestRule != null && group.interestRule.interestType != DebtInterestType.NONE) {
                        HorizontalDivider(Modifier.padding(vertical = 2.dp))
                        DetailLine(
                            "Monthly Interest (${interestRuleLabel(group.interestRule, hidden)})",
                            "${Money.display(group.monthlyInterestCents, hidden)}/mo",
                        )
                        DetailLine(
                            "Accrued Interest (${group.accruedMonths} mo)",
                            Money.display(group.accruedInterestCents, hidden),
                        )
                        if (group.interestPaidCents > 0L) {
                            DetailLine("Interest Paid", "−${Money.display(group.interestPaidCents, hidden)}")
                        }
                    } else if (group.interestPaidCents > 0L) {
                        DetailLine("Interest Paid", "−${Money.display(group.interestPaidCents, hidden)}")
                    }
                    HorizontalDivider(Modifier.padding(vertical = 2.dp))
                    DetailLine(
                        "Remaining Balance",
                        Money.display(group.totalBalanceCents, hidden),
                        bold = true,
                        valueColor = accent,
                    )
                }
            }

            // Quick actions: Add Amount, Interest Rule, Pay Interest
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAddAmount, modifier = Modifier.weight(1f)) {
                    Icon(Sym.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Amount", maxLines = 1)
                }
                FilledTonalButton(onClick = onConfigureInterest) {
                    Icon(Sym.Percent, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Interest", maxLines = 1)
                }
            }
            if (group.monthlyInterestCents > 0L || group.interestRemainingCents > 0L || group.totalBalanceCents > 0L) {
                FilledTonalButton(onClick = onRecordInterestPayment, modifier = Modifier.fillMaxWidth()) {
                    Icon(Sym.Payments, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Record Interest Payment (Deduct from Balance)")
                }
            }

            // All entries for this person — showing EACH reason, progress bar %, explicit received/cleared amount, Clear & Delete!
            FormHeading("Entries (${group.entries.size})")
            if (group.entries.isEmpty()) {
                Text(
                    "No amounts added yet. Tap Add Amount above to record an amount and reason.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            group.entries.forEach { entry ->
                val rem = entry.remainingCents
                val cleared = entry.settledCents
                val fraction = if (entry.amountCents > 0L) (cleared.toFloat() / entry.amountCents.toFloat()).coerceIn(0f, 1f) else 0f
                val pct = (fraction * 100f).toInt()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(cs.surfaceContainerHighest)
                        .clickable { onEditEntry(entry) }
                        .padding(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.reasonLabel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${dayLabel(entry.date)} · Total ${Money.display(entry.amountCents, hidden)}" +
                                    if (entry.note.isNotBlank()) " · ${entry.note}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!entry.isSettled) {
                            Spacer(Modifier.width(6.dp))
                            FilledTonalButton(
                                onClick = { onClearEntry(entry) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Text("Clear", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        IconButton(onClick = { onDeleteEntry(entry) }, modifier = Modifier.size(34.dp)) {
                            Icon(Sym.Delete, "Delete entry", Modifier.size(18.dp), tint = cs.error)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ProgressBar(fraction, if (entry.isSettled) cs.tertiary else accent, Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "$pct%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (entry.isSettled) cs.tertiary else accent,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (entry.isSettled) {
                            "$clearedWord ${Money.display(cleared, hidden)} of ${Money.display(entry.amountCents, hidden)} (100%)"
                        } else {
                            "$clearedWord ${Money.display(cleared, hidden)} · Left ${Money.display(rem, hidden)}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (entry.isSettled) cs.tertiary else accent,
                    )
                }
            }

            // Clearance & Interest Payment History
            if (group.settlements.isNotEmpty()) {
                FormHeading("Clearance & Interest History (${group.settlements.size})")
                group.settlements.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "−${Money.display(s.amountCents, hidden)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.tertiary,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (s.isInterest) "Interest" else "Principal",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (s.isInterest) cs.secondary else cs.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "· ${dayLabel(s.date)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            if (s.note.isNotBlank()) {
                                Text(s.note, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { onRemoveSettlement(s) }) {
                            Icon(Sym.Undo, "Undo payment", tint = cs.onSurfaceVariant)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onDeletePerson,
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                ) {
                    Icon(Sym.Delete, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete Person")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String, bold: Boolean = false, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        )
        AutoScrollAmount(
            value = value,
            color = valueColor,
            fontSize = if (bold) 14.sp else 12.sp,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
        )
    }
}

/** Merged Interest sheet: tab 1 = Monthly Interest rule (None/Fixed/%), tab 2 = Pay Interest (deduct from balance). */
@Composable
private fun CombinedInterestSheet(
    group: PersonLedgerGroup,
    hidden: Boolean,
    onSaveRule: (DebtInterestType, Long, LocalDate) -> Unit,
    onPayInterest: (Long, LocalDate, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf("rule") }
    val existing = group.interestRule
    var type by rememberSaveable { mutableStateOf(existing?.interestType ?: DebtInterestType.NONE) }
    var fixedText by rememberSaveable {
        mutableStateOf(
            if (existing?.interestType == DebtInterestType.FIXED && existing.interestValue > 0L)
                Money.toInput(existing.interestValue) else "",
        )
    }
    var percentText by rememberSaveable {
        mutableStateOf(
            if (existing?.interestType == DebtInterestType.PERCENT && existing.interestValue > 0L)
                String.format(Locale.US, "%.2f", existing.interestValue / 100.0).trimEnd('0').trimEnd('.') else "",
        )
    }
    var startDate by rememberSaveable {
        mutableStateOf(existing?.startDate ?: group.entries.minOfOrNull { it.date } ?: LocalDate.now())
    }

    val defaultPayAmt = when {
        group.interestRemainingCents > 0L -> group.interestRemainingCents
        group.monthlyInterestCents > 0L -> group.monthlyInterestCents
        else -> 0L
    }
    var payAmountText by rememberSaveable { mutableStateOf(if (defaultPayAmt > 0L) Money.toInput(defaultPayAmt) else "") }
    var payDate by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var payNote by rememberSaveable { mutableStateOf("") }

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle("Interest · ${group.displayName}")
            ConnectedChoice(
                listOf("rule" to "Monthly Rate", "pay" to "Pay Interest"),
                mode,
            ) { mode = it }

            if (mode == "rule") {
                val valueToSave: Long = when (type) {
                    DebtInterestType.NONE -> 0L
                    DebtInterestType.FIXED -> Money.parse(fixedText) ?: 0L
                    DebtInterestType.PERCENT -> ((percentText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0) * 100.0).toLong()
                }
                val previewMonthly = when (type) {
                    DebtInterestType.NONE -> 0L
                    DebtInterestType.FIXED -> valueToSave
                    DebtInterestType.PERCENT -> (group.principalRemainingCents.toDouble() * (valueToSave / 10_000.0)).toLong()
                }
                val canSave = type == DebtInterestType.NONE || valueToSave > 0L
                ConnectedChoice(
                    listOf(DebtInterestType.NONE to "None", DebtInterestType.FIXED to "Fixed / Mo", DebtInterestType.PERCENT to "% / Mo"),
                    type,
                ) { type = it }
                if (type == DebtInterestType.FIXED) {
                    FormGroup {
                        AmountField(fixedText, { fixedText = it }, Modifier.fillMaxWidth(), label = "Fixed Monthly Interest", icon = Sym.Payments)
                        DateField("Starts on", startDate, { it?.let { startDate = it } }, Modifier.fillMaxWidth())
                    }
                } else if (type == DebtInterestType.PERCENT) {
                    FormGroup {
                        LabeledField(
                            label = "Monthly Rate (% of total owed)",
                            value = percentText,
                            onChange = { percentText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            placeholder = "e.g. 2 or 1.5",
                            icon = Sym.Percent,
                            keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                        DateField("Starts on", startDate, { it?.let { startDate = it } }, Modifier.fillMaxWidth())
                    }
                }
                if (type != DebtInterestType.NONE && previewMonthly > 0L) {
                    FormBanner(Sym.Percent, "+${Money.display(previewMonthly, hidden)} per month", "Added monthly from ${dayLabel(startDate)}.")
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = canSave, onClick = { onSaveRule(type, valueToSave, startDate) }) { Text("Save") }
                }
            } else {
                val parsed = Money.parse(payAmountText) ?: 0L
                val newBalance = (group.totalBalanceCents - parsed).coerceAtLeast(0L)
                if (group.monthlyInterestCents > 0L || group.interestRemainingCents > 0L) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (group.monthlyInterestCents > 0L) {
                            MiChip("1 Month (${Money.display(group.monthlyInterestCents, hidden)})", parsed == group.monthlyInterestCents) {
                                payAmountText = Money.toInput(group.monthlyInterestCents)
                            }
                        }
                        if (group.interestRemainingCents > 0L && group.interestRemainingCents != group.monthlyInterestCents) {
                            MiChip("All Accrued (${Money.display(group.interestRemainingCents, hidden)})", parsed == group.interestRemainingCents) {
                                payAmountText = Money.toInput(group.interestRemainingCents)
                            }
                        }
                    }
                }
                FormGroup {
                    AmountField(payAmountText, { payAmountText = it }, Modifier.fillMaxWidth(), label = "Interest payment amount", icon = Sym.Payments)
                    DateField("Paid on", payDate, { it?.let { payDate = it } }, Modifier.fillMaxWidth())
                    LabeledField("Note (optional)", payNote, { payNote = it }, placeholder = "UPI, Cash…", icon = Sym.Notes)
                }
                if (parsed > 0L) {
                    FormBanner(
                        Sym.Payments,
                        "New Balance: ${Money.display(newBalance, hidden)}",
                        "${Money.display(group.totalBalanceCents, hidden)} − ${Money.display(parsed, hidden)} = ${Money.display(newBalance, hidden)}",
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = parsed > 0L, onClick = { onPayInterest(parsed, payDate, payNote.trim()) }) {
                        Text(if (parsed > 0L) "Deduct ${Money.display(parsed, hidden)}" else "Deduct")
                    }
                }
            }
        }
    }
}

/** Configures monthly Fixed or % interest for a person. */
@Composable
private fun PersonInterestSheet(
    group: PersonLedgerGroup,
    hidden: Boolean,
    onSave: (DebtInterestType, Long, LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val existing = group.interestRule
    var type by rememberSaveable { mutableStateOf(existing?.interestType ?: DebtInterestType.NONE) }
    var fixedText by rememberSaveable {
        mutableStateOf(
            if (existing?.interestType == DebtInterestType.FIXED && existing.interestValue > 0L)
                Money.toInput(existing.interestValue) else "",
        )
    }
    var percentText by rememberSaveable {
        mutableStateOf(
            if (existing?.interestType == DebtInterestType.PERCENT && existing.interestValue > 0L)
                String.format(Locale.US, "%.2f", existing.interestValue / 100.0).trimEnd('0').trimEnd('.') else "",
        )
    }
    var startDate by rememberSaveable {
        mutableStateOf(existing?.startDate ?: group.entries.minOfOrNull { it.date } ?: LocalDate.now())
    }

    val valueToSave: Long = when (type) {
        DebtInterestType.NONE -> 0L
        DebtInterestType.FIXED -> Money.parse(fixedText) ?: 0L
        DebtInterestType.PERCENT -> ((percentText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0) * 100.0).toLong()
    }
    val previewMonthly = when (type) {
        DebtInterestType.NONE -> 0L
        DebtInterestType.FIXED -> valueToSave
        DebtInterestType.PERCENT -> (group.principalRemainingCents.toDouble() * (valueToSave / 10_000.0)).toLong()
    }
    val canSave = type == DebtInterestType.NONE || valueToSave > 0L

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle("Monthly Interest · ${group.displayName}")
            Text(
                "Adds monthly interest to ${group.displayName}'s balance based on total owed (${Money.display(group.principalRemainingCents, hidden)}).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            ConnectedChoice(
                listOf(
                    DebtInterestType.NONE to "None",
                    DebtInterestType.FIXED to "Fixed / Mo",
                    DebtInterestType.PERCENT to "% / Mo",
                ),
                type,
            ) { type = it }

            if (type == DebtInterestType.FIXED) {
                FormGroup {
                    AmountField(
                        value = fixedText,
                        onValueChange = { fixedText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = "Fixed Monthly Interest Amount",
                        icon = Sym.Payments,
                    )
                    DateField("Interest starts on", startDate, { it?.let { startDate = it } }, Modifier.fillMaxWidth())
                }
            } else if (type == DebtInterestType.PERCENT) {
                FormGroup {
                    LabeledField(
                        label = "Monthly Interest Rate (% of total owed)",
                        value = percentText,
                        onChange = { percentText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        placeholder = "e.g. 2 or 1.5",
                        icon = Sym.Percent,
                        keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    DateField("Interest starts on", startDate, { it?.let { startDate = it } }, Modifier.fillMaxWidth())
                }
            }

            if (type != DebtInterestType.NONE && previewMonthly > 0L) {
                FormBanner(
                    icon = Sym.Percent,
                    title = "+${Money.display(previewMonthly, hidden)} per month",
                    text = "Added automatically each month from ${dayLabel(startDate)}. Record interest payments to deduct from balance.",
                )
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(enabled = canSave, onClick = { onSave(type, valueToSave, startDate) }) {
                    Text("Save Interest")
                }
            }
        }
    }
}

/** Records an interest payment for a person, immediately deducting that amount from their balance. */
@Composable
private fun InterestPaymentSheet(
    group: PersonLedgerGroup,
    hidden: Boolean,
    onPay: (Long, LocalDate, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val defaultAmt = when {
        group.interestRemainingCents > 0L -> group.interestRemainingCents
        group.monthlyInterestCents > 0L -> group.monthlyInterestCents
        else -> 0L
    }
    var amountText by rememberSaveable { mutableStateOf(if (defaultAmt > 0L) Money.toInput(defaultAmt) else "") }
    var date by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var note by rememberSaveable { mutableStateOf("") }

    val parsed = Money.parse(amountText) ?: 0L
    val newBalance = (group.totalBalanceCents - parsed).coerceAtLeast(0L)

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle("Interest Payment · ${group.displayName}")
            Text(
                "Current Balance: ${Money.display(group.totalBalanceCents, hidden)}" +
                    if (group.interestRemainingCents > 0L) " · Accrued Interest: ${Money.display(group.interestRemainingCents, hidden)}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (group.monthlyInterestCents > 0L || group.interestRemainingCents > 0L) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (group.monthlyInterestCents > 0L) {
                        MiChip("1 Month (${Money.display(group.monthlyInterestCents, hidden)})", parsed == group.monthlyInterestCents) {
                            amountText = Money.toInput(group.monthlyInterestCents)
                        }
                    }
                    if (group.interestRemainingCents > 0L && group.interestRemainingCents != group.monthlyInterestCents) {
                        MiChip("All Accrued (${Money.display(group.interestRemainingCents, hidden)})", parsed == group.interestRemainingCents) {
                            amountText = Money.toInput(group.interestRemainingCents)
                        }
                    }
                }
            }

            FormGroup {
                AmountField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "Interest payment amount",
                    icon = Sym.Payments,
                )
                DateField("Paid on", date, { it?.let { date = it } }, Modifier.fillMaxWidth())
                LabeledField(
                    label = "Note (optional)",
                    value = note,
                    onChange = { note = it },
                    placeholder = "Monthly interest, Cash, UPI…",
                    icon = Sym.Notes,
                )
            }

            if (parsed > 0L) {
                FormBanner(
                    icon = Sym.Payments,
                    title = "New Balance: ${Money.display(newBalance, hidden)}",
                    text = "${Money.display(group.totalBalanceCents, hidden)} − ${Money.display(parsed, hidden)} = ${Money.display(newBalance, hidden)}",
                )
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(enabled = parsed > 0L, onClick = { onPay(parsed, date, note.trim()) }) {
                    Text("Deduct ${if (parsed > 0L) Money.display(parsed, hidden) else "Interest"}")
                }
            }
        }
    }
}

/**
 * Partial or full principal clearance sheet: shows a live subtraction preview
 * (`remaining − cleared = new remaining`), quick Full/Half chips, and clearance history with Undo.
 */
@Composable
private fun ClearDebtSheet(
    debt: DebtEntity,
    settlements: List<DebtSettlementEntity>,
    hidden: Boolean,
    onClear: (Long, LocalDate, String) -> Unit,
    onRemoveSettlement: (DebtSettlementEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val remaining = debt.remainingCents
    var amountText by rememberSaveable(debt.id) { mutableStateOf(Money.toInput(remaining)) }
    var date by rememberSaveable(debt.id) { mutableStateOf(LocalDate.now()) }
    var note by rememberSaveable(debt.id) { mutableStateOf("") }

    val parsedCents = Money.parse(amountText)
    val effectiveClear = (parsedCents ?: 0L).coerceIn(0L, remaining)
    val newRemaining = (remaining - effectiveClear).coerceAtLeast(0L)
    val canConfirm = effectiveClear > 0L

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle("Clear ${debt.reasonLabel}")
            Text(
                "${debt.personName} · Remaining ${Money.display(remaining, hidden)} (Cleared ${Money.display(debt.settledCents, hidden)} of ${Money.display(debt.amountCents, hidden)})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiChip("Full (${Money.display(remaining, hidden)})", effectiveClear == remaining) {
                    amountText = Money.toInput(remaining)
                }
                if (remaining >= 200L) {
                    val half = remaining / 2L
                    MiChip("Half (${Money.display(half, hidden)})", effectiveClear == half) {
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
            PanelTitle(if (isNew) "Add Amount" else "Edit Entry")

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
            }

            FormGroup {
                DateField("Date", date, { it?.let { date = it } }, Modifier.fillMaxWidth())
                DateField("Due Date (optional)", dueDate, { dueDate = it }, Modifier.fillMaxWidth())
                LabeledField(
                    label = "Note (optional)",
                    value = note,
                    onChange = { note = it },
                    placeholder = "Extra details…",
                    icon = Sym.Notes,
                )
            }

            if (onClearClick != null) {
                FilledTonalButton(onClick = onClearClick, modifier = Modifier.fillMaxWidth()) {
                    Text("Clear / Settle Amount (${Money.display(initial.remainingCents, hidden)} left)")
                }
            }

            if (settlements.isNotEmpty()) {
                FormHeading("Clearance History (${Money.display(initial.settledCents, hidden)} cleared)")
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
                            Icon(Sym.Undo, "Undo clearance", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Delete") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = canSave,
                    onClick = {
                        val amt = parsedCents ?: return@Button
                        onSave(
                            initial.copy(
                                personName = personName.trim(),
                                direction = direction,
                                amountCents = amt,
                                settledCents = initial.settledCents.coerceIn(0L, amt),
                                reason = reason,
                                customReason = customReason.trim(),
                                date = date,
                                dueDate = dueDate,
                                note = note.trim(),
                            )
                        )
                    },
                ) {
                    Text(if (isNew) "Add" else "Save")
                }
            }
        }
    }
}
