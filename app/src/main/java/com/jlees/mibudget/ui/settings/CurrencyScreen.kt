// Settings › Budgeting › Currency: every currency mi. Budget can show amounts in, the one in use first, then A–Z, found
// by name, code or symbol from the search Pill.
package com.jlees.mibudget.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.domain.Currencies
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.common.Sym
import java.util.Currency
import java.util.Locale

/** One currency on the page, as the phone writes it. */
private data class CurrencyEntry(val code: String, val name: String, val symbol: String)

@Composable
fun CurrencyScreen(onBack: () -> Unit, vm: SettingsViewModel = viewModel(factory = AppViewModels.Factory)) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val current = settings.currency
    // names and symbols in the phone's language; a code this phone's Android can't format isn't offered
    val entries = remember {
        val locale = Locale.getDefault()
        Currencies.ALL.mapNotNull { code ->
            runCatching { Currency.getInstance(code) }.getOrNull()?.let { CurrencyEntry(code, it.getDisplayName(locale), it.getSymbol(locale)) }
        }.sortedBy { it.name.lowercase(locale) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    com.jlees.mibudget.ui.common.MiScaffold(
        title = "Currency",
        onBack = onBack,
        pill = com.jlees.mibudget.ui.common.PillSpec("Search Currencies", onTap = {}, query = query, onQuery = { query = it }),
    ) { padding ->
        val shown = entries.filter { Currencies.matches(it.code, it.name, it.symbol, query) }
        val inUse = shown.firstOrNull { it.code == current }
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (shown.isEmpty()) item { com.jlees.mibudget.ui.common.EmptyLine(Sym.SearchOff, "No Matches") }
            if (inUse != null && query.isBlank()) {
                item(key = "in-use-h") { Heading("In Use") }
                item(key = "in-use") { CurrencyRow(inUse, selected = true) { onBack() } }
                item(key = "all-h") { Heading("All Currencies") }
            }
            items(shown, key = { it.code }) { e ->
                CurrencyRow(e, selected = e.code == current) { vm.update { it.copy(currency = e.code) }; onBack() }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(
    text, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.Bold,
)

/** A currency as a list row: its symbol in the leading tile, its name, and its code; the one in use is ticked. */
@Composable
private fun CurrencyRow(e: CurrencyEntry, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.jlees.mibudget.ui.common.MiListRow(
        title = e.name,
        lead = AnnotatedString(e.code),
        details = AnnotatedString(if (e.symbol != e.code) e.symbol else ""),
        leading = {
            Box(Modifier.size(44.dp).clip(CircleShape).background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                if (selected) Icon(Sym.Check, null, tint = cs.onPrimaryContainer)
                else Text(e.symbol.take(3), color = cs.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Clip)
            }
        },
        onClick = onClick,
        selected = selected,
    )
}
