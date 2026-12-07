package com.jlees.mibudget.ui.subscriptions





import androidx.compose.ui.text.font.FontWeight

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import com.jlees.mibudget.ui.common.MiListRow

import com.jlees.mibudget.ui.common.Sym


import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.jlees.mibudget.ui.components.rememberNotificationPermission
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.data.db.cycle
import com.jlees.mibudget.data.db.monthlyCents
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.components.MediumDate
import com.jlees.mibudget.ui.components.ItemIcon
import java.time.LocalDate
import com.jlees.mibudget.domain.Renewals
import java.time.temporal.ChronoUnit

fun dueLabel(date: LocalDate): String {
    val days = ChronoUnit.DAYS.between(LocalDate.now(), date)
    return when {
        days < 0 -> "overdue since ${date.format(MediumDate)}"
        days == 0L -> "renews today"
        days == 1L -> "renews tomorrow"
        days < 14 -> "renews in $days days"
        else -> "renews ${date.format(MediumDate)}"
    }
}

@Composable
fun SubscriptionsScreen(
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    onScan: () -> Unit,
    /** Reopen the unfinished new subscription (null = nothing to resume). */
    onResume: (() -> Unit)? = null,
    /** Open the new subscription editor pre-filled from a detected recurring charge. */
    onTrackCandidate: () -> Unit = onAdd,
    vm: SubscriptionsViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
    var sortMenu by rememberSaveable { mutableStateOf(false) }
    val permission = rememberNotificationPermission()
    // Ask the first time reminders matter: you've got a subscription and reminders are on.
    com.jlees.mibudget.ui.components.AskForNotificationsOnce(state.remindersOn && state.liveCount > 0, permission)

    // the Library's one search Pill (or this page's own when it stands alone)
    val hostedQuery = com.jlees.mibudget.ui.common.LocalSheetQuery.current
    var ownQuery by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    val q = (hostedQuery ?: ownQuery).trim()
    var addOpen by remember { mutableStateOf(false) }
    com.jlees.mibudget.ui.common.AddPrompt(
        open = addOpen, origin = null, onDismiss = { addOpen = false }, title = "Add a Subscription",
        onScan = onScan, onManual = onAdd, onResume = onResume,
    )
    com.jlees.mibudget.ui.common.MiScaffold(
        title = "Subscriptions",
        actions = {
                    IconButton(onClick = { sortMenu = true }) { Icon(Sym.Sort, "Sort") }
                    com.jlees.mibudget.ui.common.MiMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        SubSort.entries.forEach { s ->
                            DropdownMenuItem(text = { Text(s.label) }, onClick = { vm.sort.value = s; sortMenu = false })
                        }
                    }
                },
        pill = com.jlees.mibudget.ui.common.PillSpec(
            "Search Subscriptions", onTap = {}, query = ownQuery, onQuery = { ownQuery = it },
            trailing = listOfNotNull(onResume?.let { com.jlees.mibudget.ui.common.PillAction(Sym.History, "Resume", onClick = it) }),
        ),
        // one +, asking first: scan a receipt or type it in
        fabs = com.jlees.mibudget.ui.common.SheetFabs(com.jlees.mibudget.ui.common.BarButton(Sym.Add, "Add Subscription") { addOpen = true }),
    ) { padding ->
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        val shown = if (q.isEmpty()) state.list else state.list.filter { it.name.contains(q, ignoreCase = true) }
        // the rows come a chunk at a time, as the browser's History, so opening the page builds only the first ones
        val count = com.jlees.mibudget.ui.common.rememberChunkedCount(listState, shown.size, reset = Triple(q, state.tab, state.sort))
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // until its data is in: the page's skeleton (the same one the Library shows while it opens), not a "$0.00"
            if (state.loading) { item(key = "skeleton") { com.jlees.mibudget.ui.common.SubscriptionsSkeleton() }; return@LazyColumn }
            item(key = "summary") { SummaryCard(state) }

            if (state.remindersOn && !permission.granted && state.liveCount > 0) item(key = "notif") {
                com.jlees.mibudget.ui.common.FormBanner(
                    Sym.NotificationsActive, "Renewal Reminders", "Allow notifications to get them before each renewal.",
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp), action = "Allow", onAction = permission::request,
                )
            }

            // Free trials that are over: they're being charged now. One card each, until you decide.
            items(state.trialsEnded, key = { "trial-ended-" + it.id }) { s ->
                val ended = s.trialEndDate
                com.jlees.mibudget.ui.common.FormBanner(
                    Sym.Warning,
                    if (ended == LocalDate.now()) "${s.name}'s Free Trial Ends Today" else "${s.name}'s Free Trial Has Ended",
                    (if (ended != null && ended != LocalDate.now()) "Ended ${ended.format(MediumDate)}. " else "") +
                        "You're now being charged ${Money.display(s.amountCents, hidden)}${s.cycle.shortSuffix}.",
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp), warning = true,
                    action = "Keep It", onAction = { vm.keepAfterTrial(s.id) },
                    // cancelling needs a stop date and maybe a refund note: the editor handles that
                    secondary = "Cancel It…" to { onOpen(s.id) },
                )
            }

            if (state.trialsEndingSoon.isNotEmpty()) item(key = "trials") {
                com.jlees.mibudget.ui.common.FormBanner(
                    Sym.HourglassBottom, "Free Trial Ending Soon",
                    state.trialsEndingSoon.joinToString { it.name + " (" + (it.trialEndDate?.format(MediumDate) ?: "") + ")" },
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp), warning = true,
                )
            }

            // Silent price changes noticed from recent receipts, texts, or statement imports.
            items(state.priceChanges, key = { "price-change-" + it.subscription.id }) { ch ->
                val sign = if (ch.isIncrease) "+" else "−"
                val yrImpact = Money.display(kotlin.math.abs(ch.yearlyDeltaCents), hidden)
                com.jlees.mibudget.ui.common.FormBanner(
                    if (ch.isIncrease) Sym.TrendingUp else Sym.TrendingDown,
                    "${ch.subscription.name} Price Changed",
                    "Recent charge was ${Money.display(ch.observedCents, hidden)} instead of ${Money.display(ch.subscription.amountCents, hidden)} ($sign$yrImpact/yr).",
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    warning = ch.isIncrease,
                    action = "Update Price",
                    onAction = { onOpen(ch.subscription.id) },
                )
            }

            // Recurring charges detected automatically from purchase history.
            items(state.recurringSuggestions, key = { "recurring-" + it.merchantKey }) { cand ->
                com.jlees.mibudget.ui.common.FormBanner(
                    Sym.AutoAwesome,
                    "Possible Subscription · ${cand.displayMerchant}",
                    "Looks ${cand.cycle.label.lowercase()} (${Money.display(cand.typicalAmountCents, hidden)}${cand.cycle.shortSuffix}) · seen ${cand.occurrences} times.",
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    action = "Track",
                    onAction = { vm.prepareTrackRecurring(cand); onTrackCandidate() },
                    secondary = "Dismiss" to { vm.dismissRecurring(cand.merchantKey) },
                )
            }

            if (state.upcoming.isNotEmpty()) {
                item(key = "upcoming-title") {
                    com.jlees.mibudget.ui.common.FormHeading("Coming Up", Modifier.padding(start = 12.dp, bottom = 10.dp))
                }
                item(key = "upcoming") { UpcomingRow(state.upcoming, state, onOpen) }
            }

            item(key = "tabs") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SubTab.entries.forEach { t ->
                        com.jlees.mibudget.ui.common.MiChip("${t.label} ${state.counts[t] ?: 0}", state.tab == t) { vm.tab.value = t }
                    }
                }
            }

            if (!state.loading && shown.isEmpty()) item(key = "empty") {
                com.jlees.mibudget.ui.common.EmptyLine(Sym.Subscriptions, if (state.tab == SubTab.ACTIVE) "No Subscriptions Yet" else "Nothing Here")
            }
            // (rows move when they reorder, but don't fade in: the whole list fading in on the first open is work while
            // the page slides in)
            items(shown.take(count), key = { it.id }) { s ->
                SubscriptionRow(s, s.categoryId?.let { state.tree.byId[it] }, onClick = { onOpen(s.id) }, modifier = Modifier.animateItem(fadeInSpec = null))
            }
        }
    }
}

