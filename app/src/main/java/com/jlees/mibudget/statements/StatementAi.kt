// Gemini Nano reading a statement page (a PDF page or a screenshot, as a picture): the prompt asks for the rows as JSON,
// and the reply is read back and checked. Pure (NanoScanner does the asking).
package com.jlees.mibudget.statements

import com.jlees.mibudget.scan.AiReply
import com.jlees.mibudget.scan.cents
import com.jlees.mibudget.scan.text
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate

object StatementAi {

    val prompt = """
This picture is one page of a bank or card statement. List every transaction on it. Reply with JSON only, no other words:
[{"date": "YYYY-MM-DD", "description": "as printed", "amount": number, "direction": "out" or "in"}]
"out" is money spent or paid; "in" is money received, refunds and payments to the card. Leave out balances, totals and fees summaries. An empty page is [].
""".trim()

    /** Gemini Nano's [reply] as statement rows; rows that don't hold up (no date, no amount) are left out. */
    fun parse(reply: String, today: LocalDate): List<StatementRow> {
        val arr = AiReply.arrayIn(reply) ?: return emptyList()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val date = o.text("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.takeIf { !it.isAfter(today.plusDays(1)) && it.isAfter(today.minusYears(3)) } ?: return@mapNotNull null
            val cents = o["amount"].cents()?.let { kotlin.math.abs(it) } ?: return@mapNotNull null
            val desc = o.text("description")?.take(120) ?: return@mapNotNull null
            if (cents <= 0) null else StatementRow(date, desc, cents, o.text("direction")?.lowercase() != "in", byAi = true)
        }
    }
}
