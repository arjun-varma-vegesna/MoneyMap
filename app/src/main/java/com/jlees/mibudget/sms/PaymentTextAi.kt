// Gemini Nano for payment texts the rules can't place (an unusual bank's wording): the prompt, and reading its JSON
// reply back, checked as strictly as the rules' own reads. Pure (NanoScanner does the asking).
package com.jlees.mibudget.sms

import com.jlees.mibudget.scan.AiReply
import com.jlees.mibudget.scan.cents
import com.jlees.mibudget.scan.text
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.time.LocalDate

object PaymentTextAi {

    /** What Gemini Nano is asked about one text: JSON only, false for anything that isn't a payment that happened. */
    fun prompt(body: String): String = """
You read one text message from a bank or payment app. Reply with JSON only, no other words:
{"payment": true or false, "direction": "out" or "in", "amount": number, "currency": "ISO code or null", "merchant": "who was paid, or who paid, or null", "last4": "last 4 digits of the card or account, or null", "date": "YYYY-MM-DD or null"}
"payment" is false for one-time codes, offers, reminders, payments that failed or were declined, payment requests, and balance messages.
Message:
$body
""".trim()

    /** Gemini Nano's [reply] as a payment text, or null when it says it isn't one or the reply doesn't hold up. */
    fun parse(reply: String, received: LocalDate): PaymentText? {
        val obj = AiReply.objectIn(reply) ?: return null
        if ((obj["payment"] as? JsonPrimitive)?.booleanOrNull != true) return null
        val cents = obj["amount"].cents()?.let { kotlin.math.abs(it) } ?: return null
        if (cents <= 0 || cents > 100_000_000_00L) return null // no amount, or a misread a bank text wouldn't hold
        val date = obj.text("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.takeIf { !it.isBefore(received.minusDays(60)) && !it.isAfter(received.plusDays(1)) } ?: received
        return PaymentText(
            amountCents = cents, out = obj.text("direction")?.lowercase() != "in", merchant = obj.text("merchant"),
            last4 = obj.text("last4")?.filter { it.isDigit() }?.takeLast(4)?.takeIf { it.length >= 3 }, bank = null, date = date,
            currency = obj.text("currency")?.uppercase()?.takeIf { it.length == 3 }, byAi = true,
        )
    }
}
