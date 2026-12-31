// Settings › Start Screen: the month's chart, and an optional clock and date above it.
package com.jlees.mibudget.ui.settings

import com.jlees.mibudget.data.ChartType
import com.jlees.mibudget.data.ClockStyle
import com.jlees.mibudget.data.DatePlacement
import com.jlees.mibudget.data.HomeCard
import com.jlees.mibudget.ui.common.ConnectedIconChoice
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.components.chartIcon
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp

fun startScreenSection(c: SettingsCtx): SettingsSection {
    val s = c.s
    return SettingsSection("home", "Start Screen", Sym.Home, "How the start screen appears", listOf(
        SettingsRow("Chart", "donut pie rings bars trend graph spending") {
            // five choices: icon-only, the chosen one shows its name
            Item(Sym.DonutLarge, "Chart", "How this month's spending is drawn", below = {
                ConnectedIconChoice(ChartType.entries.map { Triple(it, it.label, chartIcon(it)) }, s.chartType) { t -> c.set { it.copy(chartType = t) } }
            })
        },
        SettingsRow("Total", "amount spent this month money sum above below chart swap order graph") {
            ChoiceItem(Sym.Payments, "Total", "Where the amount spent sits, above or below the chart", com.jlees.mibudget.data.TotalPlacement.entries.map { it to it.label }, s.totalPlacement) { v -> c.set { it.copy(totalPlacement = v) } }
        },
        SettingsHeading("Homepage Cards"),
        *run {
            val ordered = s.resolvedHomeCardOrder()
            ordered.mapIndexed { idx, card ->
                val visible = card !in s.hiddenHomeCards
                val icon = when (card) {
                    HomeCard.AI_TIPS -> Sym.Lightbulb
                    HomeCard.MONTHLY_SUMMARY -> Sym.BarChart
                    HomeCard.PAYMENT_MODES -> Sym.CreditCard
                    HomeCard.RENEWALS -> Sym.Autorenew
                    HomeCard.BUDGETS -> Sym.Savings
                    HomeCard.WEEK -> Sym.CalendarMonth
                    HomeCard.INCOME -> Sym.AccountBalanceWallet
                    HomeCard.LOANS -> Sym.AccountBalance
                    HomeCard.BORROWS -> Sym.Groups
                }
                SettingsRow(card.label, "hide show order move reorder arrange home homepage card shortcut ${card.label.lowercase()}") {
                    Item(
                        icon = icon,
                        title = card.label,
                        subtitle = if (visible) "Position ${idx + 1} · Shown on homepage" else "Hidden from homepage",
                        onClick = {
                            c.set { cur ->
                                val next = if (visible) cur.hiddenHomeCards + card else cur.hiddenHomeCards - card
                                cur.copy(hiddenHomeCards = next)
                            }
                        },
                        trailing = {
                            com.jlees.mibudget.ui.common.MiSwitch(
                                checked = visible,
                                onChange = { on ->
                                    c.set { cur ->
                                        val next = if (on) cur.hiddenHomeCards - card else cur.hiddenHomeCards + card
                                        cur.copy(hiddenHomeCards = next)
                                    }
                                },
                            )
                        },
                        below = {
                            androidx.compose.foundation.layout.Row(
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.OutlinedButton(
                                    onClick = {
                                        if (idx > 0) c.set { cur ->
                                            val list = cur.resolvedHomeCardOrder().toMutableList()
                                            val moved = list.removeAt(idx)
                                            list.add(idx - 1, moved)
                                            cur.copy(homeCardOrder = list)
                                        }
                                    },
                                    enabled = idx > 0,
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = androidx.compose.ui.Modifier.height(32.dp),
                                ) {
                                    androidx.compose.material3.Icon(Sym.ArrowUpward, null, androidx.compose.ui.Modifier.size(16.dp))
                                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.width(4.dp))
                                    androidx.compose.material3.Text("Move Up", style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                                }
                                androidx.compose.material3.OutlinedButton(
                                    onClick = {
                                        if (idx < ordered.lastIndex) c.set { cur ->
                                            val list = cur.resolvedHomeCardOrder().toMutableList()
                                            val moved = list.removeAt(idx)
                                            list.add(idx + 1, moved)
                                            cur.copy(homeCardOrder = list)
                                        }
                                    },
                                    enabled = idx < ordered.lastIndex,
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = androidx.compose.ui.Modifier.height(32.dp),
                                ) {
                                    androidx.compose.material3.Icon(Sym.KeyboardArrowDown, null, androidx.compose.ui.Modifier.size(16.dp))
                                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.width(4.dp))
                                    androidx.compose.material3.Text("Move Down", style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                                }
                            }
                        },
                    )
                }
            }.toTypedArray()
        },
        SettingsHeading("Bottom-Left Menu Tabs"),
        *com.jlees.mibudget.ui.navigation.LibraryPage.chips.map { page ->
            val visible = page.name !in s.hiddenLibraryTabs
            SettingsRow("Show ${page.label}", "hide tab menu library ${page.label.lowercase()}") {
                SwitchItem(page.icon, page.label, if (visible) "Shown in bottom-left menu" else "Hidden from bottom-left menu", visible) { on ->
                    c.set { cur ->
                        val next = if (on) cur.hiddenLibraryTabs - page.name else cur.hiddenLibraryTabs + page.name
                        // Always keep at least one tab visible
                        if (next.size >= com.jlees.mibudget.ui.navigation.LibraryPage.chips.size) cur else cur.copy(hiddenLibraryTabs = next)
                    }
                }
            }
        }.toTypedArray(),
    ))
}
