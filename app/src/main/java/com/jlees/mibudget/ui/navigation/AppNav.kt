package com.jlees.mibudget.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.flow.first
import com.jlees.mibudget.ui.common.Sym

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import com.jlees.mibudget.ui.common.ActionPillHost
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.jlees.mibudget.MiApp
import com.jlees.mibudget.scan.ScanKind
import com.jlees.mibudget.ui.calendar.CalendarScreen
import com.jlees.mibudget.ui.categories.CategoriesScreen
import com.jlees.mibudget.ui.common.ConnectedIconChoice
import com.jlees.mibudget.ui.common.LocalSheetChips
import com.jlees.mibudget.ui.common.LocalSheetClose
import com.jlees.mibudget.ui.common.Motion
import com.jlees.mibudget.ui.common.NoticeHost
import com.jlees.mibudget.ui.common.MiPill
import com.jlees.mibudget.ui.components.rememberImageSource
import com.jlees.mibudget.ui.debts.DebtPersonScreen
import com.jlees.mibudget.ui.debts.DebtsScreen
import com.jlees.mibudget.ui.income.IncomeEditScreen
import com.jlees.mibudget.ui.income.IncomeScreen
import com.jlees.mibudget.ui.onboarding.Walkthrough
import com.jlees.mibudget.ui.purchases.PurchaseEditScreen
import com.jlees.mibudget.ui.purchases.PurchasesScreen
import com.jlees.mibudget.ui.scan.ScanScreen
import com.jlees.mibudget.ui.settings.ImportScreen
import com.jlees.mibudget.ui.settings.PaymentMethodsScreen
import com.jlees.mibudget.ui.settings.SettingsScreen
import com.jlees.mibudget.ui.subscriptions.SubscriptionEditScreen
import com.jlees.mibudget.ui.subscriptions.SubscriptionsScreen
import com.jlees.mibudget.ui.loans.LoanDetailScreen
import com.jlees.mibudget.ui.loans.LoansScreen
import com.jlees.mibudget.ui.tools.CalculatorScreen
import com.jlees.mibudget.ui.tools.CheckSplitScreen
import com.jlees.mibudget.ui.tools.CurrencyScreen
import com.jlees.mibudget.ui.tools.TipCalculatorScreen
import com.jlees.mibudget.ui.tools.ToolsScreen
import kotlinx.coroutines.launch
import com.jlees.mibudget.sms.toScanDraft

/** Places the bottom-left Library sheet shows (Subscriptions, Income, Borrows, Loans, Budgets), plus Calendar (swipe up). */
enum class LibraryPage(val label: String, val icon: ImageVector) {
    SUBSCRIPTIONS("Subscriptions", Sym.Autorenew),
    INCOME("Income", Sym.AccountBalanceWallet),
    DEBTS("Borrows", Sym.Groups),
    LOANS("Loans", Sym.AccountBalance),
    BUDGETS("Budgets", Sym.Savings),
    /** Not a Library page: the main bar's Calendar (a swipe up). */
    CALENDAR("Calendar", Sym.CalendarMonth);

    companion object { val chips = listOf(SUBSCRIPTIONS, INCOME, DEBTS, LOANS, BUDGETS) }
}

/**
 * The Library (the main bar's left edge button, a swipe right): Subscriptions, Budgets and Tools as icon chips, with one
 * search Pill for all of them, morphing out of the main bar's Pill.
 */
