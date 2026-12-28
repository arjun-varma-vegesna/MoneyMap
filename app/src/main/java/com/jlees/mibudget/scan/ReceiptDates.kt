// Finding dates on a receipt or screenshot: every way they're written (ISO, US or day-first numbers, month names, with
// or without a year), and what each one is (the purchase, the next billing date, a trial's end) from the words near it.
package com.jlees.mibudget.scan

import java.time.LocalDate

enum class DateTag { NONE, PURCHASE, NEXT_BILLING, TRIAL_END }
data class DateHit(val date: LocalDate, val tag: DateTag, val line: Int, val hasYear: Boolean = true)

/** [dayFirst]: read "03/04" as 3 April (the phone's locale writes the day first). */
internal class ReceiptDates(private val dayFirst: Boolean) {

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    // Whole month names or their abbreviations only: "MARKET 10" isn't March 10, nor "Decaf 2" Dec 2.
    private val monthAlt = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?"
    private val isoDate = Regex("""\b(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})\b""")
    private val usDate = Regex("""\b(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{2}|\d{4})\b""")
    private val monthFirst = Regex("""\b$monthAlt[\s\-]+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{2}|\d{4})\b""", RegexOption.IGNORE_CASE)
    private val dayFirstName = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?[\s\-]+$monthAlt[,\s\-]+(\d{2}|\d{4})\b""", RegexOption.IGNORE_CASE)
    private val monthNoYear = Regex("""\b$monthAlt\s+(\d{1,2})(?:st|nd|rd|th)?\b(?!,?\s*\d{2,4})""", RegexOption.IGNORE_CASE)

    private fun month(name: String): Int = months.indexOf(name.lowercase().take(3)) + 1

    private fun fullYear(y: Int): Int = if (y < 100) 2000 + y else y

    private fun safeDate(y: Int, m: Int, d: Int): LocalDate? =
        if (y in 2000..2100 && m in 1..12 && d in 1..31) runCatching { LocalDate.of(y, m, d) }.getOrNull() else null

    /** Dates on a line, each with whether it spelled out its year. [upcoming]: true for next-billing / trial-end lines. */
    private fun datesWithYearIn(line: String, today: LocalDate, upcoming: Boolean): List<Pair<LocalDate, Boolean>> {
        val out = ArrayList<Pair<LocalDate, Boolean>>()
        isoDate.findAll(line).forEach { m ->
            safeDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let { out += it to true }
        }
        usDate.findAll(line).forEach { m ->
            val y = fullYear(m.groupValues[3].toInt())
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            // The phone's order first (03/10 = Oct 3 in the UK, Mar 10 in the US). For purchase dates (not upcoming
            // renewals/trials), one in the future can't be a past purchase, so the past reading wins.
            val usual = if (dayFirst) safeDate(y, b, a) else safeDate(y, a, b)
            val other = if (dayFirst) safeDate(y, a, b) else safeDate(y, b, a)
            val pick = when {
                usual == null -> other
                other == null || other == usual -> usual
                !upcoming && usual.isAfter(today.plusDays(1)) && !other.isAfter(today.plusDays(1)) -> other
                upcoming && usual.isBefore(today) && !other.isBefore(today) -> other
                else -> usual
            }
            pick?.let { out += it to true }
        }
        monthFirst.findAll(line).forEach { m ->
            safeDate(fullYear(m.groupValues[3].toInt()), month(m.groupValues[1]), m.groupValues[2].toInt())?.let { out += it to true }
        }
        dayFirstName.findAll(line).forEach { m ->
            safeDate(fullYear(m.groupValues[3].toInt()), month(m.groupValues[2]), m.groupValues[1].toInt())?.let { out += it to true }
        }
        if (out.isEmpty()) monthNoYear.findAll(line).forEach { m ->
            val mo = month(m.groupValues[1])
            val d = m.groupValues[2].toInt()
            // Handle Feb 29 when today.year isn't a leap year by checking the adjacent year in the right direction.
            val candidate = safeDate(today.year, mo, d)
                ?: if (mo == 2 && d == 29) {
                    if (upcoming) safeDate(today.year + 1, mo, d) else safeDate(today.year - 1, mo, d)
                } else null
            candidate?.let { out += it to false }
        }
        return out
    }

    private val nextBillingWords = listOf("next billing", "next payment", "next charge", "renews", "renewal", "will be charged", "next bill", "billing date", "auto-renew", "until")
    private val trialWords = listOf("trial ends", "trial end", "free until", "trial expires", "free trial")
    private val purchaseWords = listOf("order date", "date:", "purchased", "placed on", "transaction date", "invoice date", "paid on", "date ")

    internal fun findDates(lines: List<String>, today: LocalDate): List<DateHit> {
        val out = ArrayList<DateHit>()
        lines.forEachIndexed { i, raw ->
            val l = raw.lowercase()
            val context = l + " " + (if (i > 0) lines[i - 1].lowercase() else "")
            val tag = when {
                trialWords.any { ReceiptParser.hasWord(l, it) } -> DateTag.TRIAL_END
                nextBillingWords.any { ReceiptParser.hasWord(l, it) } -> DateTag.NEXT_BILLING
                purchaseWords.any { ReceiptParser.hasWord(context, it) } -> DateTag.PURCHASE
                else -> DateTag.NONE
            }
            val upcoming = tag == DateTag.NEXT_BILLING || tag == DateTag.TRIAL_END
            val ds = datesWithYearIn(raw, today, upcoming)
            if (ds.isEmpty()) return@forEachIndexed
            ds.forEach { (d, hasYear) ->
                val fixed = when {
                    hasYear -> d
                    // "Renews Jan 5" seen in December is next year…
                    upcoming && d.isBefore(today) -> d.plusYears(1)
                    // …and "Dec 28" on a receipt scanned on Jan 2 was last year.
                    !upcoming && d.isAfter(today.plusDays(1)) -> d.minusYears(1)
                    else -> d
                }
                out += DateHit(fixed, tag, i, hasYear)
            }
        }
        return out
    }
}
