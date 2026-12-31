package com.jlees.mibudget.email

import com.jlees.mibudget.sms.PaymentText
import com.jlees.mibudget.sms.PaymentTextRules
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * Pure-Kotlin parser that extracts bank/UPI/card/order transactions from emails (Gmail & Zoho Mail).
 *
 * Indian bank alert emails almost always include security footers ("Never share your OTP",
 * "Pre-approved loan offer", "If this transaction failed..."). Running SMS rules over the full
 * body caused those footers to reject real debit/credit alerts — so we:
 * 1. Parse the subject line directly first (many banks like Axis put the full txn in the subject).
 * 2. Strip disclaimer/security footers before running [PaymentTextRules] on subject + body.
 * 3. Only apply OTP/promo rejection checks to the subject (never the bank's footer).
 */
object EmailTransactionParser {
    private val htmlScriptStyle = Regex("""<(script|style)[^>]*>.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val htmlTags = Regex("""<[^>]+>""")
    private val htmlSpaces = Regex("""&nbsp;|&#160;""", RegexOption.IGNORE_CASE)
    private val whitespace = Regex("""[ \t]+""")
    private val multiNewline = Regex("""\n{3,}""")

    private val alwaysSkipSubject = Regex(
        """\b(otp|one[ -]time password|verification code|password reset|verify your email)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val promoSubjectSkip = Regex(
        """\b(newsletter|digest|unsubscribe|webinar|job alert|new jobs|welcome to|sign[- ]?in)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val hardTxSubject = Regex(
        """\b(debited|credited|refund|txn|transaction|upi|paid|charged|spent|receipt|invoice|order)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val financeHint = Regex(
        """\b(debited|credited|spent|paid|transaction|txn|upi|imps|neft|rtgs|payment|purchase|charged|refund|reversed|receipt|invoice|order|bill|emi|autopay|auto-debit|bank|card|account|a/c)\b""",
        RegexOption.IGNORE_CASE,
    )

    // Common bank email footer markers — trim everything from the first footer line onward
    private val footerStart = Regex(
        """(?im)^\s*(?:disclaimer|important\s*:|security\s*tip|please note|note\s*:|never share|do not share|don't share|this is (?:a |an )?(?:system|auto)[- ]generated|warm regards|regards,|best regards|thanks\s*&\s*regards|for any (?:queries|assistance|clarification)|unsubscribe|to report an unauthori[sz]ed)""",
    )

    private val fallbackAmount = Regex(
        """(?i)(?<![a-z])(rs\.?|inr|₹|usd|\$|eur|€|gbp|£)\s*([\d,]+(?:\.\d{1,2})?)""",
    )
    private val fallbackLast4 = Regex(
        """(?i)(?:card|a/?c|acct|account)\s*(?:no\.?|number|ending(?:\s+in)?)?\s*[:#x*•·-]*\s*(\d{4})\b""",
    )
    private val fallbackCreditWords = Regex("""\b(credited|refund|refunded|received|cashback|salary|deposited)\b""", RegexOption.IGNORE_CASE)
    private val fallbackDebitWords = Regex("""\b(debited|spent|paid|charged|purchase|withdrawn|debit|total|invoice|order)\b""", RegexOption.IGNORE_CASE)

    fun stripHtml(input: String): String {
        if (!input.contains('<') && !input.contains('&')) return input.trim()
        return input
            .replace(htmlScriptStyle, " ")
            .replace(Regex("""(?i)<br\s*/?>|</p>|</div>|</tr>|</li>"""), "\n")
            .replace(htmlTags, " ")
            .replace(htmlSpaces, " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&rsquo;", "'")
            .replace("&#8377;", "₹")
            .replace("&#x20B9;", "₹", ignoreCase = true)
            .replace(whitespace, " ")
            .replace(multiNewline, "\n\n")
            .trim()
    }

    private fun trimFooter(text: String): String {
        val m = footerStart.find(text)
        return if (m != null && m.range.first > 20) text.substring(0, m.range.first).trim() else text
    }

    fun parse(message: EmailMessage, zoneId: ZoneId = ZoneId.systemDefault()): PaymentText? {
        val cleanSubject = message.subject.trim()
        if (alwaysSkipSubject.containsMatchIn(cleanSubject)) return null
        val subjectHasHardTx = hardTxSubject.containsMatchIn(cleanSubject)
        if (promoSubjectSkip.containsMatchIn(cleanSubject) && !subjectHasHardTx) {
            return null
        }

        val receivedDate = Instant.ofEpochMilli(message.receivedEpochMs)
            .atZone(zoneId)
            .toLocalDate()

        val cleanBodyRaw = stripHtml(message.body).take(5_000)
        val cleanBody = trimFooter(cleanBodyRaw)
        val combined = if (cleanSubject.isNotEmpty()) "$cleanSubject\n$cleanBody" else cleanBody
        if (!financeHint.containsMatchIn(combined)) return null

        // 1. Try subject alone first — immune to HTML body footers (e.g. "INR 12377.26 was debited from your A/c no. XX5060.")
        val fromSubject = if (subjectHasHardTx) {
            PaymentTextRules.read(message.sender, cleanSubject, receivedDate)
        } else null

        // 2. Try subject + footer-trimmed body (gets merchant/bank/info details from the body!)
        val fromCombined = PaymentTextRules.read(message.sender, combined, receivedDate)

        if (fromCombined != null) return fromCombined
        if (fromSubject != null) {
            // Enrich subject parse with bank/merchant from body if available
            val bodyFallbackLast4 = fromSubject.last4 ?: fallbackLast4.find(cleanBody)?.groupValues?.get(1)
            val bodyMerchant = cleanSenderName(message.sender)
            return fromSubject.copy(
                last4 = bodyFallbackLast4,
                merchant = fromSubject.merchant ?: bodyMerchant,
            )
        }

        // 3. Fallback extractor (subject first, then footer-trimmed body)
        val amountMatch = fallbackAmount.find(cleanSubject) ?: fallbackAmount.find(cleanBody) ?: return null
        val rawNum = amountMatch.groupValues[2].replace(",", "")
        val major = rawNum.toDoubleOrNull() ?: return null
        if (major <= 0.0 || major > 50_000_000.0) return null
        val cents = (major * 100.0).roundToLong()
        val curToken = amountMatch.groupValues[1].uppercase()
        val currency = when {
            curToken.contains("₹") || curToken.startsWith("RS") || curToken == "INR" -> "INR"
            curToken.contains("$") || curToken == "USD" -> "USD"
            curToken.contains("€") || curToken == "EUR" -> "EUR"
            curToken.contains("£") || curToken == "GBP" -> "GBP"
            else -> null
        }
        val isCredit = when {
            fallbackCreditWords.containsMatchIn(cleanSubject) -> true
            fallbackDebitWords.containsMatchIn(cleanSubject) -> false
            fallbackCreditWords.containsMatchIn(cleanBody) && !fallbackDebitWords.containsMatchIn(cleanBody) -> true
            else -> false
        }
        val last4 = fallbackLast4.find(cleanSubject)?.groupValues?.get(1)
            ?: fallbackLast4.find(cleanBody)?.groupValues?.get(1)
        val merchantGuess = cleanSenderName(message.sender) ?: cleanSubject.take(28).trim().ifBlank { null }

        return PaymentText(
            amountCents = cents,
            out = !isCredit,
            merchant = merchantGuess,
            last4 = last4,
            bank = null,
            date = receivedDate,
            currency = currency,
        )
    }

    private fun cleanSenderName(sender: String): String? {
        val beforeAngle = sender.substringBefore('<').replace("\"", "").trim()
        if (beforeAngle.length >= 2 && !beforeAngle.contains('@')) return beforeAngle.take(32)
        val domain = sender.substringAfter('@', "").substringBefore('>').substringBefore('.').trim()
        return domain.takeIf { it.length >= 2 }?.replaceFirstChar { it.uppercase() }
    }
}
