package com.jlees.mibudget.ui.purchases

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBars

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput

import com.jlees.mibudget.ui.common.Sym

import androidx.compose.foundation.layout.Box
import com.jlees.mibudget.ui.common.MiPill
import com.jlees.mibudget.ui.common.MainBar
import com.jlees.mibudget.ui.common.nearlyEquals
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.ui.graphics.graphicsLayer
import com.jlees.mibudget.data.db.fullyRefunded

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.domain.DatePreset
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.components.CategoryPickerSheet
import com.jlees.mibudget.data.db.displayName
import java.time.LocalDate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
fun PurchasesScreen(
    onBack: (() -> Unit)?,
    onAdd: (categoryId: String?) -> Unit,
    onOpen: (String) -> Unit,
    onScan: () -> Unit,
    onOpenSubscription: (String) -> Unit,
    /** Reopen the unfinished new purchase (null = nothing to resume). */
    onResume: (() -> Unit)? = null,
    /** The + menu's From Messages and From a Statement (the start screen's; a scoped list leaves them out). */
    onMessages: (() -> Unit)? = null,
    onStatement: (() -> Unit)? = null,
    /** The main bar's pages (null on a filtered list, which has no main bar). */
    sheets: com.jlees.mibudget.ui.common.BarSheets? = null,
    /** A shortcut card's place: a Library page, or the Calendar. */
    onLibrary: (com.jlees.mibudget.ui.navigation.LibraryPage) -> Unit = {},
    onBudgets: () -> Unit = {},
    onPaymentMethods: () -> Unit = {},
    onCheckSplit: () -> Unit = {},
    onCurrency: () -> Unit = {},
    onTipCalculator: () -> Unit = {},
    onCalculator: () -> Unit = {},
    onAiAdvisor: (String?) -> Unit = {},
    onEmailTransactions: () -> Unit = {},
    vm: PurchasesViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val f = state.filter
    var showFilters by rememberSaveable { mutableStateOf(false) }
    // Long-pressing the Pill turns it into a search field
    var searching by rememberSaveable { mutableStateOf(query.isNotBlank()) }
    var showBulkCategory by rememberSaveable { mutableStateOf(false) }
    val actionPills = com.jlees.mibudget.ui.common.LocalActionPills.current
    var showCategoryFilter by rememberSaveable { mutableStateOf(false) }
    val inSelection = selection.isNotEmpty()
    // Back closes the top layer first: the selection, then searching.
    androidx.activity.compose.BackHandler(enabled = inSelection) { vm.clearSelection() }
    androidx.activity.compose.BackHandler(enabled = !inSelection && searching) { searching = false; vm.setQuery("") }
    val haptics = com.jlees.mibudget.ui.common.LocalHaptics.current
    val settings = com.jlees.mibudget.ui.common.LocalSettings.current
    val exportCsvLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) vm.exportFilteredCsv(uri) }
    // a search left alone for a moment goes into Recent Searches (when that's on)
    androidx.compose.runtime.LaunchedEffect(query, searching) {
        if (searching && query.isNotBlank()) { kotlinx.coroutines.delay(1500); vm.rememberSearch(query) }
    }

    val title = when {
        f.categoryIds.size == 1 && vm.isScoped -> state.tree.byId[f.categoryIds.first()]?.name ?: "Purchases"
        f.uncategorizedOnly && vm.isScoped -> "Uncategorized"
        f.paymentMethodIds.size == 1 && vm.isScoped ->
            state.paymentMethods.firstOrNull { it.id == f.paymentMethodIds.first() }?.displayName ?: "Purchases"
        else -> "Purchases"
    }
    var noMore by remember { mutableStateOf(0) } // bumps when a month swipe has nowhere to go (the Pill shakes)
    val pill = com.jlees.mibudget.ui.common.PillSpec(
        text = if (searching) "Search Purchases" else "Add a Purchase",
        onTap = { onAdd(f.categoryIds.singleOrNull()) },
        leading = onResume?.let { com.jlees.mibudget.ui.common.PillAction(Sym.History, "Resume", onClick = it) },
        trailing = if (searching) listOf(com.jlees.mibudget.ui.common.PillAction(Sym.Close, "Stop Searching") { searching = false; vm.setQuery("") })
        else listOf(com.jlees.mibudget.ui.common.PillAction(Sym.PhotoCamera, "Scan a Receipt", accent = true, onClick = onScan)),
        onLongPress = if (settings.longPressSearch) { { searching = true } } else null,
        query = if (searching) query else null,
        onQuery = if (searching) vm::setQuery else null,
        suggestions = if (settings.recentSearches) settings.searchHistory else emptyList(),
        onForgetSuggestion = vm::forgetSearch,
    )

    // new payment texts are counted each time the start screen comes back (rules only: quick, nothing kept)
    val foundTexts by vm.foundTexts.collectAsStateWithLifecycle()
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { vm.refreshFoundTexts() }

    val list: @Composable (PaddingValues, @Composable () -> Unit) -> Unit = { padding, header ->
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        // the purchases come a chunk at a time, as the browser's History (a month, or a long search, can hold hundreds)
        val total = state.groups.sumOf { it.items.size }
        val count = com.jlees.mibudget.ui.common.rememberChunkedCount(listState, total, reset = f to query)
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + com.jlees.mibudget.ui.common.PillSpace),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header") { Box(Modifier.monthSwipe(settings.swipeMonths && !vm.isScoped, { dir -> if (!vm.stepMonth(-dir)) noMore++ }, { haptics?.tick() })) { header() } }
            // until the month's purchases are in: the page's skeleton (the total, the chart, the rows), not a "$0.00"
            if (state.loading) { item(key = "skeleton") { if (vm.isScoped) com.jlees.mibudget.ui.common.BoneRows() else com.jlees.mibudget.ui.common.HomeSkeleton() }; return@LazyColumn }
            item(key = "chart", contentType = "chart") { Box(Modifier.monthSwipe(settings.swipeMonths && !vm.isScoped, { dir -> if (!vm.stepMonth(-dir)) noMore++ }, { haptics?.tick() })) {
                HeroChart(
                    state = state,
                    onType = vm::setChartType,
                    onSlice = vm::drillInto,
                    onDrillUp = vm::drillUp,
                )
            } }
            item(key = "chips") {
                QuickFilterRow(
                    state = state,
                    showDate = vm.isScoped,
                    onPreset = { p -> if (p == DatePreset.CUSTOM) showFilters = true else vm.updateFilter { it.copy(datePreset = p) } },
                    onPickCategory = { showCategoryFilter = true },
                    onClearCategory = { id -> vm.updateFilter { it.copy(categoryIds = it.categoryIds - id) } },
                    onClearUncategorized = { vm.updateFilter { it.copy(uncategorizedOnly = false) } },
                    onClearAll = { vm.clearFilters() },
                )
            }
            if (foundTexts > 0 && onMessages != null) item(key = "found-texts") {
                // as the nudge below: something to look at, with its button; it opens the same list as From Messages
                com.jlees.mibudget.ui.common.FormBanner(
                    com.jlees.mibudget.ui.common.Sym.Sms, "Found in Messages",
                    "${com.jlees.mibudget.domain.plural(foundTexts, "payment text")} to add as ${if (foundTexts == 1) "a purchase" else "purchases"}.",
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp), action = "Review", onAction = onMessages,
                )
            }
            if (state.settings.nudgeUncategorized && state.uncategorizedCount > 0 && !f.uncategorizedOnly) {
                item(key = "nudge") {
                    UncategorizedNudge(state.uncategorizedCount) {
                        vm.updateFilter { it.copy(uncategorizedOnly = true, categoryIds = emptySet(), datePreset = DatePreset.ALL) }
                    }
                }
            }
            val o = state.overview
            if (!vm.isScoped && o.trialsEndingSoon.isNotEmpty()) item(key = "trials") {
                // ended trials (now being charged) come first; the subscription's page has keep or cancel
                val today = java.time.LocalDate.now()
                val trials = com.jlees.mibudget.domain.Renewals.endedTrialsFirst(o.trialsEndingSoon, today)
                val ended = trials.filter { com.jlees.mibudget.domain.Renewals.trialEnded(it, today) }
                val soon = trials - ended.toSet()
                com.jlees.mibudget.ui.common.FormBanner(
                    Sym.HourglassBottom, if (ended.isNotEmpty()) "Free Trial Ended" else "Free Trial Ending Soon",
                    listOfNotNull(
                        ended.takeIf { it.isNotEmpty() }?.let { l -> "Now charging: " + l.joinToString { it.name } },
                        soon.takeIf { it.isNotEmpty() }?.let { l -> "Ending soon: " + l.joinToString { it.name } },
                    ).joinToString(" · "),
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp), action = "View", warning = true,
                    onAction = { onOpenSubscription(trials.first().id) }, // the trial the banner leads with
                )
            }
            if (!vm.isScoped && !searching) item(key = "shortcuts", contentType = "shortcuts") {
                Shortcuts(state, onOpenSubscription, onLibrary, onBudgets, onPaymentMethods, onAskAi = onAiAdvisor)
            }
            if (!state.loading && state.count == 0) {
                item(key = "empty") {
                    com.jlees.mibudget.ui.common.EmptyLine(
                        icon = Sym.ReceiptLong,
                        text = if (state.canClear || searching) "No Matches" else "No Purchases Yet",
                        action = if (state.canClear) {
                            { FilledTonalButton(onClick = { vm.clearFilters() }) { Text("Clear Filters") } }
                        } else null,
                    )
                }
            }
            var left = count
            state.groups.forEach { group ->
                if (left <= 0) return@forEach
                val rows = group.items.take(left)
                left -= rows.size
                if (group.date != LocalDate.MIN) {
                    stickyHeader(key = "h-${group.date}", contentType = "day-header") {
                        // the header covers rows scrolling under it, so it takes the page's colour: a sheet's when scoped
                        DayHeader(group.date, group.total, if (vm.isScoped) MaterialTheme.colorScheme.surfaceContainerLow else with(com.jlees.mibudget.ui.theme.LocalUi.current) { MaterialTheme.colorScheme.homeBackground })
                    }
                }
                items(rows, key = { it.id }, contentType = { "purchase" }) { p ->
                    SwipeRow(
                        // swipe right: refund it (not money that came in, nor one already refunded); left: delete
                        canRefund = p.amountCents > 0 && !p.fullyRefunded && !inSelection,
                        enabled = !inSelection,
                        // at once, with Undo (a deleted one waits in Recently Deleted too): nothing Undo can bring
                        // back asks first
                        onRefund = { vm.refundOne(p) },
                        onDelete = { vm.deleteOne(p) },
                        tick = { haptics?.tick() },
                        modifier = Modifier.animateItem(fadeInSpec = null).padding(bottom = com.jlees.mibudget.ui.common.listGap()),
                    ) {
                        PurchaseListItem(
                            p = p,
                            category = p.categoryId?.let { state.tree.byId[it] },
                            method = p.paymentMethodId?.let { state.methodsById[it] },
                            selected = p.id in selection,
                            onClick = { if (inSelection) vm.toggleSelect(p.id) else onOpen(p.id) },
                            onLongClick = { haptics?.longPress(); vm.toggleSelect(p.id) },
                            gap = false,
                        )
                    }
                }
            }
        }
    }

    val selectionBar: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = vm::clearSelection) { Icon(Sym.Close, "Clear Selection") }
            Text("${selection.size} Selected", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { showBulkCategory = true }) { Icon(Sym.DriveFileMove, "Set Category") }
            IconButton(onClick = {
                // at once, with Undo; they wait in Recently Deleted too
                vm.deleteSelected(state.groups.flatMap { it.items })
            }) { Icon(Sym.Delete, "Delete") }
        }
    }
    val filterButton: @Composable () -> Unit = {
        IconButton(onClick = { showFilters = true }) {
            BadgedBox(badge = { if (f.activeCount > 0) Badge { Text("${f.activeCount}") } }) {
                Icon(Sym.Tune, "Filters")
            }
        }
    }

    if (vm.isScoped) {
        com.jlees.mibudget.ui.common.MiScaffold(
            title = title, onBack = onBack,
            actions = { filterButton() },
            pill = if (inSelection) null else pill,
        ) { padding -> list(padding) { if (inSelection) selectionBar() } }
    } else androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = with(com.jlees.mibudget.ui.theme.LocalUi.current) { MaterialTheme.colorScheme.homeBackground }) { Box(Modifier.fillMaxSize()) {
        // the list stays below the status bar (rows never scroll up behind it); at the bottom it scrolls on behind the
        // see-through navigation bar, the last row ending clear above the main bar
        Box(Modifier.fillMaxSize().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars.union(androidx.compose.foundation.layout.WindowInsets.displayCutout).only(androidx.compose.foundation.layout.WindowInsetsSides.Top)).clipToBounds()) {
            list(PaddingValues(bottom = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
                if (inSelection) selectionBar()
                else HomeHeader(
                    title = com.jlees.mibudget.domain.MonthNav.title(f, state.today),
                    preset = f.datePreset,
                    onPreset = { p -> if (p == DatePreset.CUSTOM) showFilters = true else vm.updateFilter { it.copy(datePreset = p, customRange = null) } },
                    hideAmounts = settings.hideAmounts,
                    onToggleHideAmounts = vm::toggleHideAmounts,
                )
            }
        }
        val reduced = com.jlees.mibudget.ui.common.LocalReducedMotion.current
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        val shake = com.jlees.mibudget.ui.common.shakeOffsetState(noMore)
        var menuOpen by remember { mutableStateOf(false) }
        var menuAnchor by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
        val latestMenuAnchor = remember { object { var rect: androidx.compose.ui.geometry.Rect? = null } }
        var addOpen by remember { mutableStateOf(false) }
        var addAnchor by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
        val latestAddAnchor = remember { object { var rect: androidx.compose.ui.geometry.Rect? = null } }
        val bar = sheets
        val pillPivot = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
        if (!inSelection && bar != null) Box(Modifier.fillMaxSize().graphicsLayer { translationX = shake.value * density }) {
            // holding the main bar's Pill searches: it widens into a search Pill in place at the bottom (Back or ✕ turns it back)
            androidx.compose.animation.AnimatedVisibility(
                searching, Modifier.fillMaxSize(),
                enter = if (reduced) androidx.compose.animation.EnterTransition.None
                else androidx.compose.animation.scaleIn(com.jlees.mibudget.ui.common.Motion.noBounce(), initialScale = 0.85f, transformOrigin = pillPivot) +
                    androidx.compose.animation.fadeIn(com.jlees.mibudget.ui.common.Motion.enter(180)),
                exit = if (reduced) androidx.compose.animation.ExitTransition.None
                else androidx.compose.animation.fadeOut(com.jlees.mibudget.ui.common.Motion.exit(90)),
            ) { Box(Modifier.fillMaxSize()) { MiPill(pill, focusOnShow = true) } }
            androidx.compose.animation.AnimatedVisibility(
                !searching, Modifier.fillMaxSize(),
                enter = if (reduced) androidx.compose.animation.EnterTransition.None
                else androidx.compose.animation.fadeIn(com.jlees.mibudget.ui.common.Motion.enter(200)),
                exit = if (reduced) androidx.compose.animation.ExitTransition.None
                else androidx.compose.animation.fadeOut(com.jlees.mibudget.ui.common.Motion.exit(90)) +
                    androidx.compose.animation.scaleOut(com.jlees.mibudget.ui.common.Motion.exit(90), targetScale = 0.92f, transformOrigin = pillPivot),
            ) {
                Box(Modifier.fillMaxSize()) {
                    MainBar(
                        plus = com.jlees.mibudget.ui.common.BarButton(Sym.Add, "Add Purchase") { addAnchor = latestAddAnchor.rect; addOpen = true },
                        left = com.jlees.mibudget.ui.common.BarButton(Sym.CalendarMonth, "Calendar") { bar.open(com.jlees.mibudget.ui.common.BarPage.UP) },
                        right = com.jlees.mibudget.ui.common.BarButton(Sym.Handyman, "Tools") { menuAnchor = latestMenuAnchor.rect; menuOpen = true },
                        leftEdge = com.jlees.mibudget.ui.common.BarButton(Sym.LibraryBooks, "Library") { bar.open(com.jlees.mibudget.ui.common.BarPage.LEFT) },
                        rightEdge = com.jlees.mibudget.ui.common.BarButton(Sym.Settings, "Settings") { bar.open(com.jlees.mibudget.ui.common.BarPage.RIGHT) },
                        onPageDrag = bar::drag,
                        onPageRelease = { _, open, speed -> bar.settle(open, speed) },
                        onLongPress = if (settings.longPressSearch) { { searching = true } } else null,
                        onPillBounds = {
                            val settled = lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                            if (shake.value == 0f && (settled || bar.barPill == null) && !bar.barPill.nearlyEquals(it)) bar.barPill = it
                        },
                        onRightBounds = { latestMenuAnchor.rect = it },
                        onPlusBounds = { latestAddAnchor.rect = it },
                        // the bar's Pill steps aside while a page's Pill (morphing out of it) takes its place; until that Pill
                        // knows where it rests (the very first open), the bar's stays, so there's never a frame without one
                        // and while a page opened from here shows its split Pill grown out of this one
                        alpha = { if ((bar.page != null && bar.sheetPill != null) || actionPills?.covers(com.jlees.mibudget.ui.common.PillOrigin.BAR) == true) 0f else 1f },
                    )
                }
            }
        }
        // the +: scan a receipt or type it in
        com.jlees.mibudget.ui.common.AddPrompt(
            open = addOpen, origin = addAnchor, onDismiss = { addOpen = false }, title = "Add a Purchase",
            onScan = onScan, onManual = { onAdd(f.categoryIds.singleOrNull()) }, onResume = onResume,
            onMessages = onMessages, onEmail = if (vm.isScoped) null else onEmailTransactions, onStatement = onStatement,
        )
        // the ⋮: everything about this month, in the item menu growing from it
        val o = state.overview
        ItemMenuFor(
            open = menuOpen, origin = menuAnchor, onDismiss = { menuOpen = false },
            title = com.jlees.mibudget.domain.MonthNav.title(f, state.today),
            subtitle = "${Money.display(state.total, settings.hideAmounts)} spent · ${com.jlees.mibudget.domain.plural(state.count, "purchase")}",
            filter = f, canClear = state.canClear,
            onSearch = { searching = true }, onFilters = { showFilters = true },
            onCheckSplit = onCheckSplit, onCurrency = onCurrency, onTipCalculator = onTipCalculator,
            onCalculator = onCalculator,
            onAiAdvisor = { onAiAdvisor(null) },
            onEmailTransactions = onEmailTransactions,
            onBudgets = onBudgets,
            onPaymentMethods = onPaymentMethods,
            onExportCsv = if (state.count > 0) ({ exportCsvLauncher.launch(vm.exportFilteredFileName()) }) else null,
            onClear = { vm.clearFilters() },
        )
    } }

    if (showFilters) {
        FilterSheet(
            initial = f.copy(query = query),
            base = vm.baseFilter,
            tree = state.tree,
            paymentMethods = state.paymentMethods,
            onApply = { vm.setFilter(it); showFilters = false },
            onDismiss = { showFilters = false },
        )
    }
    if (showCategoryFilter) {
        CategoryPickerSheet(
            tree = state.tree,
            selectedId = f.categoryIds.singleOrNull(),
            title = "Filter by Category",
            noneLabel = "Uncategorized only",
            onDismiss = { showCategoryFilter = false },
            onSelect = { id ->
                vm.updateFilter {
                    if (id == null) it.copy(uncategorizedOnly = true, categoryIds = emptySet())
                    else it.copy(categoryIds = it.categoryIds + id, uncategorizedOnly = false)
                }
                showCategoryFilter = false
            },
        )
    }
    if (showBulkCategory) {
        CategoryPickerSheet(
            tree = state.tree,
            selectedId = null,
            title = "Move ${selection.size} to…",
            onDismiss = { showBulkCategory = false },
            onSelect = { vm.categorizeSelected(it); showBulkCategory = false },
        )
    }
}

