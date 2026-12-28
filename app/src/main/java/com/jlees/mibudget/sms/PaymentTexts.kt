// Reading bank and UPI payment texts: which messages are payments, how much, to whom, from which card or account, and
// when. Pure rules (no Android), tested on real-world formats (PaymentTextsTest); what they can't place may be asked
// of Gemini Nano (PaymentTextAi). Nothing here stores or sends anything.
package com.jlees.mibudget.sms

import com.jlees.mibudget.domain.Currencies
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.scan.unshouted
import java.time.LocalDate

/**
 * A payment found in a text. [out]: money that left (a purchase); otherwise money that came in (only ever offered as a
 * refund of an earlier purchase). [last4]: the card or account it names. [currency]: the ISO code it was written in,
 * when it says. [originalCents]: set once [amountCents] was converted from [currency] into the budget's currency
 * ([PaymentTextRules.inBudgetCurrency]). [byAi]: read by Gemini Nano rather than the rules (the list marks those).
 */
data class PaymentText(
    val amountCents: Long,
    val out: Boolean,
    val merchant: String?,
    val last4: String?,
    val bank: String?,
    val date: LocalDate,
    val currency: String? = null,
    val byAi: Boolean = false,
    val originalCents: Long? = null,
)

object PaymentTextRules {
    // ---- what isn't a payment, whatever amounts it mentions
    private val notPayment = Regex(
        """\b(otp|one[ -]time password|verification code|security code|use code|3d[- ]?secure|is your code|do not share|don'?t share|""" +
            """declined|failed|unsuccessful|insufficient funds|could not be processed|""" +
            """will be (?:auto[- ]?)?debited|to be debited|scheduled for debit|due (on|date|by)|is due|reminder|requested|has requested|collect request|""" +
            """pre-?approved|eligible for|loan offer|apply now|cashback of up to|win|won|lucky|""" +
            // paying off a card isn't spending: "Payment of Rs 2000 received on your credit card", "Thank you for your payment"
            """payment (?:of [^.]{0,30})?received|received (?:a |your )?payment|thank you for (?:your|the) payment)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val outWords = Regex("""\b(debited|debit(?!\s+card)|spent|paid|sent|purchase|purchased|withdrawn|withdrawal|charged|charge of|plat[aă]|compra|achat|zahlung)\b""", RegexOption.IGNORE_CASE)
    /** Words that say a payment happened but not which way ("Txn of INR 500 credited" is money in): out only when nothing says in. */
    private val eitherWords = Regex("""\b(transaction|txn|payment of|tranzac[tț]ie)\b""", RegexOption.IGNORE_CASE)
    private val inWords = Regex("""\b(credited|received|refund|refunded|deposited|reversed|reversal)\b""", RegexOption.IGNORE_CASE)
    private val refundWords = Regex("""\b(refund|refunded|reversed|reversal)\b""", RegexOption.IGNORE_CASE)

    // ---- amounts: a currency before or after the number ("Rs.500.00", "₹1,250", "$12.40", "45,00 RON", "€8,50")
    private const val CUR = """rs\.?|inr|₹|usd|us\$|\$|£|gbp|€|eur|rp\.?|idr|ron|lei|aud|a\$|cad|c\$|sgd|s\$|aed|sar|myr|rm|php|₱|thb|฿|jpy|¥|krw|₩|ngn|₦|kes|ksh|zar|chf|sek|nok|dkk|pln|zł|czk|huf|try|₺|brl|r\$|mxn|cop|clp|ars|pkr|bdt|৳|vnd|₫"""
    private const val NUM = """(?:\d{1,3}(?:,\d{3})+|\d{1,3}(?:\.\d{3})+|\d{1,2}(?:,\d{2})*,\d{3}|\d+)(?:[.,]\d{1,2})?"""
    private val amountBefore = Regex("""(?i)(?<![a-z])($CUR)\s?\.?\s?-?($NUM)(?![\d.,])""")
    private val amountAfter = Regex("""(?i)(?<![\d,.])($NUM)\s?($CUR|rupees)(?![a-z])""")
    /** SBI-style "debited by 120.0" with no currency at all. */
    private val amountBare = Regex("""(?i)\b(?:debited|credited|paid|spent)\s+(?:by|for|with|of)\s+(rs\.?|inr|₹)?\s?($NUM)""")
    /** Amounts right after these are balances or limits, not the payment. */
    private val notTheAmount = Regex("""(?i)(avl\.?|avail(able)?|bal(ance)?|lmt|limit|total due|min(imum)? due|outstanding)(?:\s+(?:of|is|now|as\s+on\s+\S+)){0,3}\W{0,4}$""")

    // ---- the card or account ("A/c XX1234", "card ending in 1234", "Card 1234", "a/c *1234", "AC X1234")
    private val last4Regex = Regex("""(?i)\b(?:a/?c|acct|account|card|ac)\b\.?(?:\s+(?:no\.?|number|ending(?:\s+in)?))?(?:\s*[:.])?\s*[x*•·#X]*\s?(\d{3,4})\b|\bending(?:\s+in)?\s+[x*•·#]*(\d{4})\b""")

    // ---- dates ("01-12-26", "01/12/2026", "01-Dec-26", "01Dec26", "2026-12-01", "Dec 1, 2026", "1 Dec 2026")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val dmyNum = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{2}|\d{4})\b""")
    private val ymd = Regex("""\b(\d{4})-(\d{2})-(\d{2})""")
    private val dMonY = Regex("""(?i)\b(\d{1,2})[- ]?(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[- ,]?(\d{2}|\d{4})\b""")
    /** US alerts often leave the year out: "on 12/01". */
    private val noYear = Regex("""(?i)\bon (\d{1,2})/(\d{1,2})\b(?![/\d])""") // "on" first: "call us 24/7" isn't a date
    private val monDY = Regex("""(?i)\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.? (\d{1,2}),? (\d{4})\b""")

    // ---- who was paid, most specific first
    private val merchantPatterns = listOf(
        Regex("""(?i)\bto\s+(?:vpa\s+)?([a-z0-9._\-]{2,})@[a-z]+"""),                              // to VPA swiggy@icici, to uber@axisbank
        Regex("""(?i)\b(?:by|from)\s+(?:vpa\s+)?([a-z0-9._\-]{2,})@[a-z]+"""),                      // credits: by VPA swiggy@icici
        Regex("""(?i)\bUPI/(?:P2[MA]|DR|CR)/\d+/([A-Za-z][\w .&'\-]{1,30}?)(?:/|\s+not\b|\s{2}|$)"""), // UPI/P2M/433212345678/NETFLIX
        Regex("""(?i)\b(?:refund|refunded|reversal)\s+(?:from|by)\s+([A-Za-z][\w .&'*\-]{1,30}?)(?=\s+(?:on|for|ref|to|via)\b|[.,;](?=\s|$)|\n|$)"""), // as refund from AMAZON
        Regex(""";\s*([A-Za-z][\w .&'\-]{1,30}?)\s+credited\b"""),                                  // ICICI: …; SWIGGY credited
        Regex("""(?i)\btrf to\s+([A-Za-z][\w .&'\-]{1,30}?)(?=\s+ref|\s+on\b|[.\n]|$)"""),          // SBI: trf to ZOMATO Refno
        Regex("""(?i)\b(?:paid|sent)\s+(?:rs\.?|inr|₹)?\s?[\d,.]+\s+to\s+([A-Za-z][\w .&'\-]{1,30}?)(?=\s+(?:from|on|via|using|ref)\b|[.\n]|$)"""),
        Regex("""(?i)\bwith\s+([A-Z][\w .&'*\-]{1,30}?)\s+on\b"""),                                 // Chase: transaction with STARBUCKS on
        Regex("""(?i)\b(?:at|la|chez|bei)\s+([A-Za-z][\w .&'*\-]{1,30}?)(?=\s+(?:on|was|with|using|for|via|in|cu)\b|[.,;](?=\s|$)|\n|$)"""), // at AMAZON on, la KAUFLAND, at NETFLIX.COM was
        Regex("""\bon\s+([A-Z][A-Z0-9 .&'*\-]{1,30}?)(?=[.,;](?=\s|$)|\n|\s+avl\b|$)"""),                    // ICICI card: on AMAZON.
        Regex("""(?i)\nto\s+([A-Za-z][\w .&'\-]{1,30})\s*\n"""),                                   // HDFC: "To SWIGGY" on its own line
        Regex("""(?i)\bto\s+([A-Za-z][\w .&'\-]{1,30}?)(?=\s+(?:on|from|via|using|ref|upi)\b|[.\n]|$)"""),
    )
    /** Words a "merchant" candidate can't be: the bank, the account, the person. */
    private val notMerchant = Regex("""(?i)^(your|you|the|a|an|card|a/?c|acct|account|bank|upi|vpa|ref|on|self|mobile|beneficiary|pos|atm)\b|\bbank\b|\bcard\b|\ba/?c\b""")
    private val monthDay = Regex("""(?i)^(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?\s+\d{1,2}$""")
    private val rupeeCurrencies = setOf("INR", "PKR", "LKR", "NPR", "MUR", "SCR")

    // ---- banks, by sender ID ("VM-HDFCBK", "AX-ICICIB", "JD-SBIUPI") or by name in the text
    private val banks = listOf(
        "HDFC" to "HDFC", "ICICI" to "ICICI", "SBI" to "SBI", "AXIS" to "Axis", "KOTAK" to "Kotak", "PAYTM" to "Paytm",
        "PHONPE" to "PhonePe", "PHONEPE" to "PhonePe", "YESBNK" to "Yes Bank", "YES BANK" to "Yes Bank", "IDFC" to "IDFC",
        "INDUS" to "IndusInd", "PNB" to "PNB", "BOBTXN" to "Bank of Baroda", "BARODA" to "Bank of Baroda", "CANARA" to "Canara",
        "UNIONB" to "Union Bank", "FEDBNK" to "Federal Bank", "FEDERAL" to "Federal Bank", "AUBANK" to "AU Bank", "RBL" to "RBL",
        "AMEX" to "Amex", "AMERICAN EXPRESS" to "Amex", "CHASE" to "Chase", "BANK OF AMERICA" to "Bank of America", "BOFA" to "Bank of America",
        "CAPITAL ONE" to "Capital One", "CITI" to "Citi", "WELLS FARGO" to "Wells Fargo", "DISCOVER" to "Discover", "US BANK" to "US Bank",
        "BARCLAYS" to "Barclays", "MONZO" to "Monzo", "REVOLUT" to "Revolut", "HSBC" to "HSBC", "LLOYDS" to "Lloyds", "NATWEST" to "NatWest",
        "SANTANDER" to "Santander", "STARLING" to "Starling", "N26" to "N26", "ING" to "ING", "BCR" to "BCR", "BRD" to "BRD",
        "BANCA TRANSILVANIA" to "Banca Transilvania", "BT24" to "Banca Transilvania", "RAIFFEISEN" to "Raiffeisen", "BCA" to "BCA",
        "MANDIRI" to "Mandiri", "BNI" to "BNI", "BRI" to "BRI",
    )

    /** The banks' names as whole words, for texts whose sender doesn't say (built once: every payment text is checked). */
    private val bankNames = banks.filter { it.first.length >= 4 }.map { (key, name) -> Regex("""\b${Regex.escape(key)}\b""") to name }
    private val spaces = Regex("""\s+""")

    /** A payment text read from [sender]'s [body], received on [received]; null when it isn't one. */
    fun read(sender: String, body: String, received: LocalDate): PaymentText? {
        if (notPayment.containsMatchIn(body)) return null
        val outAt = outWords.find(body)?.range?.first ?: eitherWords.find(body)?.range?.first?.takeIf { !inWords.containsMatchIn(body) }
        val inAt = inWords.find(body)?.range?.first
        if (outAt == null && inAt == null) return null
        // Explicit refunds/reversals are always money in, even if the sentence mentions "your purchase" or "charge of".
        // Otherwise whichever direction word comes first decides ("A/c debited …; SWIGGY credited" is money out).
        val out = when {
            refundWords.containsMatchIn(body) -> false
            inAt == null -> true
            outAt == null -> false
            else -> outAt < inAt
        }
        val (cents, currency) = amountOf(body) ?: return null
        if (cents <= 0) return null
        return PaymentText(
            amountCents = cents, out = out, merchant = merchantOf(body), last4 = last4Of(body),
            bank = bankOf(sender, body), date = dateOf(body, received) ?: received, currency = currency,
        )
    }

    /** True when a text mentions money and a payment word, even if the rules couldn't read it (worth asking Gemini Nano). */
    fun looksLikePayment(body: String): Boolean =
        !notPayment.containsMatchIn(body) && (outWords.containsMatchIn(body) || inWords.containsMatchIn(body) || eitherWords.containsMatchIn(body)) &&
            (amountBefore.containsMatchIn(body) || amountAfter.containsMatchIn(body))

    internal fun amountOf(body: String): Pair<Long, String?>? {
        val hits = buildList {
            amountBefore.findAll(body).forEach { add(Triple(it.range.first, it.groupValues[2], it.groupValues[1])) }
            amountAfter.findAll(body).forEach { add(Triple(it.range.first, it.groupValues[1], it.groupValues[2])) }
            amountBare.findAll(body).forEach { add(Triple(it.range.first, it.groupValues[2], it.groupValues[1])) }
        }.sortedBy { it.first }
        for ((at, number, cur) in hits) {
            if (notTheAmount.containsMatchIn(body.substring(maxOf(0, at - 40), at))) continue
            val code = currencyCode(cur)
            val whole = code?.let { Currencies.fractionDigits(it) == 0 } ?: Money.wholeAmounts
            val cents = Money.parse(number.replace(" ", "").replace("'", ""), wholeAmounts = whole) ?: continue
            return kotlin.math.abs(cents) to code
        }
        return null
    }

    private fun currencyCode(token: String): String? = when (token.lowercase().trimEnd('.')) {
        // "Rs" / "rupees" belongs to the user's own rupee currency if they budget in PKR/LKR/NPR/MUR/SCR, else INR.
        "rs", "rupees" -> Money.currencyCode.takeIf { it in rupeeCurrencies } ?: "INR"
        "inr", "₹" -> "INR"; "usd", "us$" -> "USD"; // a bare "$" is whichever dollar the budget is in
        "£", "gbp" -> "GBP"; "€", "eur" -> "EUR"
        "rp", "idr" -> "IDR"; "ron", "lei" -> "RON"; "aud", "a$" -> "AUD"; "cad", "c$" -> "CAD"; "sgd", "s$" -> "SGD"
        "aed" -> "AED"; "sar" -> "SAR"; "myr", "rm" -> "MYR"; "php", "₱" -> "PHP"; "thb", "฿" -> "THB"
        "jpy" -> "JPY"; "¥" -> if (Money.currencyCode == "CNY") "CNY" else "JPY"
        "krw", "₩" -> "KRW"; "ngn", "₦" -> "NGN"; "kes", "ksh" -> "KES"; "zar" -> "ZAR"; "chf" -> "CHF"; "sek" -> "SEK"
        "nok" -> "NOK"; "dkk" -> "DKK"; "pln", "zł" -> "PLN"; "czk" -> "CZK"; "huf" -> "HUF"; "try", "₺" -> "TRY"
        "brl", "r$" -> "BRL"; "mxn" -> "MXN"; "cop" -> "COP"; "clp" -> "CLP"; "ars" -> "ARS"; "pkr" -> "PKR"
        "bdt", "৳" -> "BDT"; "vnd", "₫" -> "VND"
        else -> null
    }

    internal fun merchantOf(body: String): String? {
        for (p in merchantPatterns) {
            for (m in p.findAll(body)) {
                val raw = m.groupValues[1].trim().trim('.', ',', '-', '*', ' ')
                if (raw.length < 2 || notMerchant.containsMatchIn(raw) || (raw.any { it.isDigit() } && raw.count { it.isLetter() } < 3)) continue
                if (dMonY.matches(raw) || monthDay.matches(raw) || raw.lowercase() in months) continue
                return tidy(raw)
            }
        }
        return null
    }

    /** "STARBUCKS" → "Starbucks", "swiggy.in" → "Swiggy.in", "zomato_order" → "Zomato Order"; mixed case kept. */
    private fun tidy(raw: String): String {
        return raw.replace('_', ' ').replace(spaces, " ").trim().unshouted()
    }

    internal fun last4Of(body: String): String? =
        last4Regex.findAll(body).firstNotNullOfOrNull { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).takeIf { it.isNotEmpty() } }

    internal fun bankOf(sender: String, body: String): String? {
        val s = sender.uppercase().substringAfter('-')
        banks.firstOrNull { (key, _) ->
            if (key.length >= 4) s.contains(key)
            else s.startsWith(key)
        }?.let { return it.second }
        val b = body.uppercase()
        return bankNames.firstOrNull { (re, _) -> re.containsMatchIn(b) }?.second
    }

    /** The date the text names, if it's believable (within 60 days before or 1 after [received]); else null. */
    internal fun dateOf(body: String, received: LocalDate): LocalDate? {
        fun year(y: String) = if (y.length == 2) 2000 + y.toInt() else y.toInt()
        fun believable(d: LocalDate?) = d != null && !d.isBefore(received.minusDays(60)) && !d.isAfter(received.plusDays(1))
        val candidates = buildList {
            ymd.findAll(body).forEach { m -> add(runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()) }
            dMonY.findAll(body).forEach { m -> add(runCatching { LocalDate.of(year(m.groupValues[3]), months.indexOf(m.groupValues[2].lowercase()) + 1, m.groupValues[1].toInt()) }.getOrNull()) }
            monDY.findAll(body).forEach { m -> add(runCatching { LocalDate.of(m.groupValues[3].toInt(), months.indexOf(m.groupValues[1].lowercase()) + 1, m.groupValues[2].toInt()) }.getOrNull()) }
            // numbers: day first (India, UK, Europe), then month first (US)
            var foundFullNum = false
            dmyNum.findAll(body).forEach { m ->
                val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt(); val y = year(m.groupValues[3])
                val d1 = runCatching { LocalDate.of(y, b, a) }.getOrNull()
                val d2 = runCatching { LocalDate.of(y, a, b) }.getOrNull()
                if (believable(d1) || believable(d2)) foundFullNum = true
                add(d1); add(d2)
            }
            // no year: this year's (or last year's, for a December text read in January), either way round
            if (!foundFullNum) noYear.findAll(body).forEach { m ->
                val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
                for (y in listOf(received.year, received.year - 1)) {
                    add(runCatching { LocalDate.of(y, a, b) }.getOrNull())
                    add(runCatching { LocalDate.of(y, b, a) }.getOrNull())
                }
            }
        }.filterNotNull()
        return candidates.firstOrNull(::believable)
    }

    /**
     * [t] in the budget's currency [home]: a text written in another currency (a card used abroad, a ₹ text on a phone
     * budgeting in dollars) is converted at [rate] (how many [home] one of its currency buys), keeping what it said in
     * [PaymentText.originalCents]. Left as it is when it's already [home], says no currency, or there's no rate.
     */
    fun inBudgetCurrency(t: PaymentText, home: String, rate: (String) -> Double?): PaymentText {
        val from = t.currency?.takeIf { it != home } ?: return t
        val r = rate(from)?.takeIf { it.isFinite() && it > 0.0 } ?: return t
        val step = if (Currencies.fractionDigits(home) == 0) 100.0 else 1.0 // no cents in rupiah, yen…
        val raw = t.amountCents.toDouble() * r / step
        if (!raw.isFinite() || raw > (Long.MAX_VALUE / step)) return t
        val converted = Math.round(raw) * step.toLong()
        if (converted <= 0L) return t
        return t.copy(amountCents = converted, originalCents = t.amountCents)
    }
}
