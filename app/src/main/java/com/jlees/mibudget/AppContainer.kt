package com.jlees.mibudget

import android.content.Context
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.ReceiptStore
import com.jlees.mibudget.data.SettingsRepository
import com.jlees.mibudget.data.readable
import com.jlees.mibudget.data.backup.BackupManager
import com.jlees.mibudget.data.db.AppDatabase
import com.jlees.mibudget.icons.BrandCatalog
import com.jlees.mibudget.scan.OcrEngine
import com.jlees.mibudget.scan.ReceiptParser
import com.jlees.mibudget.scan.ScanDraft
import com.jlees.mibudget.scan.NanoScanner

/**
 * For coroutines that write (the app scope, and every ViewModel's saves and deletes): a write that fails (a full phone,
 * say) says so instead of closing the app with no screen to blame, and an editor stays open with what was typed.
 */
val writeFailures = kotlinx.coroutines.CoroutineExceptionHandler { _, t ->
    com.jlees.mibudget.ui.common.Notices.show(t.readable("Couldn't save that. Free up some space and try again"))
}

/**
 * Manual dependency container. The app is small enough that Hilt would add more build
 * complexity than it saves; swapping later is mechanical.
 */
class AppContainer(val context: Context) {
    val database: AppDatabase = AppDatabase.build(context)
    val brands: BrandCatalog = BrandCatalog(context)
    val receipts: ReceiptStore = ReceiptStore(context)
    /** Custom pictures chosen as icons (payment methods, merchants, subscriptions). */
    val paymentIcons: ReceiptStore = ReceiptStore(context, folder = "icons", maxDimension = 256, quality = 85)
    val settings: SettingsRepository = SettingsRepository(context) {
        com.jlees.mibudget.ui.common.Notices.show("Couldn't save your settings. Free up some space on your phone")
    }
    val repository: BudgetRepository = BudgetRepository(database, receipts, brands, paymentIcons)
    val backup: BackupManager = BackupManager(context, repository, settings)
    val ocr: OcrEngine = OcrEngine(context)
    // Lazy: building it reads the brand catalog, which shouldn't happen on the main thread at launch.
    val parser: ReceiptParser by lazy { ReceiptParser(brands.matcher) }
    /** Gemini Nano, on phones that have it built in. */
    val nanoScanner: NanoScanner = NanoScanner(context)
    /** The scan screen's hand-off to an editor (in memory: it can hold a lot of text), taken once. */
    val scanDraft = java.util.concurrent.atomic.AtomicReference<ScanDraft?>()
    /** Bank statements read on the phone (From a Statement). */
    val statements: com.jlees.mibudget.statements.StatementReader by lazy { com.jlees.mibudget.statements.StatementReader(context, ocr, nanoScanner) }
    /** Payment texts in the phone's messages (Settings › Payment Texts, From Messages). */
    val paymentTexts: com.jlees.mibudget.sms.PaymentTextsFinder by lazy { com.jlees.mibudget.sms.PaymentTextsFinder(context, repository, nanoScanner, settings, fx) }
    /** Unfinished purchase / subscription adds ("Resume"). */
    val pendingAdds: com.jlees.mibudget.data.PendingAdds = com.jlees.mibudget.data.PendingAdds(context, receipts)
    val itemScanner: com.jlees.mibudget.scan.ItemScanner = com.jlees.mibudget.scan.ItemScanner(ocr, nanoScanner, settings)
    val fx: com.jlees.mibudget.data.FxRepository = com.jlees.mibudget.data.FxRepository(context)
    /** Update offers and What's New, from GitHub releases. */
    val updates: com.jlees.mibudget.update.AppUpdates by lazy { com.jlees.mibudget.update.AppUpdates(this) }
    /** Encrypted storage (Android Keystore AES-256-GCM) for API keys and OAuth tokens. */
    val secrets: com.jlees.mibudget.data.cloud.KeystoreSecretStore by lazy { com.jlees.mibudget.data.cloud.KeystoreSecretStore(context) }
    /** Cloud backups to Google Drive and OneDrive. */
    val cloudBackup: com.jlees.mibudget.cloud.CloudBackupManager by lazy {
        com.jlees.mibudget.cloud.CloudBackupManager(context, backup, settings, secrets)
    }
    /** Gmail & Zoho Mail transaction reader. */
    val emailTransactions: com.jlees.mibudget.email.EmailTransactionsFinder by lazy {
        com.jlees.mibudget.email.EmailTransactionsFinder(cloudBackup, repository, settings, fx, secrets)
    }
    /** Emits incoming OAuth 2.0 redirect URIs (`moneymap://oauth2redirect?...`). */
    val oauthRedirects = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** For coroutines that write: [writeFailures]. */
    val failures = writeFailures

    /**
     * The app's one long-lived scope: start-up work, background jobs, and short writes that must finish after a screen
     * has closed (its own scope is gone by then).
     */
    val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO + failures)

    fun receiptSession() = com.jlees.mibudget.data.ReceiptSession(context, receipts, repository)

}