@Composable
private fun LibrarySheet(
    sheets: com.jlees.mibudget.ui.common.BarSheets,
    hiddenTabs: Set<String> = emptySet(),
    content: @Composable (LibraryPage) -> Unit,
) {
    val visiblePages = remember(hiddenTabs) {
        LibraryPage.chips.filterNot { it.name in hiddenTabs }.ifEmpty { listOf(LibraryPage.SUBSCRIPTIONS) }
    }
    val reduced = com.jlees.mibudget.ui.common.LocalReducedMotion.current
    val clampedIdx = sheets.libraryPage.coerceIn(0, visiblePages.lastIndex)
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(initialPage = clampedIdx) { visiblePages.size }

    // Single source of truth: drive the HorizontalPager from sheets.libraryPage (tabs or external openLibrary).
    LaunchedEffect(clampedIdx, visiblePages, reduced) {
        if (pagerState.targetPage != clampedIdx) {
            if (reduced) pagerState.scrollToPage(clampedIdx)
            else pagerState.animateScrollToPage(clampedIdx, animationSpec = Motion.enter(300))
        }
    }
    // Sync user left/right swipes back to sheets.libraryPage only once settled (never on intermediate pages mid-scroll).
    LaunchedEffect(pagerState.settledPage, pagerState.isScrollInProgress) {
        if (!pagerState.isScrollInProgress && sheets.libraryPage != pagerState.settledPage) {
            sheets.libraryPage = pagerState.settledPage
        }
    }

    val activeIdx = pagerState.targetPage.coerceIn(0, visiblePages.lastIndex)
    val page = visiblePages[activeIdx]
    var query by rememberSaveable(page) { mutableStateOf("") }
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    // Hosted pages register their header actions (Sort / Export / Menu) so the ONE frozen SheetHeader renders them!
    val headerActionsByTitle = remember { androidx.compose.runtime.mutableStateMapOf<String, @Composable androidx.compose.foundation.layout.RowScope.() -> Unit>() }
    val registerActions = remember {
        { t: String, a: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit ->
            if (headerActionsByTitle[t] !== a) headerActionsByTitle[t] = a
        }
    }

    // Fixed icon-only tabs right under the frozen header title (no text labels on tabs; active icon shifts as you swipe).
    val fixedIconTabs: (@Composable () -> Unit)? = if (visiblePages.size > 1) {
        {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visiblePages.forEachIndexed { idx, p ->
                    val selected = activeIdx == idx
                    val bg = androidx.compose.animation.animateColorAsState(
                        if (selected) cs.primary else cs.surfaceContainerHighest,
                        if (reduced) androidx.compose.animation.core.snap() else Motion.enter(200),
                        label = "tab-bg",
                    )
                    val tint by androidx.compose.animation.animateColorAsState(
                        if (selected) cs.onPrimary else cs.onSurfaceVariant,
                        if (reduced) androidx.compose.animation.core.snap() else Motion.enter(200),
                        label = "tab-tint",
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(21.dp))
                            .drawBehind { drawRect(bg.value) }
                            .clickable { sheets.libraryPage = idx },
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.material3.Icon(p.icon, contentDescription = p.label, tint = tint)
                    }
                }
            }
        }
    } else null

    SideEffect { sheets.sheetPillText = query.ifEmpty { "Search ${page.label}" } to query.isNotEmpty() }
    Box(Modifier.fillMaxSize().background(cs.surfaceContainerLow)) {
        // Frozen Header (Title + active page's Sort/Export + Close) + Fixed Icon Tabs above the swipeable pager!
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalSheetChips provides fixedIconTabs) {
                com.jlees.mibudget.ui.common.SheetHeader(
                    title = page.label,
                    onBack = null,
                    onClose = com.jlees.mibudget.ui.common.LocalSheetClose.current,
                    actions = {
                        // Look up active tab's registered actions (e.g. "Budgets" or "Categories" for BUDGETS)
                        val act = headerActionsByTitle[page.label]
                            ?: if (page == LibraryPage.BUDGETS) headerActionsByTitle["Categories"] else null
                        act?.invoke(this)
                    },
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                CompositionLocalProvider(
                    LocalSheetChips provides null,
                    com.jlees.mibudget.ui.common.LocalSheetQuery provides query,
                    com.jlees.mibudget.ui.common.LocalLibraryHeaderActions provides registerActions,
                ) {
                    // Compose only the active tab during the slide-in so opening a card never drops frames,
                    // then pre-warm adjacent tabs (beyondViewportPageCount = 1) once the sheet has settled.
                    var settled by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        androidx.compose.runtime.snapshotFlow { sheets.slide.value == 0f && !sheets.slide.isRunning }.first { it }
                        settled = true
                    }
                    androidx.compose.foundation.pager.HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = if (settled) 1 else 0,
                        key = { idx -> visiblePages[idx].name },
                        modifier = Modifier.fillMaxSize(),
                    ) { idx ->
                        content(visiblePages[idx])
                    }
                }
            }
        }
        MiPill(
            com.jlees.mibudget.ui.common.PillSpec("Search ${page.label}", onTap = {}, query = query, onQuery = { query = it }),
            morph = com.jlees.mibudget.ui.common.LocalSheetMorph.current,
        )
    }
}

