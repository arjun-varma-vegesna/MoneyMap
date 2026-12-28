package com.jlees.mibudget.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jlees.mibudget.ui.common.MiScaffold
import com.jlees.mibudget.ui.common.Notices
import com.jlees.mibudget.ui.common.Sym
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

@Composable
fun CalculatorScreen(onBack: () -> Unit) {
    var expression by rememberSaveable { mutableStateOf("") }
    var lastResult by rememberSaveable { mutableStateOf("0") }
    val clipboard = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme

    val livePreview = evalExpression(expression)

    fun press(key: String) {
        when (key) {
            "C" -> {
                expression = ""
                lastResult = "0"
            }
            "⌫" -> {
                if (expression.isNotEmpty()) expression = expression.dropLast(1)
            }
            "=" -> {
                val res = evalExpression(expression)
                if (res != null) {
                    lastResult = res
                    expression = res
                }
            }
            "+", "−", "×", "÷" -> {
                if (expression.isEmpty()) {
                    if (lastResult != "0") expression = lastResult + key
                } else if (expression.last() in charArrayOf('+', '−', '×', '÷')) {
                    expression = expression.dropLast(1) + key
                } else {
                    expression += key
                }
            }
            "%" -> {
                val res = evalExpression(expression)
                if (res != null) {
                    val bd = res.toBigDecimalOrNull()?.divide(BigDecimal(100), MathContext.DECIMAL64)
                    if (bd != null) {
                        val s = formatCalcNumber(bd)
                        expression = s
                        lastResult = s
                    }
                }
            }
            "." -> {
                val tail = expression.takeLastWhile { it.isDigit() || it == '.' }
                if ('.' !in tail) {
                    expression += if (tail.isEmpty()) "0." else "."
                }
            }
            else -> {
                if (expression.length < 40) expression += key
            }
        }
    }

    MiScaffold(
        title = "Calculator",
        onBack = onBack,
        actions = {
            IconButton(onClick = {
                val toCopy = livePreview ?: lastResult
                clipboard.setText(AnnotatedString(toCopy))
                Notices.show("Copied $toCopy")
            }) {
                Icon(Sym.ContentCopy, "Copy result")
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding(), start = 20.dp, end = 20.dp, bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.Bottom,
        ) {
            // Display area
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = expression.ifEmpty { "0" },
                    color = cs.onSurface,
                    fontSize = if (expression.length > 14) 32.sp else 44.sp,
                    lineHeight = if (expression.length > 14) 38.sp else 52.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (livePreview != null && livePreview != expression) "= $livePreview" else "",
                    color = cs.primary,
                    fontSize = 24.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Keypad
            val rows = listOf(
                listOf("C", "⌫", "%", "÷"),
                listOf("7", "8", "9", "×"),
                listOf("4", "5", "6", "−"),
                listOf("1", "2", "3", "+"),
                listOf("00", "0", ".", "="),
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { key ->
                            val (bg, fg) = when (key) {
                                "=" -> cs.primary to cs.onPrimary
                                "C" -> cs.errorContainer to cs.onErrorContainer
                                "⌫", "%", "÷", "×", "−", "+" -> cs.secondaryContainer to cs.onSecondaryContainer
                                else -> cs.surfaceContainerHighest to cs.onSurface
                            }
                            CalcKey(key, bg, fg, Modifier.weight(1f)) { press(key) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalcKey(label: String, bg: Color, fg: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(64.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = fg, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

/** Pure expression evaluator supporting +, −, ×, ÷ with standard precedence. */
internal fun evalExpression(raw: String): String? {
    val s = raw.trim().trimEnd('+', '−', '×', '÷', '.')
    if (s.isEmpty()) return null
    val tokens = ArrayList<String>()
    var i = 0
    while (i < s.length) {
        val ch = s[i]
        when {
            ch.isDigit() || ch == '.' -> {
                val start = i
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                tokens += s.substring(start, i)
            }
            ch == '−' && (tokens.isEmpty() || tokens.last() in listOf("+", "−", "×", "÷")) -> {
                // Unary minus
                i++
                val start = i
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                if (start == i) return null
                tokens += "-" + s.substring(start, i)
            }
            ch in charArrayOf('+', '−', '×', '÷') -> {
                tokens += ch.toString()
                i++
            }
            else -> return null
        }
    }
    if (tokens.isEmpty() || tokens.size % 2 == 0) return null

    // Pass 1: × and ÷
    val mulDiv = ArrayList<Any>()
    var cur = tokens[0].toBigDecimalOrNull() ?: return null
    var idx = 1
    while (idx < tokens.size) {
        val op = tokens[idx]
        val rhs = tokens[idx + 1].toBigDecimalOrNull() ?: return null
        when (op) {
            "×" -> cur = cur.multiply(rhs, MathContext.DECIMAL64)
            "÷" -> {
                if (rhs.compareTo(BigDecimal.ZERO) == 0) return null
                cur = cur.divide(rhs, 10, RoundingMode.HALF_UP)
            }
            else -> {
                mulDiv += cur
                mulDiv += op
                cur = rhs
            }
        }
        idx += 2
    }
    mulDiv += cur

    // Pass 2: + and −
    var total = mulDiv[0] as BigDecimal
    idx = 1
    while (idx < mulDiv.size) {
        val op = mulDiv[idx] as String
        val rhs = mulDiv[idx + 1] as BigDecimal
        total = if (op == "+") total.add(rhs) else total.subtract(rhs)
        idx += 2
    }
    return formatCalcNumber(total)
}

private fun formatCalcNumber(n: BigDecimal): String {
    val scaled = n.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros()
    return if (scaled.compareTo(BigDecimal.ZERO) == 0) "0" else scaled.toPlainString()
}
