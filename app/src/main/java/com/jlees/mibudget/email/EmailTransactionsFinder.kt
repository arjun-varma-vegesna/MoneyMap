package com.jlees.mibudget.email

import com.jlees.mibudget.cloud.CloudBackupManager
import com.jlees.mibudget.cloud.GoogleDriveClient
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.FxRepository
import com.jlees.mibudget.data.SettingsRepository
import com.jlees.mibudget.data.cloud.KeystoreSecretStore
import com.jlees.mibudget.data.cloud.OAuthPkce
import com.jlees.mibudget.data.cloud.SecretStorage
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.PurchaseMatch
import com.jlees.mibudget.sms.PaymentTextRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Coordinates Gmail and Zoho Mail OAuth sessions, fetches transaction emails, parses them
 * with [EmailTransactionParser], converts foreign currencies if rates exist, and matches
 * duplicates & refunds against saved purchases.
 */
class EmailTransactionsFinder(
    private val cloudBackup: CloudBackupManager,
    private val repository: BudgetRepository,
    private val settings: SettingsRepository,
    private val fx: FxRepository,
    private val secrets: SecretStorage,
) {
    private var pendingZohoSession: OAuthPkce.AuthSession? = null

    fun isGmailConnected(): Boolean =
        cloudBackup.isGoogleConnected() &&
            cloudBackup.hasGoogleScope("gmail.readonly")

    fun isZohoConnected(): Boolean =
        !secrets.get(KeystoreSecretStore.ZOHO_REFRESH_TOKEN).isNullOrBlank() ||
            !secrets.get(KeystoreSecretStore.ZOHO_ACCESS_TOKEN).isNullOrBlank()

    fun startGmailAuth(clientId: String): String =
        cloudBackup.startGoogleAuth(clientId, includeGmail = true)

    fun startZohoAuth(clientId: String, region: ZohoRegion): String {
        require(clientId.isNotBlank()) { "Enter your Zoho OAuth Client ID first" }
        val session = ZohoMailClient.createAuthSession(clientId.trim(), region)
        pendingZohoSession = session
        return session.authUrl
    }

    suspend fun handleRedirect(rawUri: String): String? {
        // First try Google/OneDrive via CloudBackupManager
        cloudBackup.handleRedirect(rawUri)?.let { return it }

        val params = OAuthPkce.parseQueryParams(rawUri)
        val state = params["state"] ?: return null
        val session = pendingZohoSession?.takeIf { it.state == state } ?: return null
        pendingZohoSession = null

        val err = params["error_description"] ?: params["error"]
        if (err != null) throw IllegalStateException("Zoho sign-in failed: $err")
        val code = params["code"] ?: error("Missing authorization code from Zoho")
        val s = settings.current()
        val region = s.zohoRegion
        val tokens = OAuthPkce.exchangeCode(
            tokenEndpoint = ZohoMailClient.tokenEndpoint(region),
            clientId = s.zohoClientId.trim(),
            code = code,
            codeVerifier = session.codeVerifier,
        )
        saveZohoTokens(tokens, region)
        return "zoho"
    }

    fun disconnectZoho() {
        secrets.remove(KeystoreSecretStore.ZOHO_ACCESS_TOKEN)
        secrets.remove(KeystoreSecretStore.ZOHO_REFRESH_TOKEN)
        secrets.remove(KeystoreSecretStore.ZOHO_EXPIRES_AT)
    }

    private suspend fun validZohoAccessToken(): Pair<String, ZohoRegion> {
        val region = settings.current().zohoRegion
        val access = secrets.get(KeystoreSecretStore.ZOHO_ACCESS_TOKEN)
        val expiresAt = secrets.get(KeystoreSecretStore.ZOHO_EXPIRES_AT)?.toLongOrNull() ?: 0L
        if (!access.isNullOrBlank() && System.currentTimeMillis() < expiresAt - 60_000L) {
            return access to region
        }
        val refresh = secrets.get(KeystoreSecretStore.ZOHO_REFRESH_TOKEN)
            ?: error("Sign in to Zoho Mail again")
        val clientId = settings.current().zohoClientId.trim()
        require(clientId.isNotBlank()) { "Zoho OAuth Client ID is missing" }
        val renewed = OAuthPkce.refreshToken(
            tokenEndpoint = ZohoMailClient.tokenEndpoint(region),
            clientId = clientId,
            refreshToken = refresh,
            scopes = ZohoMailClient.SCOPES,
        )
        saveZohoTokens(renewed, region, existingRefresh = refresh)
        return renewed.accessToken to region
    }

    private fun saveZohoTokens(tokens: OAuthPkce.TokenResponse, region: ZohoRegion, existingRefresh: String? = null) {
        secrets.put(KeystoreSecretStore.ZOHO_ACCESS_TOKEN, tokens.accessToken)
        (tokens.refreshToken ?: existingRefresh)?.let { secrets.put(KeystoreSecretStore.ZOHO_REFRESH_TOKEN, it) }
        secrets.put(KeystoreSecretStore.ZOHO_EXPIRES_AT, (System.currentTimeMillis() + tokens.expiresInSeconds * 1000L).toString())
        secrets.put(KeystoreSecretStore.ZOHO_REGION, region.name)
    }

    data class FetchResult(
        val transactions: List<FoundEmailTransaction>,
        val scannedCount: Int,
        val sampleSubjects: List<String>,
        val errors: List<String>,
    )

    /**
     * Fetches transactions from connected email provider(s) for the past [daysBack] days.
     */
    suspend fun fetchTransactions(
        daysBack: Long,
        providerFilter: EmailProvider? = null,
    ): FetchResult = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        val rawMessages = mutableListOf<EmailMessage>()
        val sinceMs = System.currentTimeMillis() - daysBack * 86_400_000L

        if ((providerFilter == null || providerFilter == EmailProvider.GMAIL) && isGmailConnected()) {
            runCatching {
                val token = cloudBackup.validGoogleAccessToken()
                rawMessages += GmailClient.fetchTransactionEmails(token, daysBack)
            }.onFailure { errors += "Gmail: ${it.message ?: "failed to read"}" }
        }

        if ((providerFilter == null || providerFilter == EmailProvider.ZOHO_MAIL) && isZohoConnected()) {
            runCatching {
                val (token, region) = validZohoAccessToken()
                rawMessages += ZohoMailClient.fetchTransactionEmails(token, region, sinceMs)
            }.onFailure { errors += "Zoho Mail: ${it.message ?: "failed to read"}" }
        }

        val dismissed = settings.current().emailTransactionsDismissed
        val fxTable = runCatching { fx.current().table }.getOrNull()
        val allPurchases: List<PurchaseEntity> = repository.database.purchaseDao().getAll()

        val found = rawMessages.mapNotNull { msg ->
            val id = "${msg.provider.name}:${msg.id}"
            if (id in dismissed) return@mapNotNull null
            val parsed = EmailTransactionParser.parse(msg) ?: return@mapNotNull null
            val converted = if (parsed.currency != null && !parsed.currency.equals(Money.currencyCode, true) && fxTable != null) {
                PaymentTextRules.inBudgetCurrency(parsed, Money.currencyCode) { cur -> fxTable.rate(cur, Money.currencyCode) }
            } else parsed

            val added = if (converted.out) {
                PurchaseMatch.alreadyAdded(converted.amountCents, converted.date, allPurchases)
            } else false

            val refundOf = if (!converted.out) {
                PurchaseMatch.refundFor(converted.merchant, converted.amountCents, converted.date, allPurchases)
            } else null

            FoundEmailTransaction(
                id = id,
                provider = msg.provider,
                subject = msg.subject.ifBlank { "Transaction email" },
                sender = msg.sender,
                bodyPreview = EmailTransactionParser.stripHtml(msg.body).take(400),
                tx = converted,
                added = added,
                refundOf = refundOf,
            )
        }.sortedByDescending { it.tx.date }

        val samples = rawMessages
            .map { it.subject.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(5)
        FetchResult(transactions = found, scannedCount = rawMessages.size, sampleSubjects = samples, errors = errors)
    }
}
