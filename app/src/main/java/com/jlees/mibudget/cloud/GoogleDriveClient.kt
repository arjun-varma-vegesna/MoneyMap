package com.jlees.mibudget.cloud

import com.jlees.mibudget.data.cloud.OAuthPkce
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID

/**
 * Google Drive REST API v3 client using the visible "MoneyMap Backups" folder.
 * Uses only the least-privilege `drive.file` scope (accesses only files created by MoneyMap).
 */
object GoogleDriveClient {
    const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    const val GMAIL_READ_SCOPE = "https://www.googleapis.com/auth/gmail.readonly"
    /** Google Android OAuth clients require the reverse-package single-slash redirect URI. */
    const val GOOGLE_REDIRECT_URI = "com.moneymap.app:/oauth2redirect"

    private const val API_BASE = "https://www.googleapis.com/drive/v3"
    private const val UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3"
    private val json = Json { ignoreUnknownKeys = true }

    fun createAuthSession(clientId: String, includeGmail: Boolean = false): OAuthPkce.AuthSession {
        val state = OAuthPkce.generateState()
        val verifier = OAuthPkce.generateCodeVerifier()
        val scopes = if (includeGmail) "$DRIVE_SCOPE $GMAIL_READ_SCOPE" else DRIVE_SCOPE
        val url = OAuthPkce.buildAuthUrl(
            authEndpoint = AUTH_ENDPOINT,
            clientId = clientId,
            scopes = scopes,
            redirectUri = GOOGLE_REDIRECT_URI,
            state = state,
            codeVerifier = verifier,
            extraParams = mapOf("access_type" to "offline", "prompt" to "consent select_account"),
        )
        return OAuthPkce.AuthSession(state = state, codeVerifier = verifier, authUrl = url, provider = "google")
    }

    suspend fun ensureBackupFolder(accessToken: String): String = withContext(Dispatchers.IO) {
        val query = OAuthPkce.enc(
            "name = '$CLOUD_BACKUP_FOLDER' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        )
        val searchUrl = "$API_BASE/files?q=$query&fields=files(id,name)&pageSize=5"
        val res = request("GET", searchUrl, accessToken)
        val existingId = json.parseToJsonElement(res).jsonObject["files"]
            ?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.content
        if (existingId != null) return@withContext existingId

        val body = buildJsonObject {
            put("name", CLOUD_BACKUP_FOLDER)
            put("mimeType", "application/vnd.google-apps.folder")
        }.toString().toByteArray(Charsets.UTF_8)
        val created = request("POST", "$API_BASE/files?fields=id", accessToken, body, "application/json; charset=UTF-8")
        json.parseToJsonElement(created).jsonObject["id"]?.jsonPrimitive?.content
            ?: error("Couldn't create $CLOUD_BACKUP_FOLDER folder on Google Drive")
    }

    suspend fun listBackups(accessToken: String): List<CloudBackupFile> = withContext(Dispatchers.IO) {
        val folderId = ensureBackupFolder(accessToken)
        val query = OAuthPkce.enc("'$folderId' in parents and trashed = false")
        val url = "$API_BASE/files?q=$query&fields=files(id,name,size,modifiedTime)&orderBy=modifiedTime%20desc&pageSize=30"
        val res = request("GET", url, accessToken)
        val files = json.parseToJsonElement(res).jsonObject["files"]?.jsonArray ?: return@withContext emptyList()
        files.mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
            val mod = obj["modifiedTime"]?.jsonPrimitive?.content.orEmpty()
            CloudBackupFile(id, name, size, mod, CloudProvider.GOOGLE_DRIVE)
        }
    }

    suspend fun uploadBackup(accessToken: String, fileName: String, localFile: File): CloudBackupFile =
        withContext(Dispatchers.IO) {
            val folderId = ensureBackupFolder(accessToken)
            val boundary = "moneymap_${UUID.randomUUID().toString().replace("-", "")}"
            val metadata = buildJsonObject {
                put("name", fileName)
                put("parents", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(folderId)) })
            }.toString()

            val bodyOut = ByteArrayOutputStream()
            bodyOut.write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n".toByteArray(Charsets.UTF_8))
            bodyOut.write("--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
            localFile.inputStream().use { it.copyTo(bodyOut) }
            bodyOut.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))

            val url = "$UPLOAD_BASE/files?uploadType=multipart&fields=id,name,size,modifiedTime"
            val res = request("POST", url, accessToken, bodyOut.toByteArray(), "multipart/related; boundary=$boundary")
            val obj = json.parseToJsonElement(res).jsonObject
            CloudBackupFile(
                id = obj["id"]?.jsonPrimitive?.content ?: error("Upload succeeded but missing file id"),
                name = obj["name"]?.jsonPrimitive?.content ?: fileName,
                sizeBytes = obj["size"]?.jsonPrimitive?.longOrNull ?: localFile.length(),
                modifiedAt = obj["modifiedTime"]?.jsonPrimitive?.content.orEmpty(),
                provider = CloudProvider.GOOGLE_DRIVE,
            )
        }

    suspend fun downloadBackup(accessToken: String, fileId: String, target: File): File = withContext(Dispatchers.IO) {
        val conn = (URI("$API_BASE/files/${OAuthPkce.enc(fileId)}?alt=media").toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            error("Google Drive download failed (HTTP $code): ${err.take(200)}")
        }
        conn.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
        target
    }

    suspend fun deleteBackup(accessToken: String, fileId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "$API_BASE/files/${OAuthPkce.enc(fileId)}", accessToken)
    }

    private fun request(
        method: String,
        url: String,
        accessToken: String,
        body: ByteArray? = null,
        contentType: String? = null,
    ): String {
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            if (contentType != null) setRequestProperty("Content-Type", contentType)
            if (body != null) doOutput = true
        }
        if (body != null) conn.outputStream.use { it.write(body) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val msg = runCatching {
                json.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
            }.getOrNull() ?: "Google Drive error (HTTP $code)"
            throw IllegalStateException(msg)
        }
        return text
    }
}