/** What subscriptions come to, at the top of the page, as the one number a page is about. */
@Composable
private fun SummaryCard(state: SubscriptionsUiState) {
    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
    com.jlees.mibudget.ui.common.FormHero(
        Sym.Subscriptions, "Per Month", Money.display(state.monthlyTotal, hidden),
        "${Money.display(state.yearlyTotal, hidden)} per year · ${state.liveCount} active", Modifier.padding(horizontal = 20.dp),
    )
}

/**
 * Fixed-size cards in a plain horizontal list: every card is always shown whole (no squeezing
 * like the M3 carousel does while scrolling), and each carries the full set of details.
 */
@Composable
private fun UpcomingRow(items: List<SubscriptionEntity>, state: SubscriptionsUiState, onOpen: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(items, key = { it.id }) { s ->
            val cat = s.categoryId?.let { state.tree.byId[it] }
            com.jlees.mibudget.ui.common.MiCard(Modifier.width(176.dp).height(184.dp), onClick = { onOpen(s.id) }) {
                Column(Modifier.fillMaxSize().padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ItemIcon(s.brandKey, s.name, cat, size = 40.dp)
                        Spacer(Modifier.weight(1f))
                        if (s.status == SubscriptionStatus.TRIAL) {
                            // a status badge: its colour at 16% behind bold text in the colour
                            Text(
                                "Trial", color = MaterialTheme.colorScheme.tertiary, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(s.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
                    Text(
                        Money.display(s.amountCents, hidden) + s.cycle.shortSuffix,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        dueLabel(s.nextDueDate).replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        s.nextDueDate.format(MediumDate) + (cat?.let { " · " + it.name } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SubscriptionRow(s: SubscriptionEntity, cat: com.jlees.mibudget.data.db.CategoryEntity?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val inactive = s.status == SubscriptionStatus.PAUSED || s.status == SubscriptionStatus.CANCELLED
    val cs = MaterialTheme.colorScheme
    val status = when (s.status) {
        SubscriptionStatus.PAUSED -> "Paused"
        SubscriptionStatus.CANCELLED -> "Cancelled"
        SubscriptionStatus.TRIAL -> s.trialEndDate.let { end ->
            when {
                end == null -> "Free trial"
                !end.isAfter(LocalDate.now()) -> "Trial ended ${end.format(MediumDate)} · now paid"
                else -> "Trial until ${end.format(MediumDate)}"
            }
        }
        SubscriptionStatus.ACTIVE -> dueLabel(s.nextDueDate)
    }
    // a mi. list row: the logo, the name over "renews in 3 days · Streaming", the price at the end
    MiListRow(
        title = s.name,
        lead = buildAnnotatedString {
            withStyle(SpanStyle(color = when {
                Renewals.trialEnded(s, LocalDate.now()) -> cs.error
                s.status == SubscriptionStatus.TRIAL -> cs.tertiary
                else -> cs.primary
            })) { append(status) }
        },
        details = androidx.compose.ui.text.AnnotatedString(cat?.name ?: ""),
        leading = { ItemIcon(s.brandKey, s.name, cat) },
        modifier = modifier,
        onClick = onClick,
        dim = inactive,
        trailing = {
            val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
            Column(horizontalAlignment = Alignment.End) {
                Text(Money.display(s.amountCents, hidden) + s.cycle.shortSuffix, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                if (s.cycle.unit != com.jlees.mibudget.domain.CycleUnit.MONTH || s.cycle.count != 1) {
                    Text("≈ ${Money.display(s.monthlyCents, hidden)}/mo", color = cs.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (s.autoLog && !inactive) Icon(Sym.Autorenew, "Logged automatically", Modifier.size(14.dp), tint = cs.primary)
            }
        },
    )
}
