package com.jlees.mibudget.email

import com.jlees.mibudget.cloud.GoogleDriveClient
import com.jlees.mibudget.data.cloud.OAuthPkce
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.HttpURLConnection
import java.net.URI
import java.util.Base64

/**
 * Lightweight Gmail REST API v1 client using read-only scope (`gmail.readonly`).
 * Searches only for financial/transaction alert emails within the chosen date range.
 */
object GmailClient {
    private const val API_BASE = "https://gmail.googleapis.com/gmail/v1/users/me"
    private val json = Json { ignoreUnknownKeys = true }

    fun createAuthSession(clientId: String, includeDrive: Boolean = true): OAuthPkce.AuthSession {
        val state = OAuthPkce.generateState()
        val verifier = OAuthPkce.generateCodeVerifier()
        val scopes = if (includeDrive) {
            "${GoogleDriveClient.GMAIL_READ_SCOPE} ${GoogleDriveClient.DRIVE_SCOPE}"
        } else {
            GoogleDriveClient.GMAIL_READ_SCOPE
        }
        val url = OAuthPkce.buildAuthUrl(
            authEndpoint = GoogleDriveClient.AUTH_ENDPOINT,
            clientId = clientId,
            scopes = scopes,
            redirectUri = GoogleDriveClient.GOOGLE_REDIRECT_URI,
            state = state,
            codeVerifier = verifier,
            extraParams = mapOf("access_type" to "offline", "prompt" to "consent select_account"),
        )
        return OAuthPkce.AuthSession(state = state, codeVerifier = verifier, authUrl = url, provider = "google")
    }

    suspend fun fetchTransactionEmails(
        accessToken: String,
        daysBack: Long,
        maxResults: Int = 40,
    ): List<EmailMessage> = withContext(Dispatchers.IO) {
        val query = "newer_than:${daysBack.coerceIn(1, 365)}d (debited OR credited OR spent OR paid OR \"transaction alert\" OR UPI OR INR OR Rs OR refund OR charged OR receipt OR invoice OR from:hdfcbank OR from:icicibank OR from:sbi OR from:axisbank OR from:kotak OR from:idfcfirstbank OR from:indusind OR from:yesbank OR from:rblbank OR from:aubank OR from:federalbank)"
        val listUrl = "$API_BASE/messages?maxResults=$maxResults&q=${OAuthPkce.enc(query)}"
        val listResp = get(listUrl, accessToken)
        val ids = json.parseToJsonElement(listResp).jsonObject["messages"]
            ?.jsonArray
            ?.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.content }
            .orEmpty()

        ids.mapNotNull { id ->
            runCatching { fetchMessage(accessToken, id) }.getOrNull()
        }
    }

    private fun fetchMessage(accessToken: String, id: String): EmailMessage? {
        val raw = get("$API_BASE/messages/${OAuthPkce.enc(id)}?format=full", accessToken)
        val obj = json.parseToJsonElement(raw).jsonObject
        val receivedMs = obj["internalDate"]?.jsonPrimitive?.content?.toLongOrNull() ?: System.currentTimeMillis()
        val snippet = obj["snippet"]?.jsonPrimitive?.content.orEmpty()
        val payload = obj["payload"]?.jsonObject ?: return null

        val headers = payload["headers"]?.jsonArray.orEmpty().associate { h ->
            val ho = h.jsonObject
            (ho["name"]?.jsonPrimitive?.content?.lowercase().orEmpty()) to (ho["value"]?.jsonPrimitive?.content.orEmpty())
        }
        val sender = headers["from"].orEmpty()
        val subject = headers["subject"].orEmpty()
        val body = extractTextBody(payload).ifBlank { snippet }

        return EmailMessage(
            id = id,
            provider = EmailProvider.GMAIL,
            sender = sender,
            subject = subject,
            body = body,
            receivedEpochMs = receivedMs,
        )
    }

    private fun extractTextBody(payload: JsonObject): String {
        val mime = payload["mimeType"]?.jsonPrimitive?.content.orEmpty()
        val directData = payload["body"]?.jsonObject?.get("data")?.jsonPrimitive?.content
        if (!directData.isNullOrBlank() && (mime.startsWith("text/plain") || mime.startsWith("text/html"))) {
            return decodeBase64Url(directData)
        }
        val parts = payload["parts"]?.jsonArray ?: return ""
        // Prefer text/plain first
        for (p in parts) {
            val po = p.jsonObject
            val pm = po["mimeType"]?.jsonPrimitive?.content.orEmpty()
            if (pm.startsWith("text/plain")) {
                val data = po["body"]?.jsonObject?.get("data")?.jsonPrimitive?.content
                if (!data.isNullOrBlank()) return decodeBase64Url(data)
            }
        }
        // Recurse into multipart or fallback to text/html
        for (p in parts) {
            val po = p.jsonObject
            val nested = extractTextBody(po)
            if (nested.isNotBlank()) return nested
        }
        return ""
    }

    private fun decodeBase64Url(data: String): String =
        runCatching { String(Base64.getUrlDecoder().decode(data), Charsets.UTF_8) }.getOrDefault("")

    private fun get(url: String, accessToken: String): String {
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val msg = runCatching {
                json.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
            }.getOrNull() ?: "Gmail API error (HTTP $code)"
            throw IllegalStateException(msg)
        }
        return text
    }
}
