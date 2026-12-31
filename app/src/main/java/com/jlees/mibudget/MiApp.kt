package com.jlees.mibudget

import kotlinx.coroutines.flow.debounce

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.jlees.mibudget.reminders.RenewalReminders

class MiApp : Application() {
    /** Give the rendered brand logos and decoded pictures back when Android asks (app in the background, or memory is tight). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && ::container.isInitialized) {
            container.brands.trimMemory()
            com.jlees.mibudget.ui.components.trimPictures()
        }
    }

    lateinit var container: AppContainer
        private set

    /** When this run of the app started: start-up clean-up only touches files older than this. */
    private var launchedAt = 0L

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        com.jlees.mibudget.ui.common.symbolResources = resources
        launchedAt = System.currentTimeMillis()
        container = AppContainer(this)
        RenewalReminders.ensureChannel(this)
        RenewalReminders.schedule(this)
        // The This Month widget follows every change to purchases, subscriptions and budgets while the app runs.
        container.appScope.launch {
            // (and the currency the amounts are shown in)
            kotlinx.coroutines.flow.combine(
                container.repository.purchases, container.repository.subscriptions, container.repository.categoryTree,
                container.settings.settings.map { it.currency }.distinctUntilChanged(),
            ) { _, _, _, _ -> }
                .debounce(1_000)
                .collect { runCatching { com.jlees.mibudget.widget.MonthWidget.update(this@MiApp) } }
        }
        // The home-screen icon follows Settings › Look & Feel › App Icon, however it changes (the row, a restore, Reset
        // All Settings), with its Add Purchase shortcut
        container.appScope.launch {
            container.settings.settings.map { it.appIcon }.distinctUntilChanged().collect { icon ->
                runCatching { com.jlees.mibudget.launcher.applyAppIcon(this@MiApp, icon) }
            }
        }
        // Persist the selected Light / Dark / System theme with Android's UiModeManager (API 31+) so the system opening
        // screen automatically renders pure white or pure black on cold starts before any app code runs.
        container.appScope.launch {
            container.settings.settings.map { it.themeMode }.distinctUntilChanged().collect { mode ->
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    runCatching {
                        val uiMode = getSystemService(android.app.UiModeManager::class.java)
                        uiMode?.setApplicationNightMode(
                            when (mode) {
                                com.jlees.mibudget.data.ThemeMode.LIGHT -> android.app.UiModeManager.MODE_NIGHT_NO
                                com.jlees.mibudget.data.ThemeMode.DARK -> android.app.UiModeManager.MODE_NIGHT_YES
                                com.jlees.mibudget.data.ThemeMode.SYSTEM -> android.app.UiModeManager.MODE_NIGHT_AUTO
                            }
                        )
                    }
                }
            }
        }
        // (rendering logos is CPU work: the Default threads)
        container.appScope.launch(Dispatchers.Default) {
            // Read the ~1 MB brand catalog in the background before a screen needs it.
            runCatching { container.brands.preload() }
            // and the logos of the subscriptions and this month's purchases, at their lists' sizes, so the first swipe
            // to the Subscriptions page (or scroll down the start screen) doesn't stall drawing them
            runCatching {
                val subs = container.repository.subscriptions.first().map { it.brandKey to it.name }
                val recent = container.repository.purchases.first().take(60).map { it.brandKey to it.merchant }
                container.brands.warm(subs, resources.displayMetrics.density, listOf(44, 40, 22))
                container.brands.warm(recent, resources.displayMetrics.density, listOf(44))
            }
            try {
                startupTasks()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Startup tasks must never abort trash purging or storage cleanup.
            }
            // Recently Deleted keeps things as long as Settings › Recently Deleted says, then they go for good (with their photos).
            runCatching {
                container.repository.purgeTrash(
                    com.jlees.mibudget.domain.Trash.purgeBefore(System.currentTimeMillis(), container.settings.current().keepDeleted.days),
                    keepIconKeys = container.pendingAdds.iconKeys(),
                )
            }
            cleanupStorage() // only at launch: nothing is using temporary files yet
        }
    }

    /** Runs on every launch (and after "Erase everything"): first-run seeding, subscription auto-logging. */
    suspend fun startupTasks() {
        val settings = container.settings.current()
        if (!settings.defaultsSeeded) {
            container.repository.seedDefaults()
            container.settings.update { it.copy(defaultsSeeded = true) }
        }
        // Gemini Nano picked but this phone no longer supports it (e.g. restored from another phone).
        if (settings.scanEngine == com.jlees.mibudget.scan.ScanEngine.GEMINI_NANO &&
            container.nanoScanner.status() == com.jlees.mibudget.scan.NanoStatus.UNSUPPORTED
        ) container.settings.update { it.copy(scanEngine = com.jlees.mibudget.scan.ScanEngine.STANDARD) }
        com.jlees.mibudget.data.FxRepository.schedule(this, container.fx.hasPack())
        com.jlees.mibudget.cloud.CloudAutoBackupJob.schedule(this, container.settings.current().autoCloudBackup)
        // Reminders, then auto-logging (so a "renews today" reminder isn't skipped when the app is
        // opened before the 9 AM check).
        RenewalReminders.runCheck(this)
    }

    /**
     * Sweeps up files nothing needs any more. Each file is normally deleted as soon as it's done
     * with; this catches what a crash, a force-stop or a dead battery left behind.
     */
    private suspend fun cleanupStorage() = kotlinx.coroutines.withContext(Dispatchers.IO) {
        // Vision AI (a downloadable scanner, removed in 1.0.0) kept its model (about 2.6 GB) and cache here: free them
        runCatching {
            listOfNotNull(getExternalFilesDir("models"), java.io.File(filesDir, "models"), java.io.File(cacheDir, "litertlm"))
                .forEach { it.deleteRecursively() }
            deleteSharedPreferences("smart_scan")
        }
        // Receipt photos no purchase/subscription uses (unfinished "resume" adds keep theirs).
        runCatching { container.repository.cleanupReceipts(keep = container.pendingAdds.receiptFiles(), before = launchedAt) }
        // Custom icon pictures nothing uses (replaced, or chosen and then not saved).
        runCatching { container.repository.cleanupIcons(keepKeys = container.pendingAdds.iconKeys(), before = launchedAt) }
        // Check splitter photos the saved split doesn't use.
        runCatching { com.jlees.mibudget.ui.tools.SplitStore(this@MiApp).cleanupPhotos(before = launchedAt) }
        // The post-erase safety copy, once its week is up (not only when Settings is opened).
        runCatching { com.jlees.mibudget.data.SafetyCopy.prune(this@MiApp) }
        // Camera captures, AI model inputs, unpacked backups.
        com.jlees.mibudget.data.TempFiles.startupCleanup(this@MiApp, launchedAt)
    }
}
