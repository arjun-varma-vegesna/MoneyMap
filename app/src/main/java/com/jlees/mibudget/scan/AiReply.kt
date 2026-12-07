// Reading Gemini Nano's replies, as every AI reader here needs them (receipts, check items, payment texts, statements):
// the JSON in a reply (past any thinking, code fences or chatter), and the values in it. Pure.
package com.jlees.mibudget.scan

import com.jlees.mibudget.domain.Money
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.math.BigDecimal
import java.math.RoundingMode

object AiReply {
    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** What the model answered after any thinking ("<think>…</think>" comes first in some models' replies). */
    fun answer(reply: String) = reply.substringAfterLast("</think>")

    /** The JSON object in [reply], or null when there's none that parses. */
    fun objectIn(reply: String): JsonObject? = slice(answer(reply), '{', '}') as? JsonObject

    /** The JSON array in [reply], or null when there's none that parses. */
    fun arrayIn(reply: String): JsonArray? = slice(answer(reply), '[', ']') as? JsonArray

    private fun slice(s: String, open: Char, close: Char): JsonElement? {
        // Scan balanced brackets (respecting JSON strings/escapes) so trailing chatter like "[note]" doesn't break parsing.
        var start = s.indexOf(open)
        while (start >= 0) {
            var depth = 0
            var inString = false
            var escaped = false
            var end = -1
            for (i in start until s.length) {
                val c = s[i]
                when {
                    inString -> {
                        if (escaped) escaped = false
                        else if (c == '\\') escaped = true
                        else if (c == '"') inString = false
                    }
                    c == '"' -> inString = true
                    c == open -> depth++
                    c == close -> {
                        depth--
                        if (depth == 0) { end = i; break }
                    }
                }
            }
            if (end > start) {
                runCatching { json.parseToJsonElement(s.substring(start, end + 1)) }.getOrNull()?.let { return it }
            } else {
                // Unclosed outer JSON structure (truncated model reply): stop rather than descending into nested objects.
                val nextChar = s.drop(start + 1).firstOrNull { !it.isWhitespace() }
                if ((open == '{' && nextChar == '"') || (open == '[' && (nextChar == '{' || nextChar == '"'))) {
                    return null
                }
            }
            start = s.indexOf(open, start + 1)
        }
        return null
    }
}

/** A text value: trimmed, and null when it's missing, blank, or the model wrote "null" or "unknown". */
fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
    ?.takeIf { it.isNotEmpty() && !it.equals("null", true) && !it.equals("unknown", true) }

/** Maximum plausible monetary amount an AI reply may emit ($1,000,000,000.00 in cents). */
private const val MAX_AI_CENTS = 100_000_000_00L

/** An amount in cents, signed, written as a number or as text ("$12.40", "1,250.00"); null when invalid or out of range. */
fun JsonElement?.cents(): Long? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    val cents = if (!p.isString) {
        val bd = p.content.trim().toBigDecimalOrNull() ?: return null
        runCatching { bd.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact() }.getOrNull()
    } else {
        Money.parse(p.content.replace("−", "-"))
    } ?: return null
    return cents.takeIf { it != Long.MIN_VALUE && kotlin.math.abs(it) <= MAX_AI_CENTS }
}
