package com.jlees.mibudget.ui.tools

import com.jlees.mibudget.ui.common.scrollingPage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.TipMath
import com.jlees.mibudget.ui.common.ChipChoice
import com.jlees.mibudget.ui.common.FormGroup
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.FormNote
import com.jlees.mibudget.ui.common.FormRow
import com.jlees.mibudget.ui.common.LabeledField
import com.jlees.mibudget.ui.common.SwitchField
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.components.AmountField
import kotlin.math.roundToInt

private val Shortcuts = listOf(10, 15, 18, 20, 22, 25)

/**
 * Tip calculator (just the tip — splitting is the check splitter's job). The tip can be typed
 * as a percentage or a dollar amount; whichever you type, the other follows. Rounds up to the cent.
 */
@Composable
fun TipCalculatorScreen(onBack: () -> Unit) {
    var bill by rememberSaveable { mutableStateOf("") }
    var tax by rememberSaveable { mutableStateOf("") }
    var afterTax by rememberSaveable { mutableStateOf(false) }
    var percentText by rememberSaveable { mutableStateOf("20") }
    var tipText by rememberSaveable { mutableStateOf("") }
    // Which tip box you typed in last; the other one is calculated from it.
    var percentIsSource by rememberSaveable { mutableStateOf(true) }

    val billCents = Money.parse(bill) ?: 0L
    val taxCents = if (afterTax) Money.parse(tax) ?: 0L else 0L
    val base = TipMath.base(billCents, taxCents, afterTax)

    fun percentValue(): Double = percentText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 1000.0) ?: 0.0

    /** Recalculate the box you're not typing in. */
    fun sync(newBase: Long = base) {
        if (percentIsSource) {
            tipText = if (newBase > 0) Money.toInput(TipMath.tipFromPercent(newBase, percentValue())) else ""
        } else {
            val tip = Money.parse(tipText) ?: 0L
            percentText = if (newBase > 0) TipMath.formatPercent(TipMath.percentFromTip(newBase, tip)) else percentText
        }
    }

    fun setPercent(p: String) {
        percentText = p
        percentIsSource = true
        sync()
    }

    val tipCents = if (percentIsSource) TipMath.tipFromPercent(base, percentValue()) else Money.parse(tipText) ?: 0L
    val total = billCents + taxCents + tipCents

    com.jlees.mibudget.ui.common.MiScaffold(
        title = "Tip Calculator",
        onBack = onBack,
    ) { padding ->
        // laid out as mi.'s other pages: the answer on top, then headed blocks of Settings-style rows
        Column(
            Modifier.fillMaxSize().scrollingPage(padding, rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // the answer first: it updates as you type
            com.jlees.mibudget.ui.common.FormHero(
                Sym.Percent, "Tip", Money.format(tipCents),
                "${TipMath.formatPercent(if (percentIsSource) percentValue() else TipMath.percentFromTip(base, tipCents))}% · " +
                    "Total ${if (afterTax) "with tax" else "before tax"} ${Money.format(total)}",
            )

            FormHeading("Bill")
            FormGroup {
                AmountField(
                    bill, { bill = it; sync(TipMath.base(Money.parse(it) ?: 0L, taxCents, afterTax)) }, Modifier.fillMaxWidth(),
                    label = "Bill Total", large = false, icon = Sym.Receipt,
                )
                SwitchField(
                    "Tip After Tax", afterTax, { on ->
                        afterTax = on
                        sync(TipMath.base(billCents, if (on) Money.parse(tax) ?: 0L else 0L, on))
                    },
                    subtitle = if (afterTax) "The tip is worked out on the bill plus tax" else "The tip is worked out on the bill before tax",
                    icon = Sym.ReceiptLong,
                )
                if (afterTax) AmountField(
                    tax, { tax = it; sync(TipMath.base(billCents, Money.parse(it) ?: 0L, true)) }, Modifier.fillMaxWidth(),
                    label = "Tax", large = false, icon = Sym.AccountBalance,
                )
            }

            FormHeading("Tip")
            FormGroup {
                LabeledField(
                    label = "Percent", value = percentText, onChange = { v -> setPercent(v.filter { it.isDigit() || it == '.' || it == ',' }.take(6)) },
                    modifier = Modifier.fillMaxWidth(), keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, suffix = "%",
                    icon = Sym.Percent,
                )
                AmountField(
                    tipText, { v -> tipText = v; percentIsSource = false; sync() }, Modifier.fillMaxWidth(),
                    label = "Amount", large = false, icon = Sym.Payments,
                )
                FormRow(Sym.Tune, "Quick Picks", "Slide, or tap a common tip") {
                    Column {
                        Slider(
                            value = percentValue().toFloat().coerceIn(1f, 50f),
                            onValueChange = { setPercent(it.roundToInt().toString()) },
                            valueRange = 1f..50f,
                            steps = 48,
                        )
                        ChipChoice(
                            Shortcuts.map { it to "$it%" },
                            selected = Shortcuts.firstOrNull { percentIsSource && percentValue() == it.toDouble() },
                            onPick = { setPercent(it.toString()) },
                        )
                    }
                }
            }
            FormNote("The tip is rounded up to the cent. Splitting with friends? Use the check splitter.")
        }
    }
}