/**
 * Swiping the month (the start screen's title and chart) sideways: right for the month before, left for the one after.
 * Only sideways drags: the list still scrolls, and the chart's touch-and-hold still previews slices.
 */
private fun Modifier.monthSwipe(enabled: Boolean, onStep: (Int) -> Unit, tick: () -> Unit): Modifier = if (!enabled) this else composed {
    val curStep by androidx.compose.runtime.rememberUpdatedState(onStep)
    val curTick by androidx.compose.runtime.rememberUpdatedState(tick)
    pointerInput(Unit) {
        var dx = 0f
        var armed = false
        val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
        detectHorizontalDragGestures(
            onDragStart = { dx = 0f; armed = false; tracker.resetTracking() },
            onDragEnd = {
                val vx = tracker.calculateVelocity().x / density / 1000f // dp/ms
                val dir = com.jlees.mibudget.ui.common.PillRules.side(dx / density, vx)
                if (dir != 0) curStep(dir)
            },
            onHorizontalDrag = { change, amount ->
                dx += amount
                tracker.addPosition(change.uptimeMillis, change.position)
                val now = com.jlees.mibudget.ui.common.PillRules.side(dx / density, 0f) != 0
                if (now != armed) { curTick(); armed = now }
            },
        )
    }
}

/** The start screen's three-dot menu: Search and Filters, 4 Tools (including Calculator), Budgets, and Payment Methods. */
@Composable
private fun ItemMenuFor(
    open: Boolean, origin: androidx.compose.ui.geometry.Rect?, onDismiss: () -> Unit, title: String, subtitle: String,
    filter: com.jlees.mibudget.domain.PurchaseFilter, canClear: Boolean,
    onSearch: () -> Unit, onFilters: () -> Unit,
    onCheckSplit: () -> Unit, onCurrency: () -> Unit, onTipCalculator: () -> Unit, onCalculator: () -> Unit,
    onAiAdvisor: () -> Unit = {}, onEmailTransactions: () -> Unit = {},
    onBudgets: () -> Unit, onPaymentMethods: () -> Unit,
    onExportCsv: (() -> Unit)?,
    onClear: () -> Unit,
) {
    com.jlees.mibudget.ui.common.ItemMenu(
        open = open, origin = origin, onDismiss = onDismiss, icon = Sym.CalendarMonth, title = title, subtitle = subtitle,
        tiles = listOf(
            com.jlees.mibudget.ui.common.MenuTile(Sym.Search, "Search", onClick = onSearch),
            com.jlees.mibudget.ui.common.MenuTile(Sym.Tune, "Filters", on = filter.activeCount > 0, onClick = onFilters),
        ),
        tools = listOf(
            com.jlees.mibudget.ui.common.MenuTool(Sym.CallSplit, "Check Splitter", onClick = onCheckSplit),
            com.jlees.mibudget.ui.common.MenuTool(Sym.Percent, "Tip Calculator", onClick = onTipCalculator),
            com.jlees.mibudget.ui.common.MenuTool(Sym.CurrencyExchange, "Currency Converter", onClick = onCurrency),
            com.jlees.mibudget.ui.common.MenuTool(Sym.Calculate, "Calculator", onClick = onCalculator),
            com.jlees.mibudget.ui.common.MenuTool(Sym.AutoAwesome, "AI Advisor", onClick = onAiAdvisor),
            com.jlees.mibudget.ui.common.MenuTool(Sym.ReceiptLong, "Email Txns", onClick = onEmailTransactions),
        ),
        rows = listOfNotNull(
            com.jlees.mibudget.ui.common.MenuRow(Sym.CreditCard, "Payment Methods", onClick = onPaymentMethods),
            onExportCsv?.let { com.jlees.mibudget.ui.common.MenuRow(Sym.UploadFile, "Export Filtered CSV", onClick = it) },
            if (canClear) com.jlees.mibudget.ui.common.MenuRow(Sym.Close, "Clear Filters", onClick = onClear) else null,
        ),
    )
}
