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
        val a = s.indexOf(open); val b = s.lastIndexOf(close)
        if (a < 0 || b <= a) return null
        return runCatching { json.parseToJsonElement(s.substring(a, b + 1)) }.getOrNull()
    }
}

/** A text value: trimmed, and null when it's missing, blank, or the model wrote "null" or "unknown". */
fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
    ?.takeIf { it.isNotEmpty() && !it.equals("null", true) && !it.equals("unknown", true) }

/** An amount in cents, signed, written as a number or as text ("$12.40", "1,250.00"); null when it isn't one. */
fun JsonElement?.cents(): Long? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    p.doubleOrNull?.let { return BigDecimal(it.toString()).movePointRight(2).setScale(0, RoundingMode.HALF_UP).toLong() }
    return p.contentOrNull?.let { Money.parse(it.replace("−", "-")) }
}
