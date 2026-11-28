package com.jlees.mibudget.ui.tools

import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.settings.LinkItem
import com.jlees.mibudget.ui.settings.segment

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The Tools page (☰ → Tools): handy money calculators that don't touch your budget. */
@Composable
fun ToolsScreen(onCheckSplit: () -> Unit, onTipCalculator: () -> Unit, onCurrency: () -> Unit) {
    com.jlees.mibudget.ui.common.MiScaffold(
        title = "Tools",
    ) { padding ->
        val q = (com.jlees.mibudget.ui.common.LocalSheetQuery.current ?: "").trim()
        val tools = listOf(
            Triple(Sym.CallSplit, "Check Splitter", "Scan the bill and split it evenly, by custom amounts, or item by item, with tip sharing.") to onCheckSplit,
            Triple(Sym.Percent, "Tip Calculator", "Work out the tip as a percentage or an amount, before or after tax.") to onTipCalculator,
            Triple(Sym.CurrencyExchange, "Currency Converter", "Convert between currencies with daily rates, saved for when you're offline.") to onCurrency,
        ).filter { (t, _) -> q.isEmpty() || t.second.contains(q, ignoreCase = true) || t.third.contains(q, ignoreCase = true) }
        // one Settings-style block of rows; the list scrolls on behind the Pill, the room for it goes at the end
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = padding.calculateTopPadding()).padding(horizontal = 20.dp),
        ) {
            if (tools.isEmpty()) com.jlees.mibudget.ui.common.EmptyLine(Sym.SearchOff, "No Matches")
            tools.forEachIndexed { i, (t, open) ->
                Box(Modifier.segment(i, tools.size)) { LinkItem(t.first, t.second, t.third, onClick = open) }
            }
            Spacer(Modifier.height(padding.calculateBottomPadding()))
        }
    }
}
