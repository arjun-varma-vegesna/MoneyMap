package com.jlees.mibudget.cloud

import android.content.Context
import android.net.Uri
import com.jlees.mibudget.data.SettingsRepository
import com.jlees.mibudget.data.backup.BackupManager
import com.jlees.mibudget.data.cloud.KeystoreSecretStore
import com.jlees.mibudget.data.cloud.OAuthPkce
import com.jlees.mibudget.data.cloud.SecretStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/**
 * Coordinates Google Drive and OneDrive OAuth sessions, encrypted token refresh,
 * uploading `.moneymapdata` backups, listing cloud backups, and restoring them safely.
 */
class CloudBackupManager(
    private val context: Context,
    private val backupManager: BackupManager,
    private val settings: SettingsRepository,
    val secrets: SecretStorage,
) {
    private var pendingGoogleSession: OAuthPkce.AuthSession? = null
    private var pendingOneDriveSession: OAuthPkce.AuthSession? = null

    fun isGoogleConnected(): Boolean =
        !secrets.get(KeystoreSecretStore.GOOGLE_REFRESH_TOKEN).isNullOrBlank() ||
            !secrets.get(KeystoreSecretStore.GOOGLE_ACCESS_TOKEN).isNullOrBlank()

    fun isOneDriveConnected(): Boolean =
        !secrets.get(KeystoreSecretStore.ONEDRIVE_REFRESH_TOKEN).isNullOrBlank() ||
            !secrets.get(KeystoreSecretStore.ONEDRIVE_ACCESS_TOKEN).isNullOrBlank()

    fun hasGoogleScope(scopeSubstring: String): Boolean =
        secrets.get(KeystoreSecretStore.GOOGLE_SCOPES)?.contains(scopeSubstring) == true

    fun startGoogleAuth(clientId: String, includeGmail: Boolean = true): String {
        require(clientId.isNotBlank()) { "Enter your Google OAuth Client ID first" }
        val session = GoogleDriveClient.createAuthSession(clientId.trim(), includeGmail = includeGmail)
        pendingGoogleSession = session
        return session.authUrl
    }

    fun startOneDriveAuth(clientId: String): String {
        require(clientId.isNotBlank()) { "Enter your Microsoft (Azure) Client ID first" }
        val session = OneDriveClient.createAuthSession(clientId.trim())
        pendingOneDriveSession = session
        return session.authUrl
    }

    /** Handles an incoming `moneymap://oauth2redirect?...` callback for Google or OneDrive. Returns provider name if matched. */
    suspend fun handleRedirect(rawUri: String): String? {
        val params = OAuthPkce.parseQueryParams(rawUri)
        val state = params["state"] ?: return null
        val err = params["error_description"] ?: params["error"]
        val code = params["code"]

        when {
            pendingGoogleSession?.state == state -> {
                val session = pendingGoogleSession!!
                pendingGoogleSession = null
                if (err != null) throw IllegalStateException("Google sign-in failed: $err")
                require(!code.isNullOrBlank()) { "Missing authorization code from Google" }
                val clientId = settings.current().googleClientId.trim()
                val tokens = OAuthPkce.exchangeCode(
                    tokenEndpoint = GoogleDriveClient.TOKEN_ENDPOINT,
                    clientId = clientId,
                    code = code,
                    codeVerifier = session.codeVerifier,
                    redirectUri = GoogleDriveClient.GOOGLE_REDIRECT_URI,
                )
                saveGoogleTokens(tokens)
                return "google"
            }
            pendingOneDriveSession?.state == state -> {
                val session = pendingOneDriveSession!!
                pendingOneDriveSession = null
                if (err != null) throw IllegalStateException("OneDrive sign-in failed: $err")
                require(!code.isNullOrBlank()) { "Missing authorization code from Microsoft" }
                val clientId = settings.current().oneDriveClientId.trim()
                val tokens = OAuthPkce.exchangeCode(
                    tokenEndpoint = OneDriveClient.TOKEN_ENDPOINT,
                    clientId = clientId,
                    code = code,
                    codeVerifier = session.codeVerifier,
                )
                saveOneDriveTokens(tokens)
                return "onedrive"
            }
            else -> return null
        }
    }

    fun disconnect(provider: CloudProvider) {
        when (provider) {
            CloudProvider.GOOGLE_DRIVE -> {
                secrets.remove(KeystoreSecretStore.GOOGLE_ACCESS_TOKEN)
                secrets.remove(KeystoreSecretStore.GOOGLE_REFRESH_TOKEN)
                secrets.remove(KeystoreSecretStore.GOOGLE_EXPIRES_AT)
                secrets.remove(KeystoreSecretStore.GOOGLE_SCOPES)
            }
            CloudProvider.ONE_DRIVE -> {
                secrets.remove(KeystoreSecretStore.ONEDRIVE_ACCESS_TOKEN)
                secrets.remove(KeystoreSecretStore.ONEDRIVE_REFRESH_TOKEN)
                secrets.remove(KeystoreSecretStore.ONEDRIVE_EXPIRES_AT)
            }
        }
    }

    suspend fun validGoogleAccessToken(): String {
        val access = secrets.get(KeystoreSecretStore.GOOGLE_ACCESS_TOKEN)
        val expiresAt = secrets.get(KeystoreSecretStore.GOOGLE_EXPIRES_AT)?.toLongOrNull() ?: 0L
        if (!access.isNullOrBlank() && System.currentTimeMillis() < expiresAt - 60_000L) {
            return access
        }
        val refresh = secrets.get(KeystoreSecretStore.GOOGLE_REFRESH_TOKEN)
            ?: throw IllegalStateException("Sign in to Google again")
        val clientId = settings.current().googleClientId.trim()
        require(clientId.isNotBlank()) { "Google OAuth Client ID is missing" }
        val renewed = OAuthPkce.refreshToken(GoogleDriveClient.TOKEN_ENDPOINT, clientId, refresh)
        saveGoogleTokens(renewed, existingRefresh = refresh)
        return renewed.accessToken
    }

    private suspend fun validOneDriveAccessToken(): String {
        val access = secrets.get(KeystoreSecretStore.ONEDRIVE_ACCESS_TOKEN)
        val expiresAt = secrets.get(KeystoreSecretStore.ONEDRIVE_EXPIRES_AT)?.toLongOrNull() ?: 0L
        if (!access.isNullOrBlank() && System.currentTimeMillis() < expiresAt - 60_000L) {
            return access
        }
        val refresh = secrets.get(KeystoreSecretStore.ONEDRIVE_REFRESH_TOKEN)
            ?: throw IllegalStateException("Sign in to OneDrive again")
        val clientId = settings.current().oneDriveClientId.trim()
        require(clientId.isNotBlank()) { "OneDrive Client ID is missing" }
        val renewed = OAuthPkce.refreshToken(OneDriveClient.TOKEN_ENDPOINT, clientId, refresh, scopes = OneDriveClient.SCOPES)
        saveOneDriveTokens(renewed, existingRefresh = refresh)
        return renewed.accessToken
    }

    private fun saveGoogleTokens(tokens: OAuthPkce.TokenResponse, existingRefresh: String? = null) {
        secrets.put(KeystoreSecretStore.GOOGLE_ACCESS_TOKEN, tokens.accessToken)
        (tokens.refreshToken ?: existingRefresh)?.let { secrets.put(KeystoreSecretStore.GOOGLE_REFRESH_TOKEN, it) }
        secrets.put(KeystoreSecretStore.GOOGLE_EXPIRES_AT, (System.currentTimeMillis() + tokens.expiresInSeconds * 1000L).toString())
        if (!tokens.scope.isNullOrBlank()) secrets.put(KeystoreSecretStore.GOOGLE_SCOPES, tokens.scope)
    }

    private fun saveOneDriveTokens(tokens: OAuthPkce.TokenResponse, existingRefresh: String? = null) {
        secrets.put(KeystoreSecretStore.ONEDRIVE_ACCESS_TOKEN, tokens.accessToken)
        (tokens.refreshToken ?: existingRefresh)?.let { secrets.put(KeystoreSecretStore.ONEDRIVE_REFRESH_TOKEN, it) }
        secrets.put(KeystoreSecretStore.ONEDRIVE_EXPIRES_AT, (System.currentTimeMillis() + tokens.expiresInSeconds * 1000L).toString())
    }

    /** Creates a local backup archive and uploads it to the selected cloud provider. */
    suspend fun backupNow(provider: CloudProvider): CloudBackupFile = withContext(Dispatchers.IO) {
        val fileName = backupManager.suggestedFileName()
        val tempFile = File(context.cacheDir, "cloud_upload_$fileName")
        try {
            backupManager.export(Uri.fromFile(tempFile))
            val uploaded = when (provider) {
                CloudProvider.GOOGLE_DRIVE -> GoogleDriveClient.uploadBackup(validGoogleAccessToken(), fileName, tempFile)
                CloudProvider.ONE_DRIVE -> OneDriveClient.uploadBackup(validOneDriveAccessToken(), fileName, tempFile)
            }
            val now = Instant.now().toString()
            settings.update {
                when (provider) {
                    CloudProvider.GOOGLE_DRIVE -> it.copy(lastGoogleDriveBackupAt = now)
                    CloudProvider.ONE_DRIVE -> it.copy(lastOneDriveBackupAt = now)
                }
            }
            uploaded
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    suspend fun listBackups(provider: CloudProvider): List<CloudBackupFile> = when (provider) {
        CloudProvider.GOOGLE_DRIVE -> GoogleDriveClient.listBackups(validGoogleAccessToken())
        CloudProvider.ONE_DRIVE -> OneDriveClient.listBackups(validOneDriveAccessToken())
    }

    /** Downloads [backup] and restores it exactly via [BackupManager.restoreExact]. */
    suspend fun restoreBackup(backup: CloudBackupFile) = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "cloud_restore_${System.currentTimeMillis()}.moneymapdata")
        try {
            when (backup.provider) {
                CloudProvider.GOOGLE_DRIVE -> GoogleDriveClient.downloadBackup(validGoogleAccessToken(), backup.id, tempFile)
                CloudProvider.ONE_DRIVE -> OneDriveClient.downloadBackup(validOneDriveAccessToken(), backup.id, tempFile)
            }
            val loaded = backupManager.load(Uri.fromFile(tempFile))
            backupManager.restoreExact(loaded)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    suspend fun deleteBackup(backup: CloudBackupFile) = when (backup.provider) {
        CloudProvider.GOOGLE_DRIVE -> GoogleDriveClient.deleteBackup(validGoogleAccessToken(), backup.id)
        CloudProvider.ONE_DRIVE -> OneDriveClient.deleteBackup(validOneDriveAccessToken(), backup.id)
    }
}
