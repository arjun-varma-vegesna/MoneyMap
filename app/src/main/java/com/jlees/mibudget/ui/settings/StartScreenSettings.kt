// Settings › Start Screen: the month's chart, and an optional clock and date above it.
package com.jlees.mibudget.ui.settings

import com.jlees.mibudget.data.ChartType
import com.jlees.mibudget.data.ClockStyle
import com.jlees.mibudget.data.DatePlacement
import com.jlees.mibudget.data.HomeCard
import com.jlees.mibudget.ui.common.ConnectedIconChoice
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.components.chartIcon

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
        SettingsRow("Clock", "time 12 24 hour") {
            ChoiceItem(Sym.History, "Clock", null, ClockStyle.entries.map { it to it.label }, s.clock) { v -> c.set { it.copy(clock = v) } }
        },
        SettingsRow("Date", "today day above below") {
            ChoiceItem(Sym.CalendarToday, "Date", null, DatePlacement.entries.map { it to it.label }, s.date) { v -> c.set { it.copy(date = v) } }
        },
        SettingsHeading("Homepage Cards"),
        *HomeCard.entries.map { card ->
            val visible = card !in s.hiddenHomeCards
            val icon = when (card) {
                HomeCard.MONTHLY_SUMMARY -> Sym.BarChart
                HomeCard.PAYMENT_MODES -> Sym.CreditCard
                HomeCard.RENEWALS -> Sym.Autorenew
                HomeCard.BUDGETS -> Sym.Savings
                HomeCard.WEEK -> Sym.CalendarMonth
                HomeCard.INCOME -> Sym.AccountBalanceWallet
                HomeCard.LOANS -> Sym.AccountBalance
                HomeCard.BORROWS -> Sym.Groups
            }
            SettingsRow(card.label, "hide show home homepage card shortcut ${card.label.lowercase()}") {
                SwitchItem(icon, card.label, if (visible) "Shown on homepage" else "Hidden from homepage", visible) { on ->
                    c.set { cur ->
                        val next = if (on) cur.hiddenHomeCards - card else cur.hiddenHomeCards + card
                        cur.copy(hiddenHomeCards = next)
                    }
                }
            }
        }.toTypedArray(),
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