/**
 * mi. Budget's one screen and its sheets. The start screen is the month's purchases with the Pill; swiping the Pill up
 * opens the Library (rising from the bottom), Settings slides in from the side its button is on, and everything opened
 * from a sheet slides in from the right. Closing is always quicker than opening.
 */
@Composable
fun AppNav(
    sharedImage: String?,
    onSharedImageConsumed: () -> Unit,
    sharedText: String? = null,
    onSharedTextConsumed: () -> Unit = {},
    openSubscriptionId: String?,
    onOpenSubscriptionConsumed: () -> Unit,
    openLibrary: Boolean = false,
    addPurchase: Boolean = false,
    onAddPurchaseConsumed: () -> Unit = {},
    onOpenLibraryConsumed: () -> Unit = {},
    nav: NavHostController = rememberNavController(),
) {
    val container = (LocalContext.current.applicationContext as MiApp).container
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)

    /** True when the current screen is settled (a fast double tap shouldn't open it twice). */
    fun canGo(): Boolean =
        nav.currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) != false

    /** Opens a screen only if the current one is settled (a fast double tap would open it twice). */
    fun go(route: Any): Boolean {
        if (!canGo()) return false
        nav.navigate(route)
        return true
    }
    // the main bar's pages, kept above the start screen so one stays open while something is opened from it
    val sheetScope = androidx.compose.runtime.rememberCoroutineScope()
    val sheets = com.jlees.mibudget.ui.common.rememberBarSheets(sheetScope)
    // one item's page (a purchase's or subscription's summary and editor) has a split Pill grown out of the Pill of the
    // page that opened it; it turns back into that Pill as soon as navigation goes anywhere else (Back, a back swipe)
    val actionPills = remember { com.jlees.mibudget.ui.common.ActionPills(sheetScope) }
    sheets.coveredBy = { actionPills.covers(com.jlees.mibudget.ui.common.PillOrigin.SHEET) }
    androidx.compose.runtime.DisposableEffect(nav) {
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, dest, _ ->
            if (!dest.hasRoute(PurchaseEditRoute::class) && !dest.hasRoute(SubscriptionEditRoute::class)) actionPills.leave()
        }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }
    /** Opens [route] with its split Pill growing out of the main bar's Pill. */
    fun fromBar(route: Any) { if (!canGo()) return; actionPills.openFrom(sheets.barPill, com.jlees.mibudget.ui.common.PillOrigin.BAR); nav.navigate(route) }
    /** Opens [route] with its split Pill growing out of the open sheet's search Pill. */
    fun fromSheet(route: Any) { if (!canGo()) return; actionPills.openFrom(sheets.sheetPill, com.jlees.mibudget.ui.common.PillOrigin.SHEET, sheets.sheetPillText); nav.navigate(route) }
    /** Opens [route] from somewhere without a Pill to grow from (its Pill is simply there). */
    fun plain(route: Any) { if (!canGo()) return; actionPills.openFrom(null, com.jlees.mibudget.ui.common.PillOrigin.NONE); nav.navigate(route) }
    fun openLibrary(p: LibraryPage) {
        if (p == LibraryPage.CALENDAR) sheets.open(com.jlees.mibudget.ui.common.BarPage.UP)
        else {
            val hidden = settings?.hiddenLibraryTabs.orEmpty()
            val visible = LibraryPage.chips.filterNot { it.name in hidden }.ifEmpty { listOf(LibraryPage.SUBSCRIPTIONS) }
            val idx = visible.indexOf(p)
            if (idx >= 0) {
                sheets.libraryPage = idx
                sheets.open(com.jlees.mibudget.ui.common.BarPage.LEFT)
            } else if (p == LibraryPage.BUDGETS) {
                go(CategoriesRoute())
            } else {
                sheets.open(com.jlees.mibudget.ui.common.BarPage.LEFT)
            }
        }
    }

    // Guard against double-taps popping past the first screen (which would leave a blank screen).
    val goBack: () -> Unit = { if (nav.previousBackStackEntry != null) nav.popBackStack() }

    // Image shared into the app from another app (e.g. a screenshot) → straight to scanning.
    LaunchedEffect(sharedImage) {
        if (sharedImage != null) {
            nav.navigate(ScanRoute(mode = "shared", sharedUri = sharedImage))
            onSharedImageConsumed()
        }
    }
    // A payment text shared from Messages → the purchase editor, filled in (or a notice when it isn't a payment).
    // (read in the screen's own scope: clearing sharedText must not cancel the read, as it would inside a keyed effect)
    val sharedScope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(sharedText) {
        val body = sharedText ?: return@LaunchedEffect
        onSharedTextConsumed()
        sharedScope.launch(container.failures) {
            val p = container.paymentTexts.readShared(body)
            if (p == null || !p.out) { com.jlees.mibudget.ui.common.Notices.show("Couldn't find a payment in that text"); return@launch }
            container.scanDraft.set(p.toScanDraft(body, container.brands))
            nav.navigate(PurchaseEditRoute(fromScan = true))
        }
    }
    // Tapped a renewal notification → open that subscription.
    LaunchedEffect(openSubscriptionId) {
        if (openSubscriptionId != null) {
            nav.navigate(SubscriptionEditRoute(id = openSubscriptionId))
            onOpenSubscriptionConsumed()
        }
    }

    // The app icon's "Add Purchase" shortcut → a new purchase, from the start screen.
    LaunchedEffect(addPurchase) {
        if (addPurchase) {
            nav.popBackStack(nav.graph.startDestinationId, inclusive = false)
            actionPills.openFrom(null, com.jlees.mibudget.ui.common.PillOrigin.NONE)
            nav.navigate(PurchaseEditRoute())
            onAddPurchaseConsumed()
        }
    }

    // The widget's heading → the Library.
    LaunchedEffect(openLibrary) {
        if (openLibrary) {
            nav.popBackStack(nav.graph.startDestinationId, inclusive = false)
            sheets.open(com.jlees.mibudget.ui.common.BarPage.LEFT); onOpenLibraryConsumed()
        }
    }

    // Scanning opens Android's camera-or-files chooser right away; the scan screen appears once a picture is picked.
    var scanTarget by rememberSaveable { mutableStateOf("auto") }
    // From a Statement: Android's file picker, any file (the reader works out what it is)
    val pickStatement = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = runCatching {
                container.context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
            nav.navigate(StatementRoute(uri.toString(), name))
        }
    }
    val pickForScan = rememberImageSource { uri ->
        if (uri != null) nav.navigate(ScanRoute(mode = "shared", target = scanTarget, sharedUri = uri.toString()))
    }

    // "Resume": an unfinished purchase / subscription (left on the scan review or in the editor).
    val pending by container.pendingAdds.state.collectAsStateWithLifecycle()
    fun resumeFor(kind: ScanKind): (() -> Unit)? {
        val p = pending[kind] ?: return null
        val target = if (kind == ScanKind.SUBSCRIPTION) "subscription" else "purchase"
        return {
            when {
                p.scan != null -> nav.navigate(ScanRoute(mode = "resume", target = target))
                kind == ScanKind.SUBSCRIPTION -> nav.navigate(SubscriptionEditRoute(resume = true))
                else -> nav.navigate(PurchaseEditRoute(resume = true))
            }
        }
    }

    fun openScanResult(kind: ScanKind) {
        val target: Any = if (kind == ScanKind.SUBSCRIPTION) SubscriptionEditRoute(fromScan = true) else PurchaseEditRoute(fromScan = true)
        nav.navigate(target) { popUpTo<ScanRoute> { inclusive = true } }
    }

    // ---- compositor-friendly horizontal slide transitions (pure GPU translationX with subtle parallax; no full-screen alpha saveLayer over Home, instant under reduced motion)
    val reducedMotion = com.jlees.mibudget.ui.common.LocalReducedMotion.current
    val pushSlide = Motion.enter<androidx.compose.ui.unit.IntOffset>(300)
    val popSlide = Motion.enter<androidx.compose.ui.unit.IntOffset>(240)
    val seekSlide = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(300, easing = androidx.compose.animation.core.LinearEasing)
    val sideIn: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (reducedMotion) EnterTransition.None else slideInHorizontally(pushSlide) { it }
    }
    val sideOut: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (reducedMotion) ExitTransition.None
        else slideOutHorizontally(if (actionPills.seeking) seekSlide else popSlide) { it }
    }
    val stay: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (reducedMotion) ExitTransition.None else slideOutHorizontally(pushSlide) { -it / 4 }
    }
    val back: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (reducedMotion) EnterTransition.None
        else slideInHorizontally(if (actionPills.seeking) seekSlide else popSlide) { -it / 4 }
    }

    // saved settings that couldn't be read were kept aside at launch: say so once, not silently reset
    LaunchedEffect(settings != null) {
        if (settings != null && container.settings.keptAside) com.jlees.mibudget.ui.common.Notices.show("Couldn't read some saved data. It was kept aside")
    }
    var replayWalkthrough by rememberSaveable { mutableStateOf(false) }

    androidx.compose.runtime.CompositionLocalProvider(com.jlees.mibudget.ui.common.LocalActionPills provides actionPills) {
    Box(Modifier.fillMaxSize()) {
        NavHost(
            navController = nav,
            startDestination = PurchasesRoute(),
            enterTransition = sideIn, exitTransition = stay, popEnterTransition = back, popExitTransition = sideOut,
        ) {
            composable<PurchasesRoute> { entry ->
                val route = entry.toRoute<PurchasesRoute>()
                val scoped = route.categoryId != null || route.uncategorized || route.paymentMethodId != null
                Box(Modifier.fillMaxSize()) {
                    com.jlees.mibudget.ui.common.PanIn(com.jlees.mibudget.data.PanArea.PURCHASES) { PurchasesScreen(
                        onBack = if (scoped) goBack else null,
                        onAdd = { cat -> if (scoped) plain(PurchaseEditRoute(categoryId = cat)) else fromBar(PurchaseEditRoute(categoryId = cat)) },
                        onOpen = { id -> if (scoped) plain(PurchaseEditRoute(id = id)) else fromBar(PurchaseEditRoute(id = id)) },
                        onScan = { scanTarget = "purchase"; pickForScan() },
                        onOpenSubscription = { id -> if (scoped) plain(SubscriptionEditRoute(id = id)) else fromBar(SubscriptionEditRoute(id = id)) },
                        onResume = resumeFor(ScanKind.PURCHASE),
                        onMessages = if (scoped) null else ({ go(PaymentTextsRoute) }),
                        onStatement = if (scoped) null else ({ pickStatement.launch(arrayOf("*/*")) }),
                        sheets = if (scoped) null else sheets,
                        onLibrary = ::openLibrary,
                        onBudgets = { go(CategoriesRoute()) },
                        onPaymentMethods = { go(PaymentMethodsRoute) },
                        onCheckSplit = { go(CheckSplitRoute) },
                        onCurrency = { go(CurrencyRoute) },
                        onTipCalculator = { go(TipCalculatorRoute) },
                        onCalculator = { go(CalculatorRoute) },
                        onAiAdvisor = { prompt -> go(AiAdvisorRoute(initialPrompt = prompt)) },
                        onEmailTransactions = { go(EmailTransactionsRoute) },
                    ) }
                    // the Subscriptions page's data, loaded in the background once the start screen has settled (the page
                    // shares this model), so its first open draws the page whole at once instead of empty and then again
                    // with every row, while it's sliding in
                    if (!scoped) {
                        val subscriptions: com.jlees.mibudget.ui.subscriptions.SubscriptionsViewModel =
                            androidx.lifecycle.viewmodel.compose.viewModel(factory = com.jlees.mibudget.ui.AppViewModels.Factory)
                        LaunchedEffect(subscriptions) {
                            kotlinx.coroutines.delay(1_000)
                            subscriptions.state.first { !it.loading }
                        }
                    }
                    // the main bar's pages: the Library (its left edge button, a swipe right), Settings (right edge, a
                    // swipe left) and the Calendar (the Pill's left button, a swipe up), each sliding in over the start screen
                    if (!scoped) com.jlees.mibudget.ui.common.BarSheetHost(
                        sheets, morphContent = { com.jlees.mibudget.ui.common.MainBarPillLook(Sym.Add, Sym.CalendarMonth, Sym.Handyman) },
                    ) { page ->
                        when (page) {
                            com.jlees.mibudget.ui.common.BarPage.LEFT -> LibrarySheet(sheets, hiddenTabs = settings?.hiddenLibraryTabs.orEmpty()) { p ->
                                when (p) {
                                    LibraryPage.SUBSCRIPTIONS -> com.jlees.mibudget.ui.common.PanIn(com.jlees.mibudget.data.PanArea.SUBSCRIPTIONS) { SubscriptionsScreen(
                                        onAdd = { fromSheet(SubscriptionEditRoute()) },
                                        onOpen = { id -> fromSheet(SubscriptionEditRoute(id = id)) },
                                        onScan = { scanTarget = "subscription"; pickForScan() },
                                        onResume = resumeFor(ScanKind.SUBSCRIPTION),
                                        onTrackCandidate = { fromSheet(SubscriptionEditRoute(fromScan = true)) },
                                    ) }
                                    LibraryPage.INCOME -> IncomeScreen(onOpenIncome = { id -> go(IncomeEditRoute(id)) })
                                    LibraryPage.DEBTS -> DebtsScreen(onOpenPerson = { key, dir -> go(DebtPersonRoute(key, dir)) })
                                    LibraryPage.LOANS -> LoansScreen(onOpenLoan = { id -> go(LoanDetailRoute(id)) })
                                    else -> com.jlees.mibudget.ui.common.PanIn(com.jlees.mibudget.data.PanArea.BUDGETS) { CategoriesScreen(
                                        onBack = null,
                                        onOpenFolder = { id -> go(CategoriesRoute(id)) },
                                        onJumpToFolder = { id -> if (!nav.popBackStack(CategoriesRoute(id), inclusive = false)) go(CategoriesRoute(id)) },
                                        onViewPurchases = { id, uncategorized -> go(PurchasesRoute(categoryId = id, uncategorized = uncategorized)) },
                                        onOpenPurchase = { id -> fromSheet(PurchaseEditRoute(id = id)) },
                                        onOpenSubscription = { id -> fromSheet(SubscriptionEditRoute(id = id)) },
                                    ) }
                                }
                            }
                            com.jlees.mibudget.ui.common.BarPage.RIGHT -> SettingsScreen(
                                onImport = { go(ImportRoute) },
                                onPaymentMethods = { go(PaymentMethodsRoute) }, onCurrencySetting = { go(CurrencySettingRoute) },
                                onRecentlyDeleted = { go(RecentlyDeletedRoute) },
                                onCloudBackup = { go(CloudBackupRoute) },
                                onAiAdvisor = { go(AiAdvisorRoute()) },
                                onEmailTransactions = { go(EmailTransactionsRoute) },
                                onReplayWalkthrough = { sheets.close(); replayWalkthrough = true },
                            )
                            com.jlees.mibudget.ui.common.BarPage.UP -> CalendarScreen(
                                onOpenPurchase = { id -> fromSheet(PurchaseEditRoute(id = id)) },
                                onOpenSubscription = { id -> fromSheet(SubscriptionEditRoute(id = id)) },
                                onAddPurchase = { date -> fromSheet(PurchaseEditRoute(date = date.toString())) },
                            )
                        }
                    }
                }
            }
            composable<CategoriesRoute> { entry ->
                val route = entry.toRoute<CategoriesRoute>()
                CategoriesScreen(
                    onBack = if (route.folderId != null) goBack else null,
                    onOpenFolder = { id -> go(CategoriesRoute(id)) },
                    onJumpToFolder = { id -> if (!nav.popBackStack(CategoriesRoute(id), inclusive = false)) go(CategoriesRoute(id)) },
                    onViewPurchases = { id, uncategorized -> go(PurchasesRoute(categoryId = id, uncategorized = uncategorized)) },
                    onOpenPurchase = { id -> plain(PurchaseEditRoute(id = id)) },
                    onOpenSubscription = { id -> plain(SubscriptionEditRoute(id = id)) },
                )
            }
            composable<RecentlyDeletedRoute> { com.jlees.mibudget.ui.common.PanIn(com.jlees.mibudget.data.PanArea.DELETED) { com.jlees.mibudget.ui.trash.RecentlyDeletedScreen(onBack = goBack) } }
            composable<PurchaseEditRoute> { PurchaseEditScreen(onBack = goBack) }
            composable<SubscriptionEditRoute> {
                SubscriptionEditScreen(onBack = goBack, onOpenPurchase = { id -> plain(PurchaseEditRoute(id = id)) })
            }
            composable<ScanRoute> {
                ScanScreen(onBack = goBack, onContinue = ::openScanResult)
            }
            composable<CheckSplitRoute> { CheckSplitScreen(onBack = goBack) }
            composable<TipCalculatorRoute> { TipCalculatorScreen(onBack = goBack) }
            composable<CurrencyRoute> { CurrencyScreen(onBack = goBack) }
            composable<CalculatorRoute> { CalculatorScreen(onBack = goBack) }
            composable<DebtPersonRoute> { entry ->
                val r = entry.toRoute<DebtPersonRoute>()
                DebtPersonScreen(personKey = r.personKey, directionName = r.direction, onBack = goBack)
            }
            composable<LoanDetailRoute> { entry ->
                val r = entry.toRoute<LoanDetailRoute>()
                LoanDetailScreen(loanId = r.loanId, onBack = goBack)
            }
            composable<IncomeEditRoute> { entry ->
                val r = entry.toRoute<IncomeEditRoute>()
                IncomeEditScreen(incomeId = r.incomeId, onBack = goBack)
            }
            composable<ImportRoute> { ImportScreen(onBack = goBack) }
            composable<CloudBackupRoute> { com.jlees.mibudget.ui.settings.CloudBackupScreen(onBack = goBack) }
            composable<AiAdvisorRoute> { entry ->
                val r = entry.toRoute<AiAdvisorRoute>()
                com.jlees.mibudget.ui.ai.AiAdvisorScreen(onBack = goBack, initialPrompt = r.initialPrompt)
            }
            composable<EmailTransactionsRoute> {
                com.jlees.mibudget.ui.email.EmailTransactionsScreen(
                    onBack = goBack,
                    onEdit = { go(PurchaseEditRoute(fromScan = true)) },
                )
            }
            composable<CurrencySettingRoute> { com.jlees.mibudget.ui.settings.CurrencyScreen(onBack = goBack) }
            composable<StatementRoute> { com.jlees.mibudget.ui.statements.StatementImportScreen(onBack = goBack) }
            composable<PaymentTextsRoute> { com.jlees.mibudget.ui.sms.PaymentTextsScreen(onBack = goBack, onEdit = { go(PurchaseEditRoute(fromScan = true)) }) }
            composable<PaymentMethodsRoute> {
                PaymentMethodsScreen(onBack = goBack, onViewPurchases = { id -> go(PurchasesRoute(paymentMethodId = id)) })
            }
        }

        // the split Pill of one item's page, above every screen so it morphs without sliding with them
        ActionPillHost(actionPills) { com.jlees.mibudget.ui.common.MainBarPillLook(Sym.Add, Sym.CalendarMonth, Sym.Handyman) }

        // mi.'s notices, just above the Pill
        NoticeHost(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 92.dp - 28.dp))

        // The gesture walkthrough: once for every new user, and again from Settings › About.
        val s = settings
        if (replayWalkthrough || (s != null && !s.walkthroughDone)) {
            Walkthrough(onDone = {
                replayWalkthrough = false
                container.appScope.launch { container.settings.update { it.copy(walkthroughDone = true) } }
            })
        }
    }
    }
}
