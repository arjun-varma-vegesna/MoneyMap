package com.jlees.mibudget.cloud

import com.jlees.mibudget.data.cloud.OAuthPkce
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

/**
 * Microsoft OneDrive (Graph REST API v1.0) client storing backups in the visible
 * `/MoneyMap Backups` folder in the user's OneDrive root.
 */
object OneDriveClient {
    const val AUTH_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
    const val TOKEN_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/token"
    const val SCOPES = "Files.ReadWrite offline_access"

    private const val GRAPH_BASE = "https://graph.microsoft.com/v1.0"
    private val json = Json { ignoreUnknownKeys = true }

    fun createAuthSession(clientId: String): OAuthPkce.AuthSession {
        val state = OAuthPkce.generateState()
        val verifier = OAuthPkce.generateCodeVerifier()
        val url = OAuthPkce.buildAuthUrl(
            authEndpoint = AUTH_ENDPOINT,
            clientId = clientId,
            scopes = SCOPES,
            state = state,
            codeVerifier = verifier,
        )
        return OAuthPkce.AuthSession(state = state, codeVerifier = verifier, authUrl = url, provider = "onedrive")
    }

    private fun encodedPathSegment(s: String): String =
        OAuthPkce.enc(s).replace("+", "%20")

    suspend fun listBackups(accessToken: String): List<CloudBackupFile> = withContext(Dispatchers.IO) {
        val folderPath = encodedPathSegment(CLOUD_BACKUP_FOLDER)
        val url = "$GRAPH_BASE/me/drive/root:/$folderPath:/children?\$orderby=lastModifiedDateTime%20desc&\$top=30"
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        val code = conn.responseCode
        if (code == 404) return@withContext emptyList() // Folder hasn't been created yet
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException(parseError(text, code))
        }
        val arr = json.parseToJsonElement(text).jsonObject["value"]?.jsonArray ?: return@withContext emptyList()
        arr.mapNotNull { el ->
            val obj = el.jsonObject
            if (obj.containsKey("folder")) return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
            val mod = obj["lastModifiedDateTime"]?.jsonPrimitive?.content.orEmpty()
            CloudBackupFile(id, name, size, mod, CloudProvider.ONE_DRIVE)
        }
    }

    suspend fun uploadBackup(accessToken: String, fileName: String, localFile: File): CloudBackupFile =
        withContext(Dispatchers.IO) {
            val folderPath = encodedPathSegment(CLOUD_BACKUP_FOLDER)
            val safeName = encodedPathSegment(fileName)
            val url = "$GRAPH_BASE/me/drive/root:/$folderPath/$safeName:/content"
            val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                doOutput = true
                connectTimeout = 20_000
                readTimeout = 90_000
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Content-Type", "application/octet-stream")
            }
            conn.outputStream.use { out -> localFile.inputStream().use { it.copyTo(out) } }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException(parseError(text, code))
            val obj = json.parseToJsonElement(text).jsonObject
            CloudBackupFile(
                id = obj["id"]?.jsonPrimitive?.content ?: error("Upload succeeded but missing item id"),
                name = obj["name"]?.jsonPrimitive?.content ?: fileName,
                sizeBytes = obj["size"]?.jsonPrimitive?.longOrNull ?: localFile.length(),
                modifiedAt = obj["lastModifiedDateTime"]?.jsonPrimitive?.content.orEmpty(),
                provider = CloudProvider.ONE_DRIVE,
            )
        }

    suspend fun downloadBackup(accessToken: String, itemId: String, target: File): File = withContext(Dispatchers.IO) {
        val url = "$GRAPH_BASE/me/drive/items/${OAuthPkce.enc(itemId)}/content"
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            throw IllegalStateException(parseError(err, code))
        }
        conn.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
        target
    }

    suspend fun deleteBackup(accessToken: String, itemId: String) = withContext(Dispatchers.IO) {
        val url = "$GRAPH_BASE/me/drive/items/${OAuthPkce.enc(itemId)}"
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        val code = conn.responseCode
        if (code !in 200..299 && code != 204) {
            val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            throw IllegalStateException(parseError(err, code))
        }
    }

    private fun parseError(text: String, code: Int): String =
        runCatching {
            json.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
        }.getOrNull() ?: "OneDrive error (HTTP $code)"
}
