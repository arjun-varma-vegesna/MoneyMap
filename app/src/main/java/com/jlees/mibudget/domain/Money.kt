package com.jlees.mibudget.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * All money is stored as Long minor units (cents) to avoid floating point drift, and every amount is written out here:
 * in the currency picked in Settings › Budgeting › Currency ([currencyCode], USD unless changed), in the phone's own
 * way of writing numbers (1,234.50 or 1.234,50; the symbol before or after).
 */
object Money {
    /** The chosen currency (ISO code). Set from the settings as they load and change (SettingsRepository). */
    @Volatile var currencyCode: String = "USD"

    /** Privacy mode: whether UI screens should mask monetary figures (Settings › Privacy & Security › Hide Amounts). */
    @Volatile var hideAmounts: Boolean = false

    const val MASK = "••••"

    /** Formats [cents] for display on screen, respecting [masked] (Privacy Mode). */
    fun display(cents: Long, masked: Boolean = hideAmounts): String = if (masked) MASK else format(cents)

    /** Compact display ("$1.2k"), respecting [masked] (Privacy Mode). */
    fun displayCompact(cents: Long, masked: Boolean = hideAmounts): String = if (masked) MASK else formatCompact(cents)

    // NumberFormat is slow to create and not thread-safe: one per thread, rebuilt if the currency or language changes.
    private val formatters = ThreadLocal<Pair<String, NumberFormat>>()

    private fun formatter(): NumberFormat {
        val locale = Locale.getDefault()
        val key = "$currencyCode/$locale"
        formatters.get()?.let { (k, f) -> if (k == key) return f }
        val f = formatterFor(runCatching { Currency.getInstance(currencyCode) }.getOrDefault(Currency.getInstance("USD")))
        formatters.set(key to f)
        return f
    }

    private fun formatterFor(c: Currency): NumberFormat = NumberFormat.getCurrencyInstance(Locale.getDefault()).apply {
        currency = c
        // the currency's own decimals (none for yen, nor for the rupiah, whose cents aren't used): setting the
        // currency doesn't always change them
        val digits = Currencies.fractionDigits(c.currencyCode)
        minimumFractionDigits = digits; maximumFractionDigits = digits
        roundingMode = RoundingMode.HALF_UP // ¥1,234.50 is ¥1,235, as everywhere else here
    }

    /** Digits after the decimal point in the chosen currency (2 for dollars, 0 for yen). */
    private val fractionDigits: Int get() = formatter().maximumFractionDigits

    /** The chosen currency is written without cents (the rupiah, the yen): amounts are whole, "15.000" is 15,000. */
    val wholeAmounts: Boolean get() = fractionDigits == 0

    /** The chosen currency's symbol, as the phone writes it ("$", "€", "£"). */
    fun symbol(): String = formatter().currency?.getSymbol(Locale.getDefault()) ?: currencyCode

    fun format(cents: Long): String = formatter().format(BigDecimal.valueOf(cents, 2))

    /** [cents] in another currency [code], as a text from abroad said it ("₹1,299.00" beside its converted amount). */
    fun formatIn(cents: Long, code: String): String =
        runCatching { Currency.getInstance(code) }.getOrNull()?.let { formatterFor(it).format(BigDecimal.valueOf(cents, 2)) }
            ?: "${BigDecimal.valueOf(cents, 2).toPlainString()} $code"

    /** "$1.2k" style for chart labels and tight spaces. Rounds to the nearest whole unit (or 0.1k / 0.1M). */
    fun formatCompact(cents: Long): String {
        val abs = BigDecimal.valueOf(cents, 2).abs()
        val sign = if (cents < 0) "-" else ""
        return when {
            abs >= BigDecimal(999_950) -> sign + symbol() + trim(abs.divide(BigDecimal(1_000_000))) + "M"
            abs >= BigDecimal(10_000) -> sign + symbol() + trim(abs.divide(BigDecimal(1_000))) + "k"
            abs >= BigDecimal(100) -> (formatter().clone() as NumberFormat).apply { minimumFractionDigits = 0; maximumFractionDigits = 0 }
                .format(abs.setScale(0, RoundingMode.HALF_UP).let { if (cents < 0) it.negate() else it })
            else -> format(cents)
        }
    }

    private fun trim(v: BigDecimal): String = v.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    /** Plain editable text for an amount field: 1234.5 -> "1234.50" (a whole number in a currency without cents). */
    fun toInput(cents: Long): String =
        BigDecimal.valueOf(cents, 2).let { if (fractionDigits == 0) it.setScale(0, RoundingMode.HALF_UP) else it }.toPlainString()

    /** An amount field's placeholder: "0.00" (or "0" without cents). */
    fun zeroInput(): String = if (fractionDigits == 0) "0" else "0.00"

