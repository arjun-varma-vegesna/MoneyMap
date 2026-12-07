// From a Statement: the file picked in the + menu, read on the phone, then a checklist of its purchases (all ticked but
// the ones you already have) and "Add N Purchases". A CSV or Excel file's columns are shown to check first (remembered
// for that bank's next file); a locked PDF asks for its password (Android 15+); a PDF or picture can be read again by
// Gemini Nano (Advanced Rescan). Money in is offered only as a refund of a purchase it matches.
package com.jlees.mibudget.ui.statements

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.statements.Candidate
import com.jlees.mibudget.statements.CsvLayout
import com.jlees.mibudget.statements.StatementMerchant
import com.jlees.mibudget.statements.StatementRead
import com.jlees.mibudget.statements.StatementReview
import com.jlees.mibudget.statements.StatementRow
import com.jlees.mibudget.statements.StatementTables
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.navigation.StatementRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ImportState {
    data object Reading : ImportState
    /** [preview]: the header and first rows only (the whole file is read again once the columns are confirmed). */
    data class Columns(val preview: List<List<String>>, val layout: CsvLayout) : ImportState
    /** Adding the ticked rows (the button doesn't add them twice). */
    data object Adding : ImportState
    data class Password(val wrong: Boolean) : ImportState
    data class Review(val items: List<Candidate>, val printedDebits: Long?, val pages: Boolean, val byAi: Boolean) : ImportState
    data class Problem(val message: String) : ImportState
}

class StatementImportViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val route = handle.toRoute<StatementRoute>()
    private val uri = Uri.parse(route.uri)
    val name = route.name
    val state = MutableStateFlow<ImportState>(ImportState.Reading)
    val nanoReady = MutableStateFlow(false)
    /** "Reading page 3 of 12", while a PDF is read (Gemini Nano can take seconds a page). */
    val progress = MutableStateFlow<String?>(null)
    private var password: String? = null
    private var readJob: kotlinx.coroutines.Job? = null

    init { read(); viewModelScope.launch { nanoReady.value = c.nanoScanner.readyAsScanner(c.settings) } }

    fun read(useAi: Boolean? = null) {
        readJob?.cancel()
        state.value = ImportState.Reading
        readJob = viewModelScope.launch {
            try {
                val r = c.statements.read(uri, name, password, useAi ?: c.nanoScanner.readyAsScanner(c.settings)) { page, of -> if (of > 1) progress.value = "Reading page $page of $of" }
                progress.value = null
                state.value = when (r) {
                    is StatementRead.Problem -> ImportState.Problem(r.message)
                    is StatementRead.NeedsPassword -> ImportState.Password(r.wrong)
                    is StatementRead.Rows -> review(r.rows, r.printedDebits, r.pages, r.byAi)
                    is StatementRead.Table -> when {
                        r.layout == null -> ImportState.Problem("Couldn't find the date and amount columns in that file.")
                        r.remembered -> review(StatementTables.rows(r.table, r.layout), null, pages = false, byAi = false)
                        else -> ImportState.Columns(r.table.take(r.layout.header.coerceAtLeast(0) + 1 + 5), r.layout)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                progress.value = null
                state.value = ImportState.Problem("Couldn't read that statement.")
            }
        }
    }

    fun unlock(p: String) { password = p; read() }

    /** The columns as checked: remembered for this bank, then the whole file's rows. */
    fun useColumns(preview: List<List<String>>, layout: CsvLayout) {
        readJob?.cancel()
        state.value = ImportState.Reading
        readJob = viewModelScope.launch {
            try {
                c.statements.remember(preview, layout)
                state.value = when (val r = c.statements.read(uri, name, password, useAi = false)) {
                    is StatementRead.Table -> review(StatementTables.rows(r.table, layout), null, pages = false, byAi = false)
                    is StatementRead.Problem -> ImportState.Problem(r.message)
                    else -> ImportState.Problem("Couldn't read that file again.")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                state.value = ImportState.Problem("Couldn't read that file again.")
            }
        }
    }

    private suspend fun review(rows: List<StatementRow>, printed: Long?, pages: Boolean, byAi: Boolean): ImportState {
        if (rows.isEmpty()) return ImportState.Problem("No transactions found in that file.")
        return ImportState.Review(StatementReview.candidates(rows, c.repository.purchases.first()), printed, pages, byAi)
    }

    fun toggle(i: Int) = update(i) { it.copy(checked = !it.checked) }
    fun edit(i: Int, merchant: String, cents: Long) = update(i) { it.copy(merchant = merchant, row = it.row.copy(amountCents = cents), checked = true) }
    private fun update(i: Int, f: (Candidate) -> Candidate) = state.update { s ->
        if (s is ImportState.Review) s.copy(items = s.items.mapIndexed { j, c -> if (j == i) f(c) else c }) else s
    }

    /**
     * Adds the ticked purchases (and applies the ticked refunds) at once, with Undo, and goes back. A second tap does
     * nothing. The saves run in the app's scope, so leaving mid-way can't cancel them half done (a failure is a notice).
     */
    fun addAll(onDone: () -> Unit) {
        val s = state.value as? ImportState.Review ?: return
        state.value = ImportState.Adding
        val picked = s.items.filter { it.checked }
        onDone()
        c.appScope.launch(c.failures) {
            val added = ArrayList<PurchaseEntity>()
            val refunds = StatementReview.refunds(picked)
            val toAdd = picked.filter { it.refundOf == null }.map { item ->
                val brand = try { c.brands.match(item.merchant) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { null }
                PurchaseEntity(
                    merchant = item.merchant, amountCents = item.row.amountCents, date = item.row.date,
                    categoryId = brand?.let { c.repository.categoryForBrand(it) }, source = PurchaseSource.STATEMENT,
                )
            }
            val appliedRefunds = LinkedHashMap<String, Pair<Long, java.time.LocalDate?>>()
            c.repository.runInTransaction {
                refunds.forEach { (p, refunded) ->
                    val latest = c.repository.activePurchase(p.id) ?: return@forEach
                    appliedRefunds[latest.id] = latest.refundedCents to latest.refundedOn
                    c.repository.refundPurchase(latest, refunded)
                }
                toAdd.forEach { p ->
                    c.repository.savePurchase(p)
                    added += p
                }
            }
            val n = added.size
            val rCount = appliedRefunds.size
            val msg = when {
                n > 0 && rCount > 0 -> "Added ${com.jlees.mibudget.domain.plural(n, "purchase")} and ${com.jlees.mibudget.domain.plural(rCount, "refund")}"
                n > 0 -> "Added ${com.jlees.mibudget.domain.plural(n, "purchase")}"
                else -> "Applied ${com.jlees.mibudget.domain.plural(rCount, "refund")}"
            }
            com.jlees.mibudget.ui.common.Notices.undo(msg) {
                c.appScope.launch(c.failures) {
                    c.repository.runInTransaction {
                        added.forEach { c.repository.removePurchase(it.id) }
                        appliedRefunds.forEach { (id, prev) ->
                            val latest = c.repository.activePurchase(id) ?: return@forEach
                            val restored = if (prev.first == 0L) latest.copy(refundedCents = 0L, refundedOn = null)
                                else com.jlees.mibudget.domain.Refunds.apply(latest, prev.first, prev.second ?: java.time.LocalDate.now())
                            c.repository.savePurchase(restored)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatementImportScreen(onBack: () -> Unit, vm: StatementImportViewModel = viewModel(factory = AppViewModels.Factory)) {
    val state by vm.state.collectAsStateWithLifecycle()
    val nanoReady by vm.nanoReady.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Int?>(null) }
    val cs = MaterialTheme.colorScheme
    val review = state as? ImportState.Review
    val count = review?.items?.count { it.checked } ?: 0
    com.jlees.mibudget.ui.common.MiScaffold(
        title = "From a Statement",
        onBack = onBack,
        actions = {
            // Advanced Rescan: Gemini Nano reads the PDF or picture again, as for receipts
            if (review != null && review.pages && nanoReady && !review.byAi) IconButton(onClick = { vm.read(useAi = true) }) { Icon(Sym.AutoAwesome, "Advanced Rescan") }
        },
        bottomBar = {
            if (review != null) Button(
                onClick = { vm.addAll(onBack) }, enabled = count > 0,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 52.dp),
            ) {
                val refunds = review.items.count { it.checked && it.refundOf != null }
                Text(when {
                    count == refunds -> "Apply ${com.jlees.mibudget.domain.plural(refunds, "Refund")}"
                    else -> "Add ${com.jlees.mibudget.domain.plural(count - refunds, "Purchase")}"
                }, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        },
    ) { padding ->
        when (val s = state) {
            ImportState.Reading, ImportState.Adding -> Column(Modifier.padding(padding)) {
                progress?.let { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = cs.onSurfaceVariant, fontSize = 13.sp) }
                com.jlees.mibudget.ui.common.BoneRows(6)
            }
            is ImportState.Problem -> Column(Modifier.padding(padding)) { com.jlees.mibudget.ui.common.EmptyLine(Sym.UploadFile, s.message) }
            is ImportState.Password -> PasswordStep(s.wrong, Modifier.padding(padding), vm::unlock)
            is ImportState.Columns -> ColumnsStep(s.preview, s.layout, Modifier.padding(padding)) { vm.useColumns(s.preview, it) }
            is ImportState.Review -> LazyColumn(
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    Text("${vm.name ?: "Statement"} · ${s.items.size} found", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        color = cs.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // the statement's own total of money out, where it prints one, against what was found
                val found = s.items.filter { it.refundOf == null }.sumOf { it.row.amountCents }
                if (s.printedDebits != null && s.printedDebits != found) item {
                    com.jlees.mibudget.ui.common.FormBanner(Sym.Warning, "Check for Missed Rows",
                        "The statement's total spent is ${Money.format(s.printedDebits)}; the rows found add up to ${Money.format(found)}.",
                        Modifier.padding(horizontal = 20.dp, vertical = 6.dp), warning = true)
                }
                if (s.items.isEmpty()) item { com.jlees.mibudget.ui.common.EmptyLine(Sym.UploadFile, "No Purchases in This Statement") }
                itemsIndexed(s.items, key = { i, it -> "$i-${it.row.date}-${it.row.amountCents}" }) { i, item ->
                    CandidateRow(item, onToggle = { vm.toggle(i) }, onEdit = { editing = i })
                }
            }
        }
    }
    val i = editing
    val item = i?.let { review?.items?.getOrNull(it) }
    if (i != null && item != null) EditDialog(item, onDismiss = { editing = null }) { merchant, cents -> vm.edit(i, merchant, cents); editing = null }
}

/** A row: its tick, the merchant, the amount and day, and why it's unticked or what it does. */
@Composable
private fun CandidateRow(c: Candidate, onToggle: () -> Unit, onEdit: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.jlees.mibudget.ui.common.MiListRow(
        title = c.refundOf?.let { "Refund · ${it.merchant}" } ?: c.merchant,
        lead = buildAnnotatedString { withStyle(SpanStyle(color = cs.primary)) { append((if (c.row.out) "" else "+") + Money.format(c.row.amountCents)) } },
        details = AnnotatedString(listOfNotNull(
            com.jlees.mibudget.ui.components.dayLabel(c.row.date),
            if (c.duplicate) "Already added" else null,
            if (c.row.byAi) "Read by Gemini Nano" else null,
        ).joinToString(" · ")),
        leading = {
            IconButton(onClick = onToggle) {
                Icon(if (c.checked) Sym.CheckBox else Sym.CheckBoxOutlineBlank, if (c.checked) "Ticked" else "Not ticked", tint = if (c.checked) cs.primary else cs.onSurfaceVariant)
            }
        },
        onClick = onEdit,
        dim = !c.checked,
    )
}

/** Tap a row: fix its merchant or amount before adding (ticking it). */
@Composable
private fun EditDialog(c: Candidate, onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    var merchant by rememberSaveable { mutableStateOf(c.merchant) }
    var amount by rememberSaveable { mutableStateOf(Money.toInput(c.row.amountCents)) }
    com.jlees.mibudget.ui.common.ModalFrame(onDismiss) {
        com.jlees.mibudget.ui.common.DialogCard("Edit Purchase", actions = {
            com.jlees.mibudget.ui.common.DialogAction("Cancel", onClick = onDismiss)
            com.jlees.mibudget.ui.common.DialogAction("Save") { Money.parse(amount)?.takeIf { it > 0 }?.let { onSave(merchant.trim().ifBlank { c.merchant }, it) } }
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(c.row.description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                com.jlees.mibudget.ui.common.LabeledField(label = "Merchant", value = merchant, onChange = { merchant = it }, placeholder = "Who you paid", modifier = Modifier.fillMaxWidth())
                com.jlees.mibudget.ui.components.AmountField(amount, { amount = it }, Modifier.fillMaxWidth())
            }
        }
    }
}

/** A locked PDF (Android 15+): its password, which isn't kept. */
@Composable
private fun PasswordStep(wrong: Boolean, modifier: Modifier, onUnlock: (String) -> Unit) {
    var p by rememberSaveable { mutableStateOf("") }
    Column(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Sym.Lock, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Text("This statement has a password", Modifier.padding(start = 10.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(if (wrong) "That password didn't open it. Try again." else "Banks often use your date of birth or customer ID. It's only used to open the file.",
            color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        com.jlees.mibudget.ui.common.LabeledField(label = "Password", value = p, onChange = { p = it }, placeholder = "Statement password", modifier = Modifier.fillMaxWidth(), password = true)
        Button(onClick = { onUnlock(p) }, enabled = p.isNotEmpty()) { Text("Open") }
    }
}

/** A CSV or Excel file's columns as guessed, over its first rows, to check or change before reading it. */
@Composable
private fun ColumnsStep(table: List<List<String>>, guess: CsvLayout, modifier: Modifier, onUse: (CsvLayout) -> Unit) {
    var layout by remember { mutableStateOf(guess) }
    val heads = table.getOrNull(layout.header)?.takeIf { layout.header >= 0 } ?: List(table.maxOfOrNull { it.size } ?: 0) { "Column ${it + 1}" }
    val sample = table.drop((layout.header + 1).coerceAtLeast(0)).take(4)
    fun label(i: Int?) = i?.let { heads.getOrNull(it)?.ifBlank { null } ?: "Column ${it + 1}" } ?: "None"
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Check which column is which. mi. Budget remembers it for this bank's next file.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp) }
        item { ColumnPick("Date", label(layout.date), heads.indices.toList(), ::label) { layout = layout.copy(date = it!!) } }
        item { ColumnPick("Description", label(layout.description), heads.indices.toList(), ::label) { layout = layout.copy(description = it!!) } }
        item {
            // the guess can be the wrong kind: one signed amount column, or money out and money in in columns of their own
            com.jlees.mibudget.ui.common.ConnectedChoice(listOf(false to "One Amount Column", true to "Money Out and In"), layout.debit != null, Modifier.fillMaxWidth()) { split ->
                val spare = heads.indices.firstOrNull { it != layout.date && it != layout.description } ?: 0
                layout = if (split) layout.copy(debit = layout.amount ?: layout.debit ?: spare, amount = null, direction = null)
                else layout.copy(amount = layout.debit ?: layout.amount ?: spare, debit = null, credit = null)
            }
        }
        if (layout.debit != null) {
            item { ColumnPick("Money Out", label(layout.debit), heads.indices.toList(), ::label) { layout = layout.copy(debit = it) } }
            item { ColumnPick("Money In", label(layout.credit), listOf<Int?>(null) + heads.indices, ::label) { layout = layout.copy(credit = it) } }
        } else {
            item { ColumnPick("Amount", label(layout.amount), heads.indices.toList(), ::label) { layout = layout.copy(amount = it) } }
            // a "Dr"/"Cr" column says which way each amount went; without one, the amount's sign does
            item { ColumnPick("Money In or Out", label(layout.direction), listOf<Int?>(null) + heads.indices, ::label) { layout = layout.copy(direction = it) } }
            if (layout.direction == null) item {
                Text("Money out is shown as", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                com.jlees.mibudget.ui.common.ConnectedChoice(listOf(true to "Negative (−12.40)", false to "Positive (12.40)"), layout.negativeIsOut, Modifier.fillMaxWidth().padding(top = 6.dp)) { layout = layout.copy(negativeIsOut = it) }
            }
        }
        item {
            val preview = StatementTables.rows(listOf(table.getOrNull(layout.header) ?: emptyList<String>()) + sample, layout.copy(header = 0))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                Text("First rows", color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (preview.isEmpty()) Text("These columns don't read as transactions yet.", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                preview.forEach { r -> Text("${com.jlees.mibudget.ui.components.dayLabel(r.date)} · ${StatementMerchant.clean(r.description)} · ${(if (r.out) "" else "+") + Money.format(r.amountCents)}", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        item { Button(onClick = { onUse(layout) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Use These Columns") } }
    }
}

@Composable
private fun ColumnPick(role: String, current: String, options: List<Int?>, label: (Int?) -> String, onPick: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // read out as one drop-down ("Date column: Date"), not two loose texts
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = androidx.compose.ui.semantics.Role.DropdownList, onClickLabel = "Choose the $role column") { open = true }
            .semantics(mergeDescendants = true) { contentDescription = "$role column: $current" }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(role, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        // the column's name takes what's left, ending in "…" (the role's own word never wraps)
        Text(current, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp))
        Icon(Sym.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        DropdownMenu(open, { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(label(o)) }, onClick = { onPick(o); open = false }) }
        }
    }
}
