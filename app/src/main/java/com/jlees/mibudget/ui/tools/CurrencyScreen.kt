package com.jlees.mibudget.ui.tools

import com.jlees.mibudget.ui.common.scrollingPage
import com.jlees.mibudget.ui.common.Sym
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import com.jlees.mibudget.ui.common.FormBanner
import com.jlees.mibudget.ui.common.FormGroup
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.FormNote
import com.jlees.mibudget.ui.common.LabeledField
import com.jlees.mibudget.ui.common.fieldShape
import com.jlees.mibudget.ui.components.DetailRow
import com.jlees.mibudget.ui.settings.segment

import android.text.format.DateUtils
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.ui.AppViewModels
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Currency

private fun currencyName(code: String): String = runCatching { Currency.getInstance(code).displayName }.getOrDefault(code)

/** Just the number ("1,234.50") — the currency code is already on the button next to it. */
private fun formatMoney(amount: BigDecimal, code: String): String {
    val digits = runCatching { Currency.getInstance(code).defaultFractionDigits }.getOrDefault(2).let { if (it < 0) 2 else it }
    return NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
        isGroupingUsed = true
    }.format(amount)
}

/** Rates like 0.000123 need more digits than 1.13. */
private fun formatRate(r: Double): String = when {
    !r.isFinite() || r <= 0.0 -> "—"
    r >= 100 -> String.format("%,.2f", r)
    r >= 1 -> String.format("%.4f", r)
    else -> String.format("%.6f", r).trimEnd('0').trimEnd('.', ',')
}