    private val minusSigns = "-−–"

    // built once: parse runs for every amount on a receipt and every cell of a statement
    private val leadingMinus = Regex("""^[^0-9(]*[-−–]\s*(?=[0-9.,])""")
    private val trailingMinus = Regex("""\d[-−–]\s*[^0-9]*$""")
    private val parenNegative = Regex("""^[^0-9]*\([^)]*\d[^)]*\)[^0-9]*$""")
    private val separatedNumbers = Regex("""\d[^\d]*[A-Za-z][^\d]*\d""")
    private val groupingSpaces = Regex("""(?<=\d)[\s\u00A0\u202F'’](?=\d{3}\b)""")
    private val prefixSeparator = Regex("""(?<=[A-Za-z])[.,]""")
    private val notNumber = Regex("[^0-9.,]")

    /**
     * Parses typed or scanned text into an exact [BigDecimal] in major units without rounding to 2 decimals.
     * Used by the currency converter (which handles 0- and 3-decimal currencies) and by [parse].
     */
    fun parseDecimal(text: String, wholeAmounts: Boolean = false, maxWholeDigits: Int = 15): BigDecimal? {
        var t = text.trim()
        if (t.isEmpty()) return null
        val negative = leadingMinus.containsMatchIn(t) ||
            parenNegative.matches(t) ||
            trailingMinus.containsMatchIn(t)
        // Grouping spaces / apostrophes between digits ("1 234,56", "1'234.56").
        t = t.replace(groupingSpaces, "")
        // Reject strings with unrelated numbers separated by words ("2 items $5.00").
        if (separatedNumbers.containsMatchIn(t)) return null
        // a separator right after letters ends a prefix ("Rs.500", "Rp.15.000"); one before the digits is a decimal (".50")
        t = t.replace(prefixSeparator, " ")
        t = t.replace(notNumber, "")
        if (t.isEmpty() || t.none { it.isDigit() }) return null
        val lastDot = t.lastIndexOf('.')
        val lastComma = t.lastIndexOf(',')
        val decimalAt = when {
            lastDot >= 0 && lastComma >= 0 -> maxOf(lastDot, lastComma)
            lastComma >= 0 -> {
                val after = t.length - lastComma - 1
                if (after in 1..2) lastComma else -1 // "4,5" / "12,50" vs "1,234"
            }
            lastDot >= 0 -> {
                val after = t.length - lastDot - 1
                // Several dots with three digits at the end ("1.234.567") are grouping, not decimals.
                if (t.count { it == '.' } > 1 && after == 3) -1 else lastDot
            }
            else -> -1
        }.let { at -> if (wholeAmounts && at > 0 && t.length - at - 1 == 3) -1 else at }
        val whole = (if (decimalAt >= 0) t.substring(0, decimalAt) else t).filter { it.isDigit() }.trimStart('0')
        val frac = if (decimalAt >= 0) t.substring(decimalAt + 1).filter { it.isDigit() } else ""
        if (whole.length > maxWholeDigits) return null
        val bd = "${whole.ifEmpty { "0" }}.${frac.ifEmpty { "0" }}".toBigDecimalOrNull() ?: return null
        return if (negative) bd.negate() else bd
    }

    /**
     * Parses typed or scanned text into cents. Understands:
     * - "$1,234.56", "1234", "12.5", "12,50" / "4,5" (decimal comma), "1.234,56" and "1 234,56"
     *   (European grouping), "1'234.56" (Swiss): when both "." and "," appear, the last one is the
     *   decimal point; a lone "," followed by 1–2 digits is a decimal comma, by 3 digits a thousands
     *   separator ("1,234" = 1234);
     * - negatives: "-5", "−5", "$-5", "₹-5", "EUR -5", "(5.00)", and a trailing minus ("5.00-", "5.00- EUR");
     * - [wholeAmounts] (the chosen currency has no cents in use, as the rupiah or yen): a "." or "," followed by exactly
     *   three digits (after at least one digit) is a thousands separator, so "15.000" and "15,000" are both fifteen thousand;
     * - a separator right after letters belongs to a prefix ("Rs.500", "Rp.15.000"), never a decimal point; one
     *   before the digits otherwise is (".50" is fifty cents).
     * Returns null if no number can be read (or it's absurdly large).
     */
    fun parse(text: String, wholeAmounts: Boolean = fractionDigits == 0): Long? {
        val bd = parseDecimal(text, wholeAmounts = wholeAmounts, maxWholeDigits = 13) ?: return null
        return runCatching { bd.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact() }.getOrNull()
    }
}

/** A count in words, the one way every screen writes it: "1 purchase", "3 purchases" ([word] in the singular). */
fun plural(n: Int, word: String, many: String = word + "s"): String = "$n ${if (n == 1) word else many}"
