package com.jlees.mibudget.email

import com.jlees.mibudget.data.cloud.OAuthPkce
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URI

/**
 * Zoho Mail REST API client (read-only scopes: `ZohoMail.messages.READ,ZohoMail.accounts.READ`).
 * Uses Zoho's `/messages/search` API specifically tuned for Indian bank alerts, UPI, cards, and receipts,
 * plus `/messages/view` fallback, deduplicated by messageId.
 */
object ZohoMailClient {
    const val SCOPES = "ZohoMail.messages.READ,ZohoMail.accounts.READ"
    private val json = Json { ignoreUnknownKeys = true }

    private val searchQueries = listOf(
        "entire:debited:or:entire:credited:or:entire:UPI:or:entire:INR:or:entire:Rs",
        "sender:hdfcbank:or:sender:icicibank:or:sender:sbi:or:sender:axisbank:or:sender:kotak:or:sender:idfcfirstbank",
        "sender:indusind:or:sender:yesbank:or:sender:rblbank:or:sender:aubank:or:sender:federalbank:or:sender:americanexpress",
        "entire:transaction:or:entire:spent:or:entire:refund:or:entire:EMI:or:entire:invoice:or:entire:receipt",
    )

    private val candidateHint = Regex(
        """\b(rs\.?|inr|₹|usd|\$|eur|€|gbp|£|debit|debited|credit|credited|spent|paid|txn|transaction|upi|imps|neft|rtgs|refund|order|invoice|receipt|bill|emi|card|bank|account|a/c|alert|payment|purchase|charged|swiggy|zomato|amazon|flipkart|uber|ola|paytm|phonepe|gpay|cred|hdfc|icici|sbi|axis|kotak|idfc|indusind|yesbank|rbl|aubank|federal|canara|pnb|bob|baroda|amex|notification)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun createAuthSession(clientId: String, region: ZohoRegion): OAuthPkce.AuthSession {
        val state = OAuthPkce.generateState()
        val verifier = OAuthPkce.generateCodeVerifier()
        val url = OAuthPkce.buildAuthUrl(
            authEndpoint = "${region.accountsBase}/oauth/v2/auth",
            clientId = clientId,
            scopes = SCOPES,
            state = state,
            codeVerifier = verifier,
            extraParams = mapOf("access_type" to "offline", "prompt" to "consent"),
        )
        return OAuthPkce.AuthSession(state = state, codeVerifier = verifier, authUrl = url, provider = "zoho")
    }

    fun tokenEndpoint(region: ZohoRegion): String = "${region.accountsBase}/oauth/v2/token"

    suspend fun fetchTransactionEmails(
        accessToken: String,
        region: ZohoRegion,
        sinceEpochMs: Long,
        maxPerQuery: Int = 50,
    ): List<EmailMessage> = withContext(Dispatchers.IO) {
        val accountId = getPrimaryAccountId(accessToken, region)
            ?: error("No Zoho Mail account found for this user")

        val byId = LinkedHashMap<String, JsonObject>()

        // 1. Targeted Zoho Mail searches for Indian banks, UPI, cards, and transactions
        for (q in searchQueries) {
            runCatching {
                val url = "${region.mailApiBase}/accounts/$accountId/messages/search?searchKey=${OAuthPkce.enc(q)}&start=1&limit=$maxPerQuery"
                val raw = get(url, accessToken)
                val arr = json.parseToJsonElement(raw).jsonObject["data"]?.jsonArray.orEmpty()
                for (el in arr) {
                    val obj = el.jsonObject
                    val id = obj["messageId"]?.jsonPrimitive?.content ?: continue
                    byId.putIfAbsent(id, obj)
                }
            }
        }

        // 2. Always also grab the 100 most recent messages across inbox/all folders
        runCatching {
            val url = "${region.mailApiBase}/accounts/$accountId/messages/view?limit=100&start=1"
            val raw = get(url, accessToken)
            val arr = json.parseToJsonElement(raw).jsonObject["data"]?.jsonArray.orEmpty()
            for (el in arr) {
                val obj = el.jsonObject
                val id = obj["messageId"]?.jsonPrimitive?.content ?: continue
                byId.putIfAbsent(id, obj)
            }
        }

        byId.values.mapNotNull { obj ->
            val msgId = obj["messageId"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val folderId = obj["folderId"]?.jsonPrimitive?.content.orEmpty()
            val rawTime = obj["receivedTime"]?.jsonPrimitive?.content?.toLongOrNull()
                ?: obj["sentDateInGMT"]?.jsonPrimitive?.content?.toLongOrNull()
                ?: 0L
            // Normalize seconds -> ms if Zoho ever returns epoch seconds
            val receivedMs = if (rawTime in 1L..9_999_999_999L) rawTime * 1000L else rawTime
            if (receivedMs > 0L && receivedMs < sinceEpochMs) return@mapNotNull null

            val sender = obj["fromAddress"]?.jsonPrimitive?.content
                ?: obj["sender"]?.jsonPrimitive?.content.orEmpty()
            val subject = obj["subject"]?.jsonPrimitive?.content.orEmpty()
            val summary = obj["summary"]?.jsonPrimitive?.content.orEmpty()

            // Indian bank HTML alerts often have blank/generic summaries, so fetch full body for any candidate
            val shouldFetchBody = folderId.isNotBlank() &&
                (summary.length < 40 || candidateHint.containsMatchIn("$sender $subject $summary"))

            val fullBody = if (shouldFetchBody) {
                runCatching {
                    val contentRaw = get(
                        "${region.mailApiBase}/accounts/$accountId/folders/$folderId/messages/$msgId/content",
                        accessToken,
                    )
                    json.parseToJsonElement(contentRaw).jsonObject["data"]?.jsonObject
                        ?.get("content")?.jsonPrimitive?.content
                        ?: summary
                }.getOrDefault(summary)
            } else summary

            EmailMessage(
                id = msgId,
                provider = EmailProvider.ZOHO_MAIL,
                sender = sender,
                subject = subject,
                body = fullBody,
                receivedEpochMs = if (receivedMs > 0L) receivedMs else System.currentTimeMillis(),
            )
        }
    }

    private fun getPrimaryAccountId(accessToken: String, region: ZohoRegion): String? {
        val raw = get("${region.mailApiBase}/accounts", accessToken)
        return json.parseToJsonElement(raw).jsonObject["data"]
            ?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("accountId")?.jsonPrimitive?.content
    }

    private fun get(url: String, accessToken: String): String {
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Zoho-oauthtoken $accessToken")
            setRequestProperty("Accept", "application/json")
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val msg = runCatching {
                json.parseToJsonElement(text).jsonObject["data"]?.jsonObject?.get("errorMessage")?.jsonPrimitive?.content
                    ?: json.parseToJsonElement(text).jsonObject["status"]?.jsonObject?.get("description")?.jsonPrimitive?.content
            }.getOrNull() ?: "Zoho Mail API error (HTTP $code)"
            throw IllegalStateException(msg)
        }
        return text
    }
}
