package com.jlees.mibudget.ui.loans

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.data.db.LoanEntity
import com.jlees.mibudget.domain.LoanMath
import com.jlees.mibudget.domain.LoanStatement
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.common.BarButton
import com.jlees.mibudget.ui.common.BoneRows
import com.jlees.mibudget.ui.common.EmptyLine
import com.jlees.mibudget.ui.common.FormBanner
import com.jlees.mibudget.ui.common.FormGroup
import com.jlees.mibudget.ui.common.FormHeading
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
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.common.AutoScrollAmount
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
fun LoansScreen(
    onBack: (() -> Unit)? = null,
    onOpenLoan: ((String) -> Unit)? = null,
    vm: LoansViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val hidden = LocalSettings.current.hideAmounts
    val hostedQuery = LocalSheetQuery.current
    var ownQuery by rememberSaveable { mutableStateOf("") }
    val q = (hostedQuery ?: ownQuery).trim()

    var editing by remember { mutableStateOf<Pair<LoanEntity, Boolean>?>(null) }
    var sortMenu by rememberSaveable { mutableStateOf(false) }
    var viewingId by rememberSaveable { mutableStateOf<String?>(null) }
    val viewing = remember(state.statements, viewingId) {
        viewingId?.let { id -> state.statements.firstOrNull { it.loan.id == id } }
    }

    val shown = remember(state.statements, q) {
        if (q.isEmpty()) state.statements
        else state.statements.filter { st ->
            st.loan.name.contains(q, ignoreCase = true) ||
                st.loan.lender.contains(q, ignoreCase = true) ||
                st.loan.note.contains(q, ignoreCase = true)
        }
    }

    com.jlees.mibudget.ui.common.PanIn(com.jlees.mibudget.data.PanArea.LOANS) {
    MiScaffold(
        title = "Loans",
        onBack = onBack,
        actions = {
            IconButton(onClick = { sortMenu = true }) { Icon(Sym.Sort, "Sort") }
            com.jlees.mibudget.ui.common.MiMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                LoanSort.entries.forEach { s ->
                    DropdownMenuItem(text = { Text(s.label) }, onClick = { vm.sort.value = s; sortMenu = false })
                }
            }
        },
        pill = PillSpec("Search Loans", onTap = {}, query = ownQuery, onQuery = { ownQuery = it }),
        fabs = SheetFabs(
            BarButton(Sym.Add, "Add Loan") {
                editing = LoanEntity(
                    name = "",
                    lender = "",
                    principalCents = 0L,
                    annualInterestRatePercent = 8.5,
                    termYears = 5,
                    termMonths = 0,
                    emiCents = 0L,
                    paymentDate = LocalDate.now(),
                    monthsCleared = 0,
                ) to true
            },
        ),
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (state.loading) {
                item(key = "skeleton") { BoneRows(4) }
                return@LazyColumn
            }

            item(key = "summary") {
                val sum = state.summary
                val remText = Money.display(sum.totalRemainingPrincipalCents, hidden)
                val emiText = Money.display(sum.totalMonthlyEmiCents, hidden)
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MiCard(Modifier.weight(1f).fillMaxHeight(), color = MaterialTheme.colorScheme.primaryContainer) {
                        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "Remaining Principal",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(4.dp))
                            AutoScrollAmount(
                                value = remText,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "${sum.activeLoanCount} active" + if (sum.paidOffCount > 0) " · ${sum.paidOffCount} paid off" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                maxLines = 1,
                            )
                        }
                    }
                    MiCard(Modifier.weight(1f).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "Monthly EMI",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(4.dp))
                            AutoScrollAmount(
                                value = emiText,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "per month total",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (shown.isEmpty()) {
                item(key = "empty") {
                    EmptyLine(
                        icon = Sym.AccountBalance,
                        text = if (q.isNotEmpty()) "No matching loans" else "No loans yet",
                    )
                }
            } else {
                items(shown, key = { it.loan.id }) { st ->
                    LoanRow(
                        st = st,
                        hidden = hidden,
                        onOpen = {
                            if (onOpenLoan != null) onOpenLoan(st.loan.id) else viewingId = st.loan.id
                        },
                    )
                }
            }
        }
    }
    }

    viewing?.let { st ->
        LoanStatementSheet(
            st = st,
            hidden = hidden,
            onEdit = { viewingId = null; editing = st.loan to false },
            onDelete = { viewingId = null; vm.deleteLoan(st.loan) },
            onDismiss = { viewingId = null },
        )
    }

    editing?.let { (initial, isNew) ->
        LoanEditSheet(
            initial = initial,
            isNew = isNew,
            hidden = hidden,
            onSave = { updated -> vm.saveLoan(updated); editing = null },
            onDelete = if (isNew) null else { { vm.deleteLoan(initial); editing = null } },
            onDismiss = { editing = null },
        )
    }
}

