package com.jlees.mibudget.ui.calendar

import androidx.compose.ui.text.withStyle
import androidx.compose.runtime.setValue

import com.jlees.mibudget.ui.common.Sym

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import com.jlees.mibudget.ui.common.AutoScrollAmount
import com.jlees.mibudget.ui.common.copyOnLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.jlees.mibudget.ui.purchases.PurchaseListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.data.db.spentCents
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.components.ItemIcon
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlin.math.sqrt

private const val PAGE_COUNT = 1200
private const val START_PAGE = PAGE_COUNT / 2
private val CELL_HEIGHT: Dp = 78.dp
private val CELL_GAP: Dp = 4.dp
private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy")

@Composable
fun CalendarScreen(
    onOpenPurchase: (String) -> Unit,
    onOpenSubscription: (String) -> Unit,
    onAddPurchase: (LocalDate) -> Unit,
    vm: CalendarViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val data by vm.data.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val baseMonth = remember { YearMonth.now() }
    val reduced = com.jlees.mibudget.ui.common.LocalReducedMotion.current
    val pager = rememberPagerState(initialPage = START_PAGE + monthsBetween(baseMonth, YearMonth.from(selected))) { PAGE_COUNT }
    val scope = rememberCoroutineScope()
    val visibleMonth = baseMonth.plusMonths((pager.currentPage - START_PAGE).toLong())
    val settledMonth = baseMonth.plusMonths((pager.settledPage - START_PAGE).toLong())

    // Keep the selected day inside the settled month (avoid clobbering selection on intermediate pages while scrolling).
    LaunchedEffect(settledMonth, pager.isScrollInProgress) {
        if (!pager.isScrollInProgress && YearMonth.from(vm.selected.value) != settledMonth) {
            vm.select(if (YearMonth.from(data.today) == settledMonth) data.today else settledMonth.atDay(1))
        }
    }

    val monthRenewals = rememberRenewals(data, visibleMonth)
    val monthTotal = remember(data, visibleMonth) { data.monthTotal(visibleMonth) }
    val monthIncome = remember(data, visibleMonth) { data.monthIncome(visibleMonth) }
    val monthTxCount = remember(data, visibleMonth) { data.monthTransactionCount(visibleMonth) }
    val upcomingInMonth = remember(monthRenewals) { monthRenewals.values.flatten().filter { it.projected } }
    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts

    var ownQuery by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    val q = ownQuery.trim()
    com.jlees.mibudget.ui.common.MiScaffold(
        title = "Calendar",
        // the day's purchases, searched from the Pill; adding is the button above it
        pill = com.jlees.mibudget.ui.common.PillSpec("Search This Day", onTap = {}, query = ownQuery, onQuery = { ownQuery = it }),
        fabs = com.jlees.mibudget.ui.common.SheetFabs(com.jlees.mibudget.ui.common.BarButton(Sym.Add, "Add Purchase") { onAddPurchase(selected) }),
        actions = {
                    TextButton(onClick = {
                        vm.select(data.today)
                        val target = START_PAGE + monthsBetween(baseMonth, YearMonth.from(data.today))
                        scope.launch {
                            if (reduced || kotlin.math.abs(target - pager.currentPage) > 2) pager.scrollToPage(target)
                            else pager.animateScrollToPage(target, animationSpec = com.jlees.mibudget.ui.common.Motion.enter(300))
                        }
                    }) {
                        Icon(Sym.Today, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Today")
                    }
                },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header") {
                val cs = MaterialTheme.colorScheme
                val statRadius = maxOf(com.jlees.mibudget.ui.theme.LocalUi.current.radius / 2, 10).dp
                val spentStr = Money.display(monthTotal, hidden)
                val incomeStr = Money.display(monthIncome, hidden)
                com.jlees.mibudget.ui.common.MiCard(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    color = cs.surfaceContainerHighest,
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        // Clean Month + Year header (no arrows — swipe calendar directly)
                        Text(
                            visibleMonth.format(monthTitle),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = cs.onSurface,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(10.dp))
                        // 3-stat row: Spent | Income | Entries — auto-scrolls when overflowing + long-press copies!
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(statRadius)).background(cs.surfaceContainer).padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text("Spent", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
                                Spacer(Modifier.height(2.dp))
                                AutoScrollAmount(spentStr, color = cs.primary, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(statRadius)).background(cs.surfaceContainer).padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text("Income", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
                                Spacer(Modifier.height(2.dp))
                                AutoScrollAmount(incomeStr, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Column(
                                Modifier.weight(0.75f).clip(RoundedCornerShape(statRadius)).background(cs.surfaceContainer).padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text("Entries", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
                                Spacer(Modifier.height(2.dp))
                                AutoScrollAmount("$monthTxCount", color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        if (upcomingInMonth.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "${com.jlees.mibudget.domain.plural(upcomingInMonth.size, "upcoming renewal")} this month",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.tertiary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
            item(key = "calendar-card") {
                com.jlees.mibudget.ui.common.MiCard(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        WeekdayRow(data)
                        Spacer(Modifier.height(4.dp))
                        HorizontalPager(
                            state = pager,
                            modifier = Modifier.fillMaxWidth().height(CELL_HEIGHT * 6 + CELL_GAP * 5),
                            key = { it },
                        ) { page ->
                            val month = baseMonth.plusMonths((page - START_PAGE).toLong())
                            MonthGrid(month, data, selected, onSelect = vm::select)
                        }
                    }
                }
            }

            // ----- Selected day (no daily summary card; clean section line above entries) -----
            val dayPurchases = data.purchasesByDate[selected].orEmpty().filter { q.isEmpty() || it.merchant.contains(q, ignoreCase = true) }
            val dayTotal = if (q.isEmpty()) data.totalsByDate[selected] ?: 0L else dayPurchases.sumOf { it.spentCents }
            val dayTotalStr = Money.display(dayTotal, hidden)
            val dayRenewals = monthRenewals[selected].orEmpty().filter { it.projected || !it.logged }
            item(key = "day-header") {
                val cs = MaterialTheme.colorScheme
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            com.jlees.mibudget.ui.components.dayLabel(selected, data.today),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (dayPurchases.isEmpty()) "No transactions yet"
                            else com.jlees.mibudget.domain.plural(dayPurchases.size, "transaction"),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    AutoScrollAmount(dayTotalStr, color = cs.primary, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            if (data.loading) item(key = "skeleton") { com.jlees.mibudget.ui.common.BoneRows(3) }
            items(dayRenewals, key = { "r-" + (it.subscriptionId ?: it.name) }) { r ->
                // a renewal on this day: the same mi. list row as a purchase, its state in tertiary, ↻ by the price
                val cs = MaterialTheme.colorScheme
                com.jlees.mibudget.ui.common.MiListRow(
                    title = r.name,
                    lead = androidx.compose.ui.text.buildAnnotatedString {
                        withStyle(androidx.compose.ui.text.SpanStyle(color = cs.tertiary)) { append(if (r.projected) "Renews" else "Not logged") }
                    },
                    details = androidx.compose.ui.text.AnnotatedString(r.categoryId?.let { data.tree.byId[it]?.name } ?: "Subscription"),
                    leading = { ItemIcon(r.brandKey, r.name, r.categoryId?.let { data.tree.byId[it] }) },
                    onClick = r.subscriptionId?.let { id -> { onOpenSubscription(id) } },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Sym.Autorenew, null, Modifier.size(16.dp), tint = cs.tertiary)
                            Spacer(Modifier.width(4.dp))
                            Text(Money.display(r.amountCents, hidden), color = cs.onSurface, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold)
                        }
                    },
                )
            }
            items(dayPurchases, key = { it.id }) { p ->
                // Exactly the row the Purchases tab shows: category, payment method, receipt & subscription marks.
                PurchaseListItem(
                    p = p,
                    category = p.categoryId?.let { data.tree.byId[it] },
                    method = p.paymentMethodId?.let { data.paymentMethods[it] },
                    onClick = { onOpenPurchase(p.id) },
                )
            }
            if (dayPurchases.isEmpty() && dayRenewals.isEmpty()) item(key = "day-empty") {
                // The empty state every mi. list uses.
                com.jlees.mibudget.ui.common.EmptyLine(com.jlees.mibudget.ui.common.Sym.CalendarToday, "Nothing This Day")
            }
        }
    }
}

private fun monthsBetween(a: YearMonth, b: YearMonth): Int = (b.year - a.year) * 12 + (b.monthValue - a.monthValue)

@Composable
private fun WeekdayRow(data: CalendarData) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        repeat(7) { i ->
            val dow = data.firstDayOfWeek.plus(i.toLong())
            Text(
                dow.getDisplayName(TextStyle.SHORT, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).take(3),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}

/**
 * A month's renewal markers, worked out off the UI thread (subscription history can go back years)
 * and cached per data snapshot, so swiping between months stays smooth.
 */
@Composable
private fun rememberRenewals(data: CalendarData, month: YearMonth): Map<LocalDate, List<RenewalMark>> {
    val state = androidx.compose.runtime.produceState(data.cachedRenewals(month) ?: emptyMap(), data, month) {
        data.cachedRenewals(month)?.let { value = it; return@produceState }
        value = emptyMap() // never show another month's markers while this one is worked out
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { data.renewalsIn(month) }
    }
    return state.value
}

@Composable
private fun MonthGrid(month: YearMonth, data: CalendarData, selected: LocalDate, onSelect: (LocalDate) -> Unit) {
    val renewals = rememberRenewals(data, month)
    val first = month.atDay(1)
    val offset = (first.dayOfWeek.value - data.firstDayOfWeek.value + 7) % 7
    val gridStart = first.minusDays(offset.toLong())
    val maxDay = remember(data, month) {
        (1..month.lengthOfMonth()).maxOfOrNull { data.totalsByDate[month.atDay(it)] ?: 0L }?.coerceAtLeast(1L) ?: 1L
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
        repeat(6) { week ->
            Row(Modifier.fillMaxWidth().height(CELL_HEIGHT), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                repeat(7) { d ->
                    val date = gridStart.plusDays((week * 7 + d).toLong())
                    if (date.month != month.month) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        DayCell(
                            date = date,
                            total = data.totalsByDate[date] ?: 0L,
                            maxTotal = maxDay,
                            renewalCount = renewals[date]?.size ?: 0,
                            purchaseCount = data.purchasesByDate[date]?.size ?: 0,
                            isSelected = date == selected,
                            isToday = date == data.today,
                            onClick = { onSelect(date) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    total: Long,
    maxTotal: Long,
    renewalCount: Int,
    purchaseCount: Int,
    isSelected: Boolean,
    isToday: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    // Spending heat: square-root scale so small days are still visible next to a rent day.
    val intensity = if (total > 0) sqrt(total.toFloat() / maxTotal).coerceIn(0f, 1f) else 0f
    val bg = when {
        isSelected -> scheme.primary
        total > 0 -> scheme.primary.copy(alpha = 0.08f + 0.30f * intensity)
        else -> Color.Transparent
    }
    val fg = if (isSelected) scheme.onPrimary else scheme.onSurface
    Box(
        modifier
            .fillMaxSize()
            .clip(shape)
            .background(bg)
            .then(if (isToday && !isSelected) Modifier.border(1.5.dp, scheme.primary, shape) else Modifier)
            .clickable(onClick = onClick),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = 6.dp, bottom = 8.dp, start = 2.dp, end = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 1. Date number at top.
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isToday && !isSelected) scheme.primary else fg,
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
            // 2. Entry count (and renewal indicator if any) directly below date number.
            Row(
                modifier = Modifier.height(16.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (purchaseCount > 0) CountBadge(purchaseCount, isSelected)
                if (renewalCount > 0) {
                    Box(
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) scheme.onPrimary.copy(alpha = 0.25f) else scheme.tertiaryContainer.copy(alpha = 0.7f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Sym.Autorenew,
                            contentDescription = "${com.jlees.mibudget.domain.plural(renewalCount, "renewal")}",
                            tint = if (isSelected) scheme.onPrimary else scheme.onTertiaryContainer.copy(alpha = 0.85f),
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(5.dp))
            // 3. Amount raised slightly above bottom edge with smooth marquee if wide (disabled under reduced motion).
            val reduced = com.jlees.mibudget.ui.common.LocalReducedMotion.current
            if (total != 0L) Text(
                Money.displayCompact(total, com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts),
                modifier = if (reduced) Modifier else Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = if (reduced) TextOverflow.Ellipsis else TextOverflow.Clip,
            )
        }
    }
}

/** Number of purchases on a day, capped at "99+". */
@Composable
private fun CountBadge(count: Int, onSelected: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val label = "${com.jlees.mibudget.domain.plural(count, "purchase")}"
    Box(
        Modifier
            .height(16.dp)
            .widthIn(min = 16.dp)
            .clip(CircleShape)
            .background(if (onSelected) scheme.onPrimary.copy(alpha = 0.25f) else scheme.secondaryContainer)
            .padding(horizontal = 4.dp)
            .clearAndSetSemantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count > 99) "99+" else count.toString(),
            fontSize = 10.sp,
            lineHeight = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (onSelected) scheme.onPrimary else scheme.onSecondaryContainer,
            maxLines = 1,
            softWrap = false,
        )
    }
}

