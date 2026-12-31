// The start screen's top and its list parts: the clock and date, the title with its period, quick filters, the uncategorized nudge and the day headers.
package com.jlees.mibudget.ui.purchases

import androidx.compose.ui.semantics.Role

import com.jlees.mibudget.ui.common.Sym

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.unit.sp

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.domain.DatePreset
import com.jlees.mibudget.domain.Money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle

/**
 * The start screen's top: the month (or range) as a big title (tap it for other ranges; swipe the Pill for the next
 * month), filters, and Settings.
 */
@Composable
internal fun HomeHeader(
    title: String,
    preset: DatePreset,
    onPreset: (DatePreset) -> Unit,
    hideAmounts: Boolean = false,
    onToggleHideAmounts: (() -> Unit)? = null,
) {
    var menu by rememberSaveable { mutableStateOf(false) }
    ClockAndDate()
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.clip(CircleShape).clickable(onClickLabel = "Change dates") { menu = true }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Icon(Sym.ArrowDropDown, null)
            }
            com.jlees.mibudget.ui.common.MiMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DatePreset.entries.forEach { p ->
                    DropdownMenuItem(
                        text = { Text(if (p == DatePreset.CUSTOM) "Custom Range…" else p.label) },
                        trailingIcon = { if (p == preset) Icon(Sym.Check, null) },
                        onClick = { menu = false; onPreset(p) },
                    )
                }
            }
        }
        if (onToggleHideAmounts != null) {
            androidx.compose.material3.IconButton(onClick = onToggleHideAmounts) {
                Icon(
                    Sym.VisibilityOff,
                    contentDescription = if (hideAmounts) "Show amounts" else "Hide amounts",
                    tint = if (hideAmounts) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                )
            }
        }
    }
}

@Composable
internal fun QuickFilterRow(
    state: PurchasesUiState,
    /** The start screen picks dates with its title instead. */
    showDate: Boolean = true,
    onPreset: (DatePreset) -> Unit,
    onPickCategory: () -> Unit,
    onClearCategory: (String) -> Unit,
    onClearUncategorized: () -> Unit,
    onClearAll: () -> Unit,
) {
    val f = state.filter
    var presetMenu by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showDate) Column {
            com.jlees.mibudget.ui.common.MiChip(f.datePreset.label, false, leading = Sym.DateRange, role = Role.Button) { presetMenu = true }
            com.jlees.mibudget.ui.common.MiMenu(expanded = presetMenu, onDismissRequest = { presetMenu = false }) {
                DatePreset.entries.forEach { p ->
                    DropdownMenuItem(text = { Text(p.label) }, onClick = { presetMenu = false; onPreset(p) })
                }
            }
        }
        f.categoryIds.forEach { id ->
            val c = state.tree.byId[id]
            // a chosen category: tap to take it off (the ✕ says so)
            com.jlees.mibudget.ui.common.MiChip(c?.name ?: "Deleted Category", false, leading = Sym.Close, role = Role.Button, onClickLabel = "Remove") { onClearCategory(id) }
        }
        if (f.uncategorizedOnly) com.jlees.mibudget.ui.common.MiChip("Uncategorized", false, leading = Sym.Close, role = Role.Button, onClickLabel = "Remove", onClick = onClearUncategorized)
        com.jlees.mibudget.ui.common.MiChip(if (f.categoryIds.isEmpty()) "Category" else "Add Category", false, leading = Sym.Folder, role = Role.Button, onClick = onPickCategory)
        if (state.canClear) TextButton(onClick = onClearAll) { Text("Clear All") }
    }
}

@Composable
internal fun UncategorizedNudge(count: Int, onReview: () -> Unit) {
    // as Settings' setup card: something to do once, with its button
    com.jlees.mibudget.ui.common.FormBanner(
        Sym.Lightbulb, "Needs a Category",
        "${com.jlees.mibudget.domain.plural(count, "purchase")} ${if (count == 1) "needs" else "need"} a category so budgets stay right.",
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp), action = "Review", onAction = onReview,
    )
}

@Composable
internal fun DayHeader(date: LocalDate, total: Long, background: androidx.compose.ui.graphics.Color) {
    val label = com.jlees.mibudget.ui.components.dayLabel(date)
    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
    Row(
        // as mi. Browser's list headers: 20 in, 10 above and below, 14sp bold onSurfaceVariant
        Modifier.fillMaxWidth().background(background).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(Money.display(total, hidden), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** Start Screen › Clock and Date: the date (16sp semibold) and the clock (72sp bold), 15 apart, starting near the top. */
@Composable
private fun ClockAndDate() {
    // Clock & Date disabled on the start screen
    return
    val s = com.jlees.mibudget.ui.common.LocalSettings.current
    if (s.clock == com.jlees.mibudget.data.ClockStyle.NONE && s.date == com.jlees.mibudget.data.DatePlacement.NONE) return
    var now by remember { mutableStateOf(java.time.LocalDateTime.now()) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = java.time.LocalDateTime.now()
                kotlinx.coroutines.delay(60_000L - System.currentTimeMillis() % 60_000L)
            }
        }
    }
    val date: @Composable () -> Unit = {
        Text(now.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d")), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
    Column(Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(15.dp)) {
        if (s.date == com.jlees.mibudget.data.DatePlacement.ABOVE) date()
        if (s.clock != com.jlees.mibudget.data.ClockStyle.NONE) Text(
            now.format(java.time.format.DateTimeFormatter.ofPattern(if (s.clock == com.jlees.mibudget.data.ClockStyle.H24) "HH:mm" else "h:mm")),
            color = MaterialTheme.colorScheme.onSurface, fontSize = 72.sp, fontWeight = FontWeight.Bold,
        )
        if (s.date == com.jlees.mibudget.data.DatePlacement.BELOW) date()
    }
}
