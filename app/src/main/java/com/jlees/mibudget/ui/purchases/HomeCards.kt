// The start screen's cards: the big chart with this period's total, and the shortcut cards under it (renewals, budgets, last 7 days).
package com.jlees.mibudget.ui.purchases

import androidx.compose.foundation.layout.only


import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.common.copyOnLongPress

import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import com.jlees.mibudget.ui.components.ChartSlice
import com.jlees.mibudget.ui.components.ChartTypeButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jlees.mibudget.data.ChartType
import com.jlees.mibudget.data.HomeCard
import com.jlees.mibudget.domain.DatePreset
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.components.ItemIcon
import com.jlees.mibudget.ui.components.SpendingChart
import java.time.LocalDate

/** Large, centered chart with the total spent right underneath it. */
@Composable
internal fun HeroChart(
    state: PurchasesUiState,
    onType: (ChartType) -> Unit,
    onSlice: (ChartSlice) -> Unit,
    onDrillUp: () -> Unit,
) {
    val o = state.overview
    val f = state.filter
    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
    // Month-to-date comparisons only make sense for the plain "this month, everything" view.
    val plainMonth = f.datePreset == DatePreset.THIS_MONTH && f.activeCount == 0 && state.chartParent == null
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // what this month comes to, and where it went (the chart and its tags), in the order Start Screen › Total sets
        val summary: @Composable () -> Unit = { Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            Money.display(state.total, hidden),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
        Text(
            "spent ${state.rangeLabel} · ${com.jlees.mibudget.domain.plural(state.count, "purchase")}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (plainMonth && !state.loading) {
            o.deltaPercent?.let { d ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(
                        if (d > 0) Sym.TrendingUp else Sym.TrendingDown, null, Modifier.size(18.dp),
                        tint = if (d > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "${if (d > 0) "+" else ""}$d% vs. same point last month",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (o.monthlyBudget > 0) {
                Spacer(Modifier.height(12.dp))
                val fraction = (o.budgetedSpent.toFloat() / o.monthlyBudget).coerceIn(0f, 1f)
                val monthElapsed = state.today.dayOfMonth.toFloat() / state.today.lengthOfMonth().toFloat()
                com.jlees.mibudget.ui.components.ProgressBar(
                    fraction, if (o.budgetRemaining < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    Modifier.fillMaxWidth(0.8f),
                    paceFraction = monthElapsed,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (o.budgetRemaining >= 0)
                        "${Money.display(o.budgetRemaining, hidden)} left of ${Money.display(o.monthlyBudget, hidden)} · about ${Money.display(o.perDayLeft, hidden)}/day"
                    else "${Money.display(-o.budgetRemaining, hidden)} over your ${Money.display(o.monthlyBudget, hidden)} monthly budgets",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        } }
        val chart: @Composable () -> Unit = { Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (state.chartParent != null) {
                IconButton(onClick = onDrillUp) { Icon(Sym.ArrowUpward, "Up one level") }
            } else Spacer(Modifier.size(48.dp))
            Text(
                state.chartParent?.let { state.tree.pathLabel(it) } ?: "",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ChartTypeButton(state.settings.chartType, onType)
        }
        SpendingChart(
            type = state.settings.chartType,
            slices = state.slices,
            daily = state.daily,
            caption = "No spending ${state.rangeLabel}",
            onSliceClick = onSlice,
            modifier = Modifier.fillMaxWidth(),
        )
        } }
        if (state.settings.totalPlacement == com.jlees.mibudget.data.TotalPlacement.ABOVE) { summary(); Spacer(Modifier.height(20.dp)); chart() }
        else { chart(); Spacer(Modifier.height(20.dp)); summary() }
    }
}

private val ShortcutWidth = 220.dp
private val ShortcutHeight = 168.dp

/**
 * Jump-off cards under the chart (AI Tips, This Month Summary, Payment Modes, Renewals, Budgets, Last 7 Days,
 * Income, Loan EMIs, Borrows). Fixed size and ordered dynamically from Settings › Start Screen › Homepage Cards.
 */
@Composable
internal fun Shortcuts(
    state: PurchasesUiState,
    onOpenSubscription: (String) -> Unit,
    onLibrary: (com.jlees.mibudget.ui.navigation.LibraryPage) -> Unit,
    onBudgets: () -> Unit = {},
    onPaymentMethods: () -> Unit = {},
    onAskAi: (String?) -> Unit = {},
) {
    val o = state.overview
    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
    val hiddenCards = state.settings.hiddenHomeCards
    val hiddenTabs = state.settings.hiddenLibraryTabs

    val visibleOrder = state.settings.resolvedHomeCardOrder().filter { card ->
        if (card in hiddenCards) return@filter false
        when (card) {
            HomeCard.INCOME -> com.jlees.mibudget.ui.navigation.LibraryPage.INCOME.name !in hiddenTabs
            HomeCard.LOANS -> com.jlees.mibudget.ui.navigation.LibraryPage.LOANS.name !in hiddenTabs
            HomeCard.BORROWS -> com.jlees.mibudget.ui.navigation.LibraryPage.DEBTS.name !in hiddenTabs
            else -> true
        }
    }
    if (visibleOrder.isEmpty()) return

    val topCat = state.slices.maxByOrNull { it.value }
    val deltaPct = o.deltaPercent
    val aiTip = when {
        o.budgetRemaining < 0 ->
            "Over budget by ${Money.displayCompact(-o.budgetRemaining, hidden)}. Tap to cut spend."
        o.totalMonthlyEmiCents > 0L && o.monthIncomeCents > 0L && o.totalMonthlyEmiCents * 10 > o.monthIncomeCents * 3 ->
            "EMIs exceed 30% of income. Ask which loan to clear first."
        deltaPct != null && deltaPct > 10 ->
            "Spending is up $deltaPct% vs last month. Ask why."
        topCat != null && state.total > 0L && topCat.value * 10 >= state.total * 4 ->
            "${topCat.label} is ${(topCat.value * 100 / state.total)}% of spend. Ask for tips."
        o.upcoming.isNotEmpty() ->
            "${com.jlees.mibudget.domain.plural(o.upcoming.size, "renewal")} due soon. Review unused plans."
        o.totalMonthlyEmiCents > 0L ->
            "One extra EMI a year cuts loan interest. Tap to plan."
        else ->
            "Keep card usage under 30% & automate bill due dates."
    }

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        visibleOrder.forEach { card ->
            when (card) {
                HomeCard.AI_TIPS -> item(key = "ai-tips") {
                    ShortcutCard("AI Tips", Sym.Lightbulb, { onAskAi(null) }) {
                        Text(
                            aiTip,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Last 7 Days",
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .clickable { onAskAi(com.jlees.mibudget.ai.AiAdviceTopic.LAST_WEEK.prompt) }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                            )
                            Text(
                                "Ask AI →",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                    }
                }
                HomeCard.MONTHLY_SUMMARY -> item(key = "monthly-summary") {
                    val saved = o.monthIncomeCents - o.totalMonthlyEmiCents - o.monthSpent
                    ShortcutCard("This Month Summary", Sym.BarChart, { onLibrary(com.jlees.mibudget.ui.navigation.LibraryPage.INCOME) }) {
                        SummaryCardLine("Income", Money.displayCompact(o.monthIncomeCents, hidden), MaterialTheme.colorScheme.primary)
                        SummaryCardLine("EMIs", Money.displayCompact(o.totalMonthlyEmiCents, hidden), MaterialTheme.colorScheme.onSurface)
                        SummaryCardLine("Spends", Money.displayCompact(o.monthSpent, hidden), MaterialTheme.colorScheme.onSurface)
                        SummaryCardLine(
                            "Saved",
                            Money.displayCompact(saved, hidden),
                            if (saved >= 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            bold = true,
                        )
                    }
                }
                HomeCard.PAYMENT_MODES -> item(key = "payment-modes") {
                    ShortcutCard("Payment Modes", Sym.CreditCard, onPaymentMethods) {
                        if (o.paymentMethodSpends.isEmpty()) {
                            ShortcutEmpty("Add payment modes & monthly limits to track spend here")
                        } else {
                            o.paymentMethodSpends.take(4).forEach { pm ->
                                val amtText = Money.displayCompact(pm.spentCents, hidden)
                                SummaryCardLine(
                                    label = pm.method.name,
                                    value = amtText,
                                    valueColor = if (pm.overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                    bold = pm.overLimit,
                                )
                            }
                        }
                    }
                }
                HomeCard.RENEWALS -> item(key = "renewals") {
                    ShortcutCard("Upcoming Renewals", Sym.Autorenew, { onLibrary(com.jlees.mibudget.ui.navigation.LibraryPage.SUBSCRIPTIONS) }) {
                        if (o.upcoming.isEmpty()) {
                            ShortcutEmpty("Nothing in the next 2 weeks")
                        } else {
                            Text(
                                "${Money.display(o.upcomingTotal, hidden)} in 2 weeks",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(6.dp))
                            o.upcoming.take(3).forEach { u ->
                                Row(
                                    Modifier.fillMaxWidth().clip(CircleShape).clickable { onOpenSubscription(u.subscription.id) }.padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ItemIcon(u.subscription.brandKey, u.subscription.name, u.subscription.categoryId?.let { state.tree.byId[it] }, size = 22.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text(u.subscription.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(shortDue(u.date, state.today), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                HomeCard.BUDGETS -> item(key = "budgets") {
                    ShortcutCard("Budgets", Sym.Savings, { onLibrary(com.jlees.mibudget.ui.navigation.LibraryPage.BUDGETS) }) {
                        if (o.budgets.isEmpty()) {
                            ShortcutEmpty("Give a category a budget to track it here")
                        } else {
                            Text(
                                "${com.jlees.mibudget.domain.plural(o.budgetCount, "budget")} · closest to the limit",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(6.dp))
                            o.budgets.take(3).forEach { b ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(b.category.name, Modifier.width(76.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.width(6.dp))
                                    com.jlees.mibudget.ui.components.ProgressBar(
                                        b.fraction, if (b.over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("${(b.fraction * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                HomeCard.WEEK -> item(key = "week") {
                    ShortcutCard("Last 7 Days", Sym.CalendarMonth, { onLibrary(com.jlees.mibudget.ui.navigation.LibraryPage.CALENDAR) }) {
                        Text(
                            Money.display(o.week.sumOf { it.second }, hidden),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        WeekBars(o.week, state.today, Modifier.fillMaxWidth().weight(1f))
                    }
                }
                HomeCard.INCOME -> item(key = "income") {
                    ShortcutCard("Income", Sym.AccountBalanceWallet, { onLibrary(com.jlees.mibudget.ui.navigation.LibraryPage.INCOME) }) {
                        if (o.monthIncomeCents <= 0L) {
                            ShortcutEmpty("Log salary & other income")
                        } else {
                            Text(
                                Money.display(o.monthIncomeCents, hidden),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "received this month",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                    }
                }
                HomeCard.LOANS -> item(key = "loans") {
                    ShortcutCard("Loan EMIs", Sym.AccountBalance, { onLibrary(com.jlees.mibudget.ui.navigation.LibraryPage.LOANS) }) {
                        if (o.activeLoanCount == 0) {
                            ShortcutEmpty("Track loans, EMI & remaining principal")
                        } else {
                            Text(
                                Money.display(o.totalMonthlyEmiCents, hidden),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${com.jlees.mibudget.domain.plural(o.activeLoanCount, "active loan")} · per month",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                    }
                }
                HomeCard.BORROWS -> item(key = "borrows") {
                    ShortcutCard("Borrows", Sym.Groups, { onLibrary(com.jlees.mibudget.ui.navigation.LibraryPage.DEBTS) }) {
                        if (o.owedToMeRemainingCents <= 0L && o.iOweRemainingCents <= 0L) {
                            ShortcutEmpty("Track who owes you & whom you owe")
                        } else {
                            Text(
                                "Owed to me: ${Money.display(o.owedToMeRemainingCents, hidden)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "I owe: ${Money.display(o.iOweRemainingCents, hidden)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCardLine(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        com.jlees.mibudget.ui.common.AutoScrollAmount(
            value = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ShortcutCard(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    com.jlees.mibudget.ui.common.MiCard(Modifier.width(ShortcutWidth).height(ShortcutHeight), onClick = onClick) {
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Sym.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(2.dp))
            content()
        }
    }
}

@Composable
private fun ShortcutEmpty(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

private fun shortDue(date: LocalDate, today: LocalDate): String {
    val days = java.time.temporal.ChronoUnit.DAYS.between(today, date)
    return when (days) {
        0L -> "Today"
        1L -> "Tomorrow"
        else -> "In $days days"
    }
}

@Composable
private fun WeekBars(week: List<Pair<LocalDate, Long>>, today: LocalDate, modifier: Modifier) {
    val max = (week.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        week.forEach { (day, cents) ->
            val isToday = day == today
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    val frac = (cents.toFloat() / max).coerceIn(0f, 1f)
                    androidx.compose.foundation.layout.Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(if (cents > 0) maxOf(frac, 0.06f) else 0.04f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (isToday) 1f else if (cents > 0) 0.45f else 0.15f))
                    )
                }
                Text(
                    day.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
