// Income section: salary and other income entries, kept completely separate from Spends and Borrows/Lends.
package com.jlees.mibudget.ui.income

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.data.db.IncomeCategory
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.IncomeFrequency
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.displayName
import com.jlees.mibudget.domain.IncomeMath
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.common.BarButton
import com.jlees.mibudget.ui.common.BoneRows
import com.jlees.mibudget.ui.common.ChipChoice
import com.jlees.mibudget.ui.common.EmptyLine
import com.jlees.mibudget.ui.common.FormGroup
import com.jlees.mibudget.ui.common.FormHero
import com.jlees.mibudget.ui.common.FormRow
import com.jlees.mibudget.ui.common.LabeledField
import com.jlees.mibudget.ui.common.LocalSettings
import com.jlees.mibudget.ui.common.LocalSheetQuery
import com.jlees.mibudget.ui.common.MiBottomPanel
import com.jlees.mibudget.ui.common.MiChip
import com.jlees.mibudget.ui.common.MiListRow
import com.jlees.mibudget.ui.common.MiScaffold
import com.jlees.mibudget.ui.common.PanelTitle
import com.jlees.mibudget.ui.common.PillSpec
import com.jlees.mibudget.ui.common.SheetFabs
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.components.AmountField
import com.jlees.mibudget.ui.components.DateField
import com.jlees.mibudget.ui.components.PaymentMethodField
import com.jlees.mibudget.ui.components.dayLabel
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy")

internal fun incomeCategoryIcon(cat: IncomeCategory): ImageVector = when (cat) {
    IncomeCategory.SALARY -> Sym.Work
    IncomeCategory.FREELANCE -> Sym.Computer
    IncomeCategory.BUSINESS -> Sym.Storefront
    IncomeCategory.BONUS -> Sym.Star
    IncomeCategory.INVESTMENT -> Sym.TrendingUp
    IncomeCategory.RENTAL -> Sym.Home
    IncomeCategory.GIFT -> Sym.CardGiftcard
    IncomeCategory.OTHER -> Sym.AccountBalanceWallet
}