/** Full-screen bank loan statement page (matches MiScaffold header size & font of previous page). */
@Composable
fun LoanDetailScreen(
    loanId: String,
    onBack: () -> Unit,
    vm: LoansViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val hidden = LocalSettings.current.hideAmounts
    val cs = MaterialTheme.colorScheme
    val st = remember(state.statements, loanId) { state.statements.firstOrNull { it.loan.id == loanId } }
    var editing by remember { mutableStateOf(false) }

    com.jlees.mibudget.ui.common.PanIn(com.jlees.mibudget.data.PanArea.LOANS) {
    MiScaffold(
        title = st?.loan?.name ?: "Loan Statement",
        onBack = onBack,
        actions = {
            if (st != null) {
                IconButton(onClick = { editing = true }) {
                    Icon(Sym.Edit, "Edit loan")
                }
                IconButton(onClick = { vm.deleteLoan(st.loan); onBack() }) {
                    Icon(Sym.Delete, "Delete loan", tint = cs.error)
                }
            }
        },
    ) { padding ->
        if (st == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyLine(Sym.AccountBalance, "Loan not found")
            }
        } else {
            val loan = st.loan
            val rateStr = String.format(Locale.US, "%.2f", loan.annualInterestRatePercent).trimEnd('0').trimEnd('.')
            val meta = buildList {
                if (loan.lender.isNotBlank()) add(loan.lender)
                add("$rateStr% p.a.")
                val termParts = buildList {
                    if (loan.termYears > 0) add("${loan.termYears}y")
                    if (loan.termMonths > 0) add("${loan.termMonths}m")
                }.joinToString(" ")
                if (termParts.isNotEmpty()) add(termParts)
                add("EMI ${Money.display(loan.emiCents, hidden)}")
            }.joinToString(" · ")

            LazyColumn(
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = padding.calculateTopPadding() + 4.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "meta") {
                    OneLine(meta, color = cs.onSurfaceVariant, fontSize = 12.sp)
                }
                item(key = "summary") {
                    MiCard(Modifier.fillMaxWidth(), color = cs.surfaceContainerHighest) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatementLine("Start Date", dayLabel(loan.paymentDate))
                            StatementLine("Original Loan Amount", Money.display(loan.principalCents, hidden))
                            StatementLine("Remaining Principal", Money.display(st.remainingPrincipalCents, hidden), bold = true, accent = true)
                            StatementLine("Principal Paid (${st.monthsCleared}/${st.totalTermMonths} mo)", Money.display(st.principalPaidCents, hidden))
                            StatementLine("Interest Paid So Far", Money.display(st.interestPaidCents, hidden))
                            StatementLine("Total Paid So Far", Money.display(st.totalPaidCents, hidden))
                            if (!st.isPaidOff) {
                                StatementLine("Est. Remaining Interest", Money.display(st.estimatedRemainingInterestCents, hidden))
                                st.nextPaymentDate?.let { StatementLine("Next Payment Date", dayLabel(it)) }
                            }
                        }
                    }
                }
                item(key = "sched-hdr") {
                    Column {
                        FormHeading("Amortization Schedule (${st.schedule.size} months)")
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text("#", Modifier.width(34.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                            Text("Date", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                            Text("Principal", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                            Text("Interest", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                            Text("Balance", Modifier.weight(1.1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                }
                items(st.schedule, key = { it.monthNumber }) { row ->
                    val bg = if (row.cleared) cs.primaryContainer.copy(alpha = 0.25f) else cs.surfaceContainerHighest.copy(alpha = 0.5f)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(bg).padding(vertical = 7.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (row.cleared) "${row.monthNumber}✓" else "${row.monthNumber}",
                            Modifier.width(34.dp),
                            fontSize = 11.sp,
                            fontWeight = if (row.cleared) FontWeight.Bold else FontWeight.Normal,
                            color = if (row.cleared) cs.primary else cs.onSurfaceVariant,
                        )
                        Text(
                            "${row.paymentDate.month.name.take(3)} ${row.paymentDate.year % 100}",
                            Modifier.weight(1f),
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                        Text(Money.displayCompact(row.principalComponentCents, hidden), Modifier.weight(1f), fontSize = 11.sp, maxLines = 1)
                        Text(Money.displayCompact(row.interestComponentCents, hidden), Modifier.weight(1f), fontSize = 11.sp, color = cs.onSurfaceVariant, maxLines = 1)
                        Text(Money.displayCompact(row.closingPrincipalCents, hidden), Modifier.weight(1.1f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
    }

    if (st != null && editing) {
        LoanEditSheet(
            initial = st.loan,
            isNew = false,
            hidden = hidden,
            onSave = { updated -> vm.saveLoan(updated); editing = false },
            onDelete = { vm.deleteLoan(st.loan); editing = false; onBack() },
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun LoanRow(
    st: LoanStatement,
    hidden: Boolean,
    onOpen: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val loan = st.loan
    val fraction = if (loan.principalCents > 0L) (st.principalPaidCents.toFloat() / loan.principalCents.toFloat()).coerceIn(0f, 1f) else 1f
    val pct = (fraction * 100f).toInt()
    val rateStr = String.format(Locale.US, "%.2f", loan.annualInterestRatePercent).trimEnd('0').trimEnd('.')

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
                Modifier.size(44.dp).clip(CircleShape).background(if (st.isPaidOff) cs.tertiaryContainer else cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (st.isPaidOff) Sym.Check else Sym.AccountBalance,
                    null,
                    Modifier.size(22.dp),
                    tint = if (st.isPaidOff) cs.onTertiaryContainer else cs.onPrimaryContainer,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                OneLine(loan.name, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                val sub = buildList {
                    if (loan.lender.isNotBlank()) add(loan.lender)
                    add("$rateStr% p.a.")
                    add("${st.monthsCleared}/${st.totalTermMonths} mo")
                }.joinToString(" · ")
                OneLine(sub, color = cs.onSurfaceVariant, fontSize = 12.sp)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                val remRowText = if (st.isPaidOff) "Paid Off" else Money.display(st.remainingPrincipalCents, hidden)
                val emiRowText = Money.display(loan.emiCents, hidden)
                AutoScrollAmount(
                    value = remRowText,
                    color = if (st.isPaidOff) cs.tertiary else cs.primary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    onClick = onOpen,
                )
                Text(
                    "EMI $emiRowText",
                    color = cs.onSurfaceVariant,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.copyOnLongPress(emiRowText, onClick = onOpen),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ProgressBar(fraction, if (st.isPaidOff) cs.tertiary else cs.primary, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text("$pct%", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Principal paid ${Money.display(st.principalPaidCents, hidden)} · Interest paid ${Money.display(st.interestPaidCents, hidden)}",
            color = cs.onSurfaceVariant,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        st.nextPaymentDate?.let { next ->
            Text(
                "Next EMI: ${dayLabel(next)} · ${st.remainingMonths} mo left · auto-updates monthly",
                color = cs.onSurfaceVariant,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LoanStatementSheet(
    st: LoanStatement,
    hidden: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val loan = st.loan
    val rateStr = String.format(Locale.US, "%.2f", loan.annualInterestRatePercent).trimEnd('0').trimEnd('.')

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle(loan.name)
            val meta = buildList {
                if (loan.lender.isNotBlank()) add(loan.lender)
                add("$rateStr% p.a.")
                val termParts = buildList {
                    if (loan.termYears > 0) add("${loan.termYears}y")
                    if (loan.termMonths > 0) add("${loan.termMonths}m")
                }.joinToString(" ")
                if (termParts.isNotEmpty()) add(termParts)
                add("EMI ${Money.display(loan.emiCents, hidden)}")
            }.joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)

            // Bank statement key figures
            MiCard(Modifier.fillMaxWidth(), color = cs.surfaceContainerHighest) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatementLine("Start Date", dayLabel(loan.paymentDate))
                    StatementLine("Original Loan Amount", Money.display(loan.principalCents, hidden))
                    StatementLine("Remaining Principal", Money.display(st.remainingPrincipalCents, hidden), bold = true, accent = true)
                    StatementLine("Principal Paid (${st.monthsCleared}/${st.totalTermMonths} mo)", Money.display(st.principalPaidCents, hidden))
                    StatementLine("Interest Paid So Far", Money.display(st.interestPaidCents, hidden))
                    StatementLine("Total Paid So Far", Money.display(st.totalPaidCents, hidden))
                    if (!st.isPaidOff) {
                        StatementLine("Est. Remaining Interest", Money.display(st.estimatedRemainingInterestCents, hidden))
                        st.nextPaymentDate?.let { StatementLine("Next Payment Date", dayLabel(it)) }
                    }
                }
            }

            // Amortization schedule (bank statement style)
            FormHeading("Amortization Schedule")
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text("#", Modifier.width(30.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                Text("Date", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                Text("Principal", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                Text("Interest", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
                Text("Balance", Modifier.weight(1.1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
            }
            HorizontalDivider()
            // Show recent cleared months + upcoming months (cap to 36 rows for crisp scrolling)
            val startIdx = (st.monthsCleared - 6).coerceAtLeast(0)
            val slice = st.schedule.drop(startIdx).take(36)
            slice.forEach { row ->
                val bg = if (row.cleared) cs.primaryContainer.copy(alpha = 0.25f) else cs.surface
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(bg).padding(vertical = 5.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (row.cleared) "${row.monthNumber}✓" else "${row.monthNumber}",
                        Modifier.width(30.dp),
                        fontSize = 11.sp,
                        fontWeight = if (row.cleared) FontWeight.Bold else FontWeight.Normal,
                        color = if (row.cleared) cs.primary else cs.onSurfaceVariant,
                    )
                    Text(
                        "${row.paymentDate.month.name.take(3)} ${row.paymentDate.year % 100}",
                        Modifier.weight(1f),
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                    Text(Money.displayCompact(row.principalComponentCents, hidden), Modifier.weight(1f), fontSize = 11.sp, maxLines = 1)
                    Text(Money.displayCompact(row.interestComponentCents, hidden), Modifier.weight(1f), fontSize = 11.sp, color = cs.onSurfaceVariant, maxLines = 1)
                    Text(Money.displayCompact(row.closingPrincipalCents, hidden), Modifier.weight(1.1f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (st.schedule.size > startIdx + slice.size) {
                Text(
                    "… ${st.schedule.size - (startIdx + slice.size)} more months to payoff",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }

            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = cs.error)) {
                    Text("Delete")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Close") }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = onEdit) { Text("Edit Loan") }
            }
        }
    }
}

@Composable
private fun StatementLine(label: String, value: String, bold: Boolean = false, accent: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        )
        Text(
            value,
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.copyOnLongPress(value),
        )
    }
}

@Composable
private fun LoanEditSheet(
    initial: LoanEntity,
    isNew: Boolean,
    hidden: Boolean,
    onSave: (LoanEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var lender by rememberSaveable { mutableStateOf(initial.lender) }
    var principalText by rememberSaveable { mutableStateOf(if (initial.principalCents > 0L) Money.toInput(initial.principalCents) else "") }
    var rateText by rememberSaveable {
        mutableStateOf(
            if (initial.annualInterestRatePercent > 0.0)
                String.format(Locale.US, "%.2f", initial.annualInterestRatePercent).trimEnd('0').trimEnd('.')
            else "",
        )
    }
    var yearsText by rememberSaveable { mutableStateOf(if (initial.termYears > 0) initial.termYears.toString() else "") }
    var monthsText by rememberSaveable { mutableStateOf(if (initial.termMonths > 0) initial.termMonths.toString() else "") }
    var emiText by rememberSaveable { mutableStateOf(if (initial.emiCents > 0L) Money.toInput(initial.emiCents) else "") }
    var paymentDate by rememberSaveable { mutableStateOf(initial.paymentDate) }
    var clearedText by rememberSaveable { mutableStateOf(if (initial.monthsCleared > 0) initial.monthsCleared.toString() else "0") }
    var note by rememberSaveable { mutableStateOf(initial.note) }

    val principalCents = Money.parse(principalText) ?: 0L
    val rate = rateText.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
    val years = yearsText.toIntOrNull()?.coerceIn(0, 50) ?: 0
    val months = monthsText.toIntOrNull()?.coerceIn(0, 11) ?: 0
    val totalTerm = (years * 12 + months).coerceAtLeast(0)
    val autoEmi = if (principalCents > 0L && totalTerm > 0) LoanMath.calculateEmiCents(principalCents, rate, totalTerm) else 0L
    val parsedEmi = Money.parse(emiText) ?: autoEmi
    val cleared = (clearedText.toIntOrNull() ?: 0).coerceIn(0, totalTerm.coerceAtLeast(1))

    val preview = remember(principalCents, rate, years, months, parsedEmi, paymentDate, cleared) {
        if (principalCents > 0L && totalTerm > 0 && parsedEmi > 0L) {
            LoanMath.statement(
                LoanEntity(
                    name = name.ifBlank { "Loan" },
                    principalCents = principalCents,
                    annualInterestRatePercent = rate,
                    termYears = years,
                    termMonths = months,
                    emiCents = parsedEmi,
                    paymentDate = paymentDate,
                    monthsCleared = cleared,
                )
            )
        } else null
    }

    val canSave = name.isNotBlank() && principalCents > 0L && totalTerm > 0 && parsedEmi > 0L

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle(if (isNew) "Add Loan" else "Edit Loan")

            FormGroup {
                LabeledField(
                    label = "Loan Name",
                    value = name,
                    onChange = { name = it },
                    placeholder = "Home Loan, Car Loan, Personal Loan…",
                    icon = Sym.AccountBalance,
                    keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                LabeledField(
                    label = "Bank / Lender (optional)",
                    value = lender,
                    onChange = { lender = it },
                    placeholder = "HDFC, SBI, ICICI…",
                    icon = Sym.Storefront,
                    keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                AmountField(
                    value = principalText,
                    onValueChange = { principalText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "Loan Amount",
                    icon = Sym.Payments,
                )
                LabeledField(
                    label = "Interest Rate (% per year)",
                    value = rateText,
                    onChange = { rateText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    placeholder = "e.g. 8.5",
                    icon = Sym.Percent,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    FormGroup {
                        LabeledField(
                            label = "Term (Years)",
                            value = yearsText,
                            onChange = { yearsText = it.filter(Char::isDigit).take(2) },
                            placeholder = "0",
                            keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                }
                Box(Modifier.weight(1f)) {
                    FormGroup {
                        LabeledField(
                            label = "Term (Months)",
                            value = monthsText,
                            onChange = { monthsText = it.filter(Char::isDigit).take(2) },
                            placeholder = "0",
                            keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                }
            }

            FormGroup {
                AmountField(
                    value = emiText,
                    onValueChange = { emiText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = if (autoEmi > 0L && emiText.isBlank()) "EMI Amount (Auto: ${Money.display(autoEmi, hidden)})" else "EMI Amount",
                    icon = Sym.Autorenew,
                )
                DateField("Start Date (EMI Due Day)", paymentDate, { it?.let { paymentDate = it } }, Modifier.fillMaxWidth())
                val autoElapsed = LoanMath.elapsedDueMonths(paymentDate, totalTerm.coerceAtLeast(1))
                LabeledField(
                    label = if (autoElapsed > 0) "Months Cleared (Auto from start: $autoElapsed)" else "Months Cleared (optional extra)",
                    value = clearedText,
                    onChange = { clearedText = it.filter(Char::isDigit).take(3) },
                    placeholder = "$autoElapsed",
                    icon = Sym.Check,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                LabeledField(
                    label = "Note (optional)",
                    value = note,
                    onChange = { note = it },
                    placeholder = "Loan account no., remarks…",
                    icon = Sym.Notes,
                )
            }

            if (autoEmi > 0L && emiText.isNotBlank() && Money.parse(emiText) != autoEmi) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                    MiChip("Use formula EMI: ${Money.display(autoEmi, hidden)}", false) {
                        emiText = Money.toInput(autoEmi)
                    }
                }
            }

            preview?.let { st ->
                FormBanner(
                    icon = Sym.AccountBalance,
                    title = "Remaining Principal: ${Money.display(st.remainingPrincipalCents, hidden)}",
                    text = "Paid ${Money.display(st.principalPaidCents, hidden)} principal + ${Money.display(st.interestPaidCents, hidden)} interest · ${st.remainingMonths} mo left",
                )
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Text("Delete")
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = canSave,
                    onClick = {
                        onSave(
                            initial.copy(
                                name = name.trim(),
                                lender = lender.trim(),
                                principalCents = principalCents,
                                annualInterestRatePercent = rate,
                                termYears = years,
                                termMonths = if (years == 0 && months == 0) 1 else months,
                                emiCents = parsedEmi,
                                paymentDate = paymentDate,
                                monthsCleared = cleared,
                                note = note.trim(),
                            )
                        )
                    },
                ) {
                    Text(if (isNew) "Add Loan" else "Save")
                }
            }
        }
    }
}