/** Currency converter using daily central-bank rates (saved for offline use). */
@Composable
fun CurrencyScreen(onBack: () -> Unit, vm: CurrencyViewModel = viewModel(factory = AppViewModels.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    // Which side the picker is choosing for: "from", "to" or null (closed).
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    // Parse with the source currency's decimal precision (independent of the app's budget currency).
    val amount = com.jlees.mibudget.domain.Money.parseDecimal(
        s.amount,
        wholeAmounts = com.jlees.mibudget.domain.Currencies.fractionDigits(s.from) == 0,
    )
    val converted = amount?.let { s.table?.convert(it, s.from, s.to) }
    val rate = s.table?.rate(s.from, s.to)
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    var copied by remember(converted, s.to) { mutableStateOf(false) }

    com.jlees.mibudget.ui.common.MiScaffold(
        title = "Currency Converter",
        onBack = onBack,
        actions = {
                    if (s.loading) CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                    else if (s.hasPack) IconButton(onClick = { vm.refresh() }) { Icon(Sym.Refresh, "Update rates") }
                },
    ) { padding ->
        // laid out as mi.'s other pages: headed blocks of Settings-style rows
        Column(
            Modifier.fillMaxSize().scrollingPage(padding, rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // built-in rates age: suggest the daily update pack, as Settings' setup card
            if (!s.hasPack && s.table != null) FormBanner(
                Sym.Schedule, "Built-In Rates", staleText(s), action = "Turn On", onAction = { if (!s.loading) vm.refresh() },
            )

            FormHeading("Convert")
            FormGroup {
                // what you have: its currency (tap to change) as the row's circle, the amount typed in
                LabeledField(
                    label = currencyName(s.from), value = s.amount, onChange = vm::setAmount, placeholder = "0", large = true,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                    leading = { CurrencyTile(s.from) { picking = "from" } },
                )
                com.jlees.mibudget.ui.common.FormAction(Sym.SwapVert, "Swap Currencies") { vm.swap() }
                // what it comes to, in full (it wraps rather than being cut off), selectable or copied with the button
                val result = converted?.let { formatMoney(it, s.to) }
                val cs = MaterialTheme.colorScheme
                Row(
                    Modifier.fillMaxWidth().clip(fieldShape()).background(cs.surfaceContainerHighest).heightIn(min = 64.dp)
                        .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CurrencyTile(s.to) { picking = "to" }
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(currencyName(s.to), color = cs.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
                        SelectionContainer {
                            Text(
                                result ?: "—", color = cs.onSurface, fontWeight = FontWeight.ExtraBold, softWrap = true,
                                fontSize = when { (result?.length ?: 0) <= 12 -> 26.sp; (result?.length ?: 0) <= 18 -> 21.sp; else -> 17.sp },
                            )
                        }
                    }
                    if (result != null) IconButton(onClick = {
                        // Plain digits with a "." (e.g. 1234.56), whatever the phone's number style.
                        val digits = runCatching { Currency.getInstance(s.to).defaultFractionDigits }.getOrDefault(2).let { if (it < 0) 2 else it }
                        clipboard.setText(AnnotatedString(converted.setScale(digits, java.math.RoundingMode.HALF_UP).toPlainString()))
                        copied = true
                    }) { Icon(if (copied) Sym.Check else Sym.ContentCopy, "Copy result", tint = cs.onSurfaceVariant) }
                }
            }

            if (rate != null) {
                FormHeading("Rate")
                FormGroup {
                    DetailRow(Sym.CurrencyExchange, "1 ${s.from}", "${formatRate(rate)} ${s.to}")
                    DetailRow(Sym.SwapVert, "1 ${s.to}", "${formatRate(1 / rate)} ${s.from}")
                }
            } else if (s.table != null) {
                Text("No rate for this pair.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }

            val table = s.table
            val rateDate = table?.date?.let { com.jlees.mibudget.ui.settings.fxDate(it) }
            FormNote(
                when {
                    table == null -> "Loading rates…"
                    s.hasPack -> "Rates from $rateDate (updated ${DateUtils.getRelativeTimeSpanString(s.fetchedAt ?: 0L).toString().lowercase()}; " +
                        "updates daily when you're online). Reference rates from central banks via Frankfurter. Your bank or card may charge a different rate."
                    else -> "Built-in rates from $rateDate. For current rates, add the daily update pack in Settings › Tools. " +
                        "Your bank or card may charge a different rate."
                },
            )
            s.error?.let { err ->
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Sym.CloudOff, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(if (table != null) "$err. Showing saved rates." else err, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
        }
    }

    picking?.let { side ->
        CurrencyPicker(
            codes = s.table?.currencies ?: listOf("EUR", "USD", "GBP", "JPY", "CAD", "AUD"),
            selected = if (side == "from") s.from else s.to,
            onPick = { code -> if (side == "from") vm.setFrom(code) else vm.setTo(code); picking = null },
            onDismiss = { picking = null },
        )
    }
}

/** A currency as a row's circle: its code in the 40dp tonal circle; tapping it opens the list of currencies. */
@Composable
private fun CurrencyTile(code: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(cs.secondaryContainer)
            .clickable(onClickLabel = "Change currency", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(code, color = cs.onSecondaryContainer, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
}

/**
 * Full-screen currency list with search. (A plain dialog rather than a bottom sheet: flinging
 * hard to the end of a list inside a sheet made the sheet and list fight and bounce.)
 */
@Composable
private fun CurrencyPicker(codes: List<String>, selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(codes, query) {
        val q = query.trim().lowercase()
        codes.map { it to currencyName(it) }
            .filter { (code, name) -> q.isEmpty() || code.lowercase().contains(q) || name.lowercase().contains(q) }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // a mi. page: its header with the close button, a search field, then the currencies as one segmented block
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                com.jlees.mibudget.ui.common.SheetHeader("Choose a Currency", onBack = null, onClose = onDismiss)
                com.jlees.mibudget.ui.common.ClearableField(value = query, onChange = { query = it }, placeholder = "Search currencies", leading = { Icon(Sym.Search, null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp), singleLine = true)
                val cs = MaterialTheme.colorScheme
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp)) {
                    itemsIndexed(shown, key = { _, c -> c.first }) { i, (code, name) ->
                        val chosen = code == selected
                        Row(
                            Modifier.segment(i, shown.size).clickable { onPick(code) }.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(40.dp).clip(CircleShape).background(if (chosen) cs.primaryContainer else cs.secondaryContainer), contentAlignment = Alignment.Center) {
                                if (chosen) Icon(Sym.Check, null, Modifier.size(22.dp), tint = cs.onPrimaryContainer)
                                else Text(code, color = cs.onSecondaryContainer, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                                Text(name, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(code, color = cs.onSurfaceVariant, fontSize = 13.sp)
                            }
                            Text(runCatching { Currency.getInstance(code).symbol }.getOrDefault(""), color = cs.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/** "Using built-in rates from Oct 2, 2026 (40 days old), so conversions may be slightly off." */
private fun staleText(s: CurrencyState): String {
    val date = com.jlees.mibudget.data.isoDate(s.table?.date)
    val days = date?.let { java.time.temporal.ChronoUnit.DAYS.between(it, LocalDate.now()) }
    val age = when {
        days == null -> ""
        days <= 0 -> " (today)"
        days == 1L -> " (1 day old)"
        else -> " ($days days old)"
    }
    val shown = date?.format(com.jlees.mibudget.ui.components.MediumDate) ?: "an earlier date"
    return "Using built-in rates from $shown$age, so conversions may be slightly off."
}
