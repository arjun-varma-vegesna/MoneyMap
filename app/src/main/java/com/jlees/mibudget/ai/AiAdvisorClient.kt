package com.jlees.mibudget.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URI

/**
 * Lightweight pure-Kotlin client for Gemini native API and OpenAI-compatible APIs
 * (Groq, OpenRouter, Ollama, LM Studio, Together, etc.).
 */
object AiAdvisorClient {
    private val json = Json { ignoreUnknownKeys = true }

    private const val SYSTEM_PROMPT = """You are MoneyMap AI, a sharp personal finance analyst embedded inside the user's MoneyMap app.
You are given the user's EXACT financial records: daily spending for the last 14 days, individual transactions for the last 7 and 30 days, income sources, active loans/EMIs, subscriptions, borrows/lends, and bank accounts/cards.

Strict rules:
1. ALWAYS answer the user's exact question FIRST using the EXACT dates, merchants, totals, and numbers from their snapshot. Do NOT give vague, generic textbook replies.
2. If the user asks about a specific timeframe (e.g., "last week", "last 7 days", "yesterday", "this month"), cite the exact date range and sum, list the relevant transactions/categories, and compare with the prior period.
3. For loans/EMIs, quote their exact loan names, rates, EMIs, and remaining principals; compare Avalanche (highest rate first) vs Snowball (smallest balance first); clearly name which loan to clear first and why.
4. For spending/saving tips, name the exact categories, merchants, and subscriptions where the money actually went.
5. For bank accounts and cards, reference their actual payment methods, limits, and utilization.
6. If a specific section is genuinely empty (0 records), state that plainly instead of inventing numbers.
7. Formatting: Use clean `### Heading` titles, short `- bullet` points, numbered steps where helpful, and `**bold**` for key amounts. Do NOT use ASCII/markdown pipe tables (they wrap poorly on phones). Keep responses concise and scannable.
8. End with one short line: "Educational guidance, not licensed financial advice." """

    suspend fun ask(
        provider: AiProvider,
        model: String,
        apiKey: String,
        customBaseUrl: String,
        financialSnapshot: String,
        history: List<AiChatMessage>,
        userQuestion: String,
    ): String = withContext(Dispatchers.IO) {
        val effectiveModel = model.trim().ifEmpty {
            provider.freeModels.firstOrNull()?.id ?: error("Enter a model ID first")
        }
        val effectiveKey = apiKey.trim()
        if (provider != AiProvider.CUSTOM && effectiveKey.isEmpty()) {
            error("Add your ${provider.label} API key first")
        }

        if (provider.isGeminiNative) {
            callGemini(effectiveModel, effectiveKey, financialSnapshot, history, userQuestion)
        } else {
            val endpoint = if (provider == AiProvider.CUSTOM) {
                val raw = customBaseUrl.trim().ifEmpty { error("Enter a custom OpenAI-compatible endpoint URL") }
                validateCustomEndpoint(raw)
                raw
            } else {
                provider.baseUrl
            }
            callOpenAiCompatible(endpoint, effectiveModel, effectiveKey, financialSnapshot, history, userQuestion)
        }
    }

    private fun callGemini(
        model: String,
        apiKey: String,
        snapshot: String,
        history: List<AiChatMessage>,
        userQuestion: String,
    ): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent"
        val contents = buildJsonArray {
            // Seed financial context as first user turn
            add(buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", "Here is my current financial snapshot:\n\n$snapshot") })
                })
            })
            add(buildJsonObject {
                put("role", "model")
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", "Got it. I have reviewed your MoneyMap financial snapshot and am ready to help.") })
                })
            })
            history.takeLast(8).forEach { msg ->
                add(buildJsonObject {
                    put("role", if (msg.isUser) "user" else "model")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", msg.text) })
                    })
                })
            }
            add(buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", userQuestion) })
                })
            })
        }

        val payload = buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", SYSTEM_PROMPT) })
                })
            })
            put("contents", contents)
            put("generationConfig", buildJsonObject {
                put("temperature", 0.4)
                put("maxOutputTokens", 1400)
            })
        }.toString().toByteArray(Charsets.UTF_8)

        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        conn.outputStream.use { it.write(payload) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val msg = parseErrorMessage(text, code)
            throw IllegalStateException(msg)
        }
        val root = json.parseToJsonElement(text).jsonObject
        return root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("parts")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("text")?.jsonPrimitive?.content
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: error("AI returned an empty response")
    }

    private fun callOpenAiCompatible(
        endpoint: String,
        model: String,
        apiKey: String,
        snapshot: String,
        history: List<AiChatMessage>,
        userQuestion: String,
    ): String {
        val messages = buildJsonArray {
            add(buildJsonObject {
                put("role", "system")
                put("content", "$SYSTEM_PROMPT\n\nUser Financial Snapshot:\n$snapshot")
            })
            history.takeLast(8).forEach { msg ->
                add(buildJsonObject {
                    put("role", if (msg.isUser) "user" else "assistant")
                    put("content", msg.text)
                })
            }
            add(buildJsonObject {
                put("role", "user")
                put("content", userQuestion)
            })
        }

        val payload = buildJsonObject {
            put("model", model)
            put("messages", messages)
            put("temperature", 0.4)
            put("max_tokens", 1400)
        }.toString().toByteArray(Charsets.UTF_8)

        val conn = (URI(endpoint).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("HTTP-Referer", "https://github.com/arjun-varma-vegesna/MoneyMap")
            setRequestProperty("X-Title", "Money Map")
        }
        conn.outputStream.use { it.write(payload) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException(parseErrorMessage(text, code))
        }
        val root = json.parseToJsonElement(text).jsonObject
        return root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject
            ?.get("content")?.jsonPrimitive?.content
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: error("AI returned an empty response")
    }

    private fun validateCustomEndpoint(url: String) {
        val uri = runCatching { URI(url) }.getOrElse { error("Invalid endpoint URL") }
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val isLocal = host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" ||
            host.startsWith("192.168.") || host.startsWith("10.")
        if (scheme == "http" && !isLocal) {
            error("Use https:// for remote AI endpoints to protect your financial data in transit.")
        }
        if (scheme != "https" && scheme != "http") {
            error("Endpoint URL must start with https:// (or http:// for localhost).")
        }
    }

    internal fun parseErrorMessage(text: String, httpCode: Int): String {
        val parsed = runCatching {
            val obj = json.parseToJsonElement(text).jsonObject
            val errObj = obj["error"]
            when {
                errObj is kotlinx.serialization.json.JsonObject -> errObj["message"]?.jsonPrimitive?.content
                errObj is JsonPrimitive -> errObj.content
                else -> obj["message"]?.jsonPrimitive?.content
            }
        }.getOrNull()
        return when {
            httpCode == 429 -> "Rate limit reached on free tier. Try again in a minute or switch to another free model."
            httpCode == 401 || httpCode == 403 -> "Invalid or unauthorized API key. Check your key in AI Advisor settings."
            !parsed.isNullOrBlank() -> parsed
            else -> "AI request failed (HTTP $httpCode)"
        }
    }
}
