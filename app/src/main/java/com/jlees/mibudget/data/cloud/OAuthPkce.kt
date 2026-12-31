package com.jlees.mibudget.data.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Pure-Kotlin OAuth 2.0 Authorization Code + PKCE (RFC 7636) helper.
 * Works with Google (Drive/Gmail), Microsoft (OneDrive), and Zoho Mail with zero extra SDKs.
 */
object OAuthPkce {
    const val REDIRECT_URI = "moneymap://oauth2redirect"
    private val json = Json { ignoreUnknownKeys = true }

    data class TokenResponse(
        val accessToken: String,
        val refreshToken: String?,
        val expiresInSeconds: Long,
        val scope: String? = null,
        val apiDomain: String? = null,
    )

    data class AuthSession(
        val state: String,
        val codeVerifier: String,
        val authUrl: String,
        val provider: String,
    )

    fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun generateState(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun codeChallengeS256(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun enc(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    fun buildAuthUrl(
        authEndpoint: String,
        clientId: String,
        scopes: String,
        redirectUri: String = REDIRECT_URI,
        state: String,
        codeVerifier: String,
        extraParams: Map<String, String> = emptyMap(),
    ): String {
        val challenge = codeChallengeS256(codeVerifier)
        val params = linkedMapOf(
            "client_id" to clientId.trim(),
            "redirect_uri" to redirectUri,
            "response_type" to "code",
            "scope" to scopes,
            "state" to state,
            "code_challenge" to challenge,
            "code_challenge_method" to "S256",
        )
        params.putAll(extraParams)
        val query = params.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        return "$authEndpoint?$query"
    }

    /** Extracts query parameters (code, state, error, error_description) from an OAuth redirect URI string. */
    fun parseQueryParams(rawUri: String): Map<String, String> {
        val q = rawUri.substringAfter('?', "").substringBefore('#')
        if (q.isEmpty()) return emptyMap()
        return q.split('&')
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else {
                    val k = java.net.URLDecoder.decode(pair.substring(0, idx), Charsets.UTF_8.name())
                    val v = java.net.URLDecoder.decode(pair.substring(idx + 1), Charsets.UTF_8.name())
                    k to v
                }
            }.toMap()
    }

    suspend fun exchangeCode(
        tokenEndpoint: String,
        clientId: String,
        code: String,
        codeVerifier: String,
        redirectUri: String = REDIRECT_URI,
        clientSecret: String? = null,
    ): TokenResponse = withContext(Dispatchers.IO) {
        val body = buildMap {
            put("grant_type", "authorization_code")
            put("client_id", clientId.trim())
            put("code", code.trim())
            put("code_verifier", codeVerifier)
            put("redirect_uri", redirectUri)
            if (!clientSecret.isNullOrBlank()) put("client_secret", clientSecret.trim())
        }
        postTokenForm(tokenEndpoint, body)
    }

    suspend fun refreshToken(
        tokenEndpoint: String,
        clientId: String,
        refreshToken: String,
        scopes: String? = null,
        clientSecret: String? = null,
    ): TokenResponse = withContext(Dispatchers.IO) {
        val body = buildMap {
            put("grant_type", "refresh_token")
            put("client_id", clientId.trim())
            put("refresh_token", refreshToken)
            if (!scopes.isNullOrBlank()) put("scope", scopes)
            if (!clientSecret.isNullOrBlank()) put("client_secret", clientSecret.trim())
        }
        postTokenForm(tokenEndpoint, body)
    }

    private fun postTokenForm(endpoint: String, params: Map<String, String>): TokenResponse {
        val payload = params.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
            .toByteArray(Charsets.UTF_8)
        val conn = (URI(endpoint).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 25_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "application/json")
        }
        conn.outputStream.use { it.write(payload) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val errMsg = runCatching {
                val obj = json.parseToJsonElement(text).jsonObject
                obj["error_description"]?.jsonPrimitive?.content
                    ?: obj["error"]?.jsonPrimitive?.content
            }.getOrNull() ?: "OAuth failed (HTTP $code)"
            throw IllegalStateException(errMsg)
        }
        val obj = json.parseToJsonElement(text).jsonObject
        val access = obj["access_token"]?.jsonPrimitive?.content
            ?: throw IllegalStateException("Missing access_token in OAuth response")
        val refresh = obj["refresh_token"]?.jsonPrimitive?.content
        val expires = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        val scope = obj["scope"]?.jsonPrimitive?.content
        val apiDomain = obj["api_domain"]?.jsonPrimitive?.content
        return TokenResponse(
            accessToken = access,
            refreshToken = refresh,
            expiresInSeconds = expires,
            scope = scope,
            apiDomain = apiDomain,
        )
    }
}