@Composable
fun IncomeScreen(
    onBack: (() -> Unit)? = null,
    vm: IncomeViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val hidden = LocalSettings.current.hideAmounts
    val hostedQuery = LocalSheetQuery.current
    var ownQuery by rememberSaveable { mutableStateOf("") }
    val q = (hostedQuery ?: ownQuery).trim()
    var editing by remember { mutableStateOf<Pair<IncomeEntity, Boolean>?>(null) }

    val csvExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportCsv(uri)
    }

    val shown = remember(state.items, q) {
        if (q.isEmpty()) state.items else IncomeMath.filter(state.items, month = null, category = null, query = q)
    }

    MiScaffold(
        title = "Income",
        onBack = onBack,
        actions = {
            if (state.items.isNotEmpty()) {
                IconButton(onClick = { csvExporter.launch(vm.exportFileName()) }) {
                    Icon(Sym.UploadFile, "Export Income CSV")
                }
            }
        },
        pill = PillSpec("Search Income", onTap = {}, query = ownQuery, onQuery = { ownQuery = it }),
        fabs = SheetFabs(
            BarButton(Sym.Add, "Add Income") {
                editing = IncomeEntity(
                    title = "",
                    amountCents = 0L,
                    date = LocalDate.now(),
                    category = IncomeCategory.SALARY,
                    frequency = IncomeFrequency.MONTHLY,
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

            // Month navigator + All Time switch
            item(key = "period-nav") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { vm.stepMonth(-1) }) { Icon(Sym.KeyboardArrowLeft, "Previous month") }
                    Text(
                        if (state.allTime) "All Time" else state.month.format(monthFmt),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    IconButton(onClick = { vm.stepMonth(1) }) { Icon(Sym.KeyboardArrowRight, "Next month") }
                    MiChip("All Time", state.allTime) { vm.toggleAllTime(!state.allTime) }
                }
            }

            // Isolated Income hero card (never mixed into Spends or Borrows/Lends)
            item(key = "hero") {
                val sum = state.summary
                val displayTotal = if (state.allTime) sum.allTimeTotalCents else sum.monthTotalCents
                val subtitle = buildList {
                    if (sum.recurringMonthlyEstimateCents > 0L) add("≈ ${Money.display(sum.recurringMonthlyEstimateCents, hidden)}/mo recurring")
                    if (!state.allTime && sum.yearTotalCents > 0L) add("${Money.display(sum.yearTotalCents, hidden)} in ${state.month.year}")
                    add(com.jlees.mibudget.domain.plural(sum.count, "entry", "entries"))
                }.joinToString(" · ")
                FormHero(
                    Sym.AccountBalanceWallet,
                    if (state.allTime) "Total Income" else "${state.month.format(monthFmt)} Income",
                    Money.display(displayTotal, hidden),
                    subtitle,
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }

            // Category filter chips
            item(key = "cats") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MiChip("All", state.selectedCategory == null) { vm.selectCategory(null) }
                    IncomeCategory.entries.forEach { cat ->
                        val catSum = state.summary.byCategory.firstOrNull { it.first == cat }?.second
                        val label = if (catSum != null && catSum > 0L) "${cat.label} · ${Money.displayCompact(catSum, hidden)}" else cat.label
                        MiChip(label, state.selectedCategory == cat) {
                            vm.selectCategory(if (state.selectedCategory == cat) null else cat)
                        }
                    }
                }
            }

            if (shown.isEmpty()) {
                item(key = "empty") {
                    EmptyLine(
                        Sym.AccountBalanceWallet,
                        if (q.isNotEmpty() || state.selectedCategory != null) "No Matching Income" else "No Income Logged Yet",
                        action = if (q.isEmpty() && state.selectedCategory == null) {
                            {
                                Button(onClick = {
                                    editing = IncomeEntity(
                                        title = "Monthly Salary",
                                        amountCents = 0L,
                                        date = LocalDate.now(),
                                        category = IncomeCategory.SALARY,
                                        frequency = IncomeFrequency.MONTHLY,
                                    ) to true
                                }) { Text("Add Salary / Income") }
                            }
                        } else null,
                    )
                }
            } else {
                items(shown, key = { it.id }) { item ->
                    IncomeRow(item, hidden = hidden, onClick = { editing = item to false })
                }
            }
        }
    }

    editing?.let { (initial, isNew) ->
        IncomeEditSheet(
            initial = initial,
            isNew = isNew,
            recentTitles = state.allTitles,
            methods = state.paymentMethods,
            onCreateMethod = vm::createPaymentMethod,
            importIcon = vm::importPaymentIcon,
            onSave = { vm.save(it); editing = null },
            onDelete = if (isNew) null else ({ vm.delete(initial); editing = null }),
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun IncomeRow(item: IncomeEntity, hidden: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    MiListRow(
        title = item.title,
        lead = buildAnnotatedString {
            withStyle(SpanStyle(color = cs.primary, fontWeight = FontWeight.Bold)) {
                append("+${Money.display(item.amountCents, hidden)}")
            }
        },
        details = AnnotatedString(
            listOfNotNull(
                item.category.label,
                item.frequency.takeIf { it != IncomeFrequency.ONE_TIME }?.label,
                item.paymentMethod.takeIf { it.isNotBlank() },
                dayLabel(item.date),
            ).joinToString(" · "),
        ),
        leading = {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(incomeCategoryIcon(item.category), null, Modifier.size(22.dp), tint = cs.onPrimaryContainer)
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun IncomeEditSheet(
    initial: IncomeEntity,
    isNew: Boolean,
    recentTitles: List<String>,
    methods: List<PaymentMethodEntity>,
    onCreateMethod: suspend (PaymentMethodEntity) -> Unit,
    importIcon: suspend (android.net.Uri) -> String,
    onSave: (IncomeEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(initial.title) }
    var amountText by rememberSaveable { mutableStateOf(if (initial.amountCents > 0L) Money.toInput(initial.amountCents) else "") }
    var category by rememberSaveable { mutableStateOf(initial.category) }
    var frequency by rememberSaveable { mutableStateOf(initial.frequency) }
    var date by rememberSaveable { mutableStateOf(initial.date) }
    var methodId by rememberSaveable { mutableStateOf(initial.paymentMethodId) }
    var legacyMethod by rememberSaveable { mutableStateOf(initial.paymentMethod) }
    var note by rememberSaveable { mutableStateOf(initial.note) }

    val parsedCents = Money.parse(amountText)
    val canSave = parsedCents != null && parsedCents > 0L

    MiBottomPanel(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelTitle(if (isNew) "Add Income" else "Edit Income")

            FormGroup {
                FormRow(incomeCategoryIcon(category), "Income Type") {
                    ChipChoice(
                        IncomeCategory.entries.map { it to it.label },
                        category,
                        onPick = { picked: IncomeCategory ->
                        category = picked
                        if (isNew && title.isBlank()) {
                            title = if (picked == IncomeCategory.SALARY) "Monthly Salary" else picked.label
                        }
                        if (isNew && picked == IncomeCategory.SALARY && frequency == IncomeFrequency.ONE_TIME) {
                            frequency = IncomeFrequency.MONTHLY
                        }
                        },
                    )
                }
                LabeledField(
                    label = "Source / Title",
                    value = title,
                    onChange = { title = it },
                    placeholder = "Monthly Salary, Client Name, Bonus…",
                    icon = Sym.Work,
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

            if (isNew && recentTitles.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    recentTitles.take(6).forEach { suggestion ->
                        MiChip(suggestion, title.equals(suggestion, ignoreCase = true)) { title = suggestion }
                    }
                }
            }

            FormGroup {
                FormRow(Sym.Autorenew, "Frequency") {
                    ChipChoice(
                        IncomeFrequency.entries.map { it to it.label },
                        frequency,
                        onPick = { frequency = it },
                    )
                }
                DateField("Received on", date, { it?.let { date = it } }, Modifier.fillMaxWidth())
                PaymentMethodField(
                    methods = methods,
                    selectedId = methodId,
                    legacyName = legacyMethod,
                    onSelect = { id -> methodId = id; if (id == null) legacyMethod = "" },
                    onCreate = onCreateMethod,
                    importIcon = importIcon,
                    modifier = Modifier.fillMaxWidth(),
                )
                LabeledField(
                    label = "Note",
                    value = note,
                    onChange = { note = it },
                    placeholder = "Pay period, tax deducted, details…",
                    icon = Sym.Notes,
                    singleLine = false,
                )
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
                        val methodName = methodId?.let { id -> methods.firstOrNull { it.id == id }?.displayName } ?: legacyMethod.trim()
                        onSave(
                            initial.copy(
                                title = title.trim().ifEmpty { category.label },
                                amountCents = cents,
                                date = date,
                                category = category,
                                frequency = frequency,
                                paymentMethodId = methodId,
                                paymentMethod = methodName,
                                note = note.trim(),
                            ),
                        )
                    },
                ) { Text(if (isNew) "Add" else "Save") }
            }
        }
    }
}
