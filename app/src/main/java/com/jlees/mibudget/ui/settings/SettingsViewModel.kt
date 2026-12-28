package com.jlees.mibudget.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jlees.mibudget.MiApp
import com.jlees.mibudget.data.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import com.jlees.mibudget.reminders.RenewalReminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import com.jlees.mibudget.scan.NanoStatus
import com.jlees.mibudget.scan.ScanEngine
import kotlinx.coroutines.withContext


data class DataCounts(val categories: Int = 0, val purchases: Int = 0, val subscriptions: Int = 0)

/** One row in Settings → Scanner. */
data class EngineRow(
    val engine: ScanEngine,
    /** Gemini Nano only. */
    val nano: NanoStatus? = null,
    /** Gemini Nano only: why Android couldn't be asked, while [nano] is UNKNOWN. */
    val problem: com.jlees.mibudget.scan.NanoProblem? = null,
) {
    val ready: Boolean
        get() = when (engine) {
            ScanEngine.STANDARD -> true
            // Selectable once the phone supports it; if Android still has to fetch it, selecting starts that. While
            // Android couldn't be asked, tapping it asks again.
            ScanEngine.GEMINI_NANO -> nano != null && nano != NanoStatus.UNSUPPORTED
        }
}

/** The automatic copy taken right before "Erase all data". */
data class SafetyBackupInfo(val label: String, val daysLeft: Int)

class SettingsViewModel(private val app: MiApp) : ViewModel() {
    private val c = app.container

    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    // A Channel keeps messages until the screen reads them — e.g. "Exported 120 records" arriving
    // while you're on another tab is shown when you come back instead of being dropped.
    // Each message carries whether it's good news that finished at once (the notice shows a ✓ for those only).
    private val messageQueue = kotlinx.coroutines.channels.Channel<Pair<String, Boolean>>(kotlinx.coroutines.channels.Channel.BUFFERED)
    val messages: kotlinx.coroutines.flow.Flow<Pair<String, Boolean>> = messageQueue.receiveAsFlow()

    /** A notice for the screen: short, past tense, never a raw error. [done] = good news, finished (a ✓). */
    private suspend fun say(text: String, done: Boolean = false) = messageQueue.send(text to done)

    val counts: StateFlow<DataCounts> = combine(c.repository.categories, c.repository.purchases, c.repository.subscriptions) { a, b, s ->
        DataCounts(a.size, b.size, s.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DataCounts())

    /** (brands, with logos) for About's credit, counted in the background: the catalog may not be read in yet. */
    val brandStats: kotlinx.coroutines.flow.StateFlow<Pair<Int, Int>?> = kotlinx.coroutines.flow.flow { emit(c.brands.all.size to c.brands.withIcons.size) }
        .flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Lazily, null)

    private val safetyFile = com.jlees.mibudget.data.SafetyCopy.file(app)
    private val _safety = MutableStateFlow<SafetyBackupInfo?>(null)
    val safetyBackup: StateFlow<SafetyBackupInfo?> = _safety

    private val _engines = MutableStateFlow(listOf(EngineRow(ScanEngine.STANDARD)))
    val engines: StateFlow<List<EngineRow>> = _engines
    val nanoMessage = MutableStateFlow<String?>(null)
    /** Null until checked. */
    val nanoSupported = MutableStateFlow<Boolean?>(null)

    private suspend fun refreshEngines() {
        val checked = c.nanoScanner.status()
        // Couldn't tell this time: keep showing what we knew.
        val nano = if (checked == NanoStatus.UNKNOWN) {
            _engines.value.firstOrNull { it.engine == ScanEngine.GEMINI_NANO }?.nano
                ?: if (nanoSupported.value == false) NanoStatus.UNSUPPORTED else NanoStatus.UNKNOWN
        } else checked
        // Lost support for sure (e.g. restored to another phone): fall back to Standard.
        if (nano == NanoStatus.UNSUPPORTED && settings.value.scanEngine == ScanEngine.GEMINI_NANO) {
            c.settings.update { it.copy(scanEngine = ScanEngine.STANDARD) }
        }
        if (nano != NanoStatus.UNKNOWN) nanoSupported.value = nano != NanoStatus.UNSUPPORTED
        _engines.value = ScanEngine.entries.mapNotNull { e ->
            when (e) {
                ScanEngine.STANDARD -> EngineRow(e)
                // Detected automatically: left out only where Android says the phone can't run it. While Android
                // couldn't be asked, it's listed with that said, rather than silently missing.
                ScanEngine.GEMINI_NANO -> if (nano == NanoStatus.UNSUPPORTED) null
                    else EngineRow(e, nano = nano, problem = if (nano == NanoStatus.UNKNOWN) c.nanoScanner.problem else null)
            }
        }
    }

    init {
        viewModelScope.launch { refreshEngines() }
    }

    /**
     * Keeps the scanner rows fresh (Gemini Nano's setup) — the screen runs this only while the
     * Scanner page is showing, so nothing polls in the background.
     */
    suspend fun watchEngines() {
        while (true) {
            refreshEngines()
            val busy = _engines.value.any { it.nano == NanoStatus.DOWNLOADING }
            kotlinx.coroutines.delay(if (busy) 1_000 else 4_000)
        }
    }

    /** One refresh, e.g. when another Settings page opens. */
    fun refreshEnginesNow() = viewModelScope.launch { refreshEngines() }

    fun selectEngine(e: ScanEngine) {
        // Android couldn't be asked about Gemini Nano: tapping it asks again instead of choosing it
        if (e == ScanEngine.GEMINI_NANO && _engines.value.any { it.engine == e && it.nano == NanoStatus.UNKNOWN }) { refreshEnginesNow(); return }
        update { it.copy(scanEngine = e) }
        // Gemini Nano supported but not on the phone yet: ask Android to fetch it now.
        if (e == ScanEngine.GEMINI_NANO && _engines.value.any { it.engine == e && it.nano == NanoStatus.NEEDS_DOWNLOAD }) downloadNano()
    }

    /** Asks the phone (AICore) to fetch Gemini Nano. */
    // Runs in the app's scope so leaving Settings doesn't stop the download.
    fun downloadNano() {
        // One request at a time: tapping again while Android is fetching it doesn't start another.
        if (nanoJob?.isActive == true) return
        val vmRef = java.lang.ref.WeakReference(this)
        nanoJob = c.appScope.launch {
            try {
                c.nanoScanner.download().collect { msg -> vmRef.get()?.nanoMessage?.value = msg }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                vmRef.get()?.nanoMessage?.value = "Couldn't start the download"
            }
            vmRef.get()?.refreshEngines()
        }
    }

    private companion object {
        /** Shared by every Settings screen instance, since the download outlives them. */
        @Volatile var nanoJob: kotlinx.coroutines.Job? = null
        @Volatile var dataJob: kotlinx.coroutines.Job? = null
    }

    init {
        viewModelScope.launch(Dispatchers.IO) { _safety.value = safetyInfo() }
    }

    /** How many things are in Recently Deleted. */
    val trashCount: StateFlow<Int> = combine(c.repository.deletedPurchases, c.repository.deletedSubscriptions) { p, s -> p.size + s.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Saved › Empty Recently Deleted (asked first: it can't be undone). */
    fun emptyTrash() = c.appScope.launch {
        c.repository.purgeTrash(before = Long.MAX_VALUE, keepIconKeys = c.pendingAdds.iconKeys())
        say("Emptied Recently Deleted")
    }

    /**
     * Saved › Keep Deleted Items. A shorter time that would delete things already in Recently Deleted asks first ([ask]
     * gets how many); otherwise it's just set.
     */
    fun chooseKeepDeleted(k: com.jlees.mibudget.data.KeepDeleted, ask: (Int) -> Unit) = viewModelScope.launch {
        val n = if (k.days >= settings.value.keepDeleted.days) 0
        else c.repository.trashCountBefore(com.jlees.mibudget.domain.Trash.purgeBefore(System.currentTimeMillis(), k.days))
        if (n == 0) c.settings.update { it.copy(keepDeleted = k) } else ask(n)
    }

    /** The shorter time, confirmed: set, and what's been in Recently Deleted longer goes now (not at the next launch). */
    fun shortenKeepDeleted(k: com.jlees.mibudget.data.KeepDeleted) = c.appScope.launch {
        c.settings.update { it.copy(keepDeleted = k) }
        val n = c.repository.purgeTrash(
            before = com.jlees.mibudget.domain.Trash.purgeBefore(System.currentTimeMillis(), k.days),
            keepIconKeys = c.pendingAdds.iconKeys(),
        )
        say("Deleted ${com.jlees.mibudget.domain.plural(n, "item")} for good")
    }

    /** Backup & Reset › Reset All Settings: defaults again; purchases and everything else stay. */
    fun resetSettings() = viewModelScope.launch { c.settings.update { it.reset() }; say("Reset all settings") }

    private fun safetyInfo(): SafetyBackupInfo? = com.jlees.mibudget.data.SafetyCopy.info(app)?.let { (made, left) ->
        SafetyBackupInfo(made.format(java.time.format.DateTimeFormatter.ofPattern("MMM d")), left)
    }

    /** Settings › Backup & Reset › Delete Safety Copy: you're sure about the wipe. */
    fun deleteSafetyBackup() = viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) { com.jlees.mibudget.data.SafetyCopy.delete(app) }
        _safety.value = withContext(Dispatchers.IO) { safetyInfo() }
        say(if (ok) "Deleted the safety copy" else "Couldn't delete the safety copy")
    }

    fun update(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { c.settings.update(transform) }

    fun exportFileName() = c.backup.suggestedFileName()
    fun exportExcelFileName() = com.jlees.mibudget.domain.DataExport.suggestedFileName("xlsx")
    fun exportCsvFileName() = com.jlees.mibudget.domain.DataExport.suggestedFileName("csv")
    fun exportQifFileName() = com.jlees.mibudget.domain.DataExport.suggestedFileName("qif")

    fun export(uri: Uri) = viewModelScope.launch {
        try {
            val count = c.backup.export(uri)
            say("Exported $count records", done = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            say("Couldn't export your data")
        }
    }

    /** Exports ALL data types (Purchases, Income/Salary, Borrows & Lends, Loans, Subscriptions) to a multi-sheet Excel (.xlsx) workbook. */
    fun exportExcel(uri: Uri) = viewModelScope.launch {
        try {
            val count = withContext(Dispatchers.IO) {
                val purchases = c.repository.allPurchases()
                val tree = com.jlees.mibudget.domain.CategoryTree(c.repository.allCategories())
                val incomes = c.repository.allIncomes()
                val debts = c.repository.allDebts()
                val loans = c.repository.allLoans()
                val subs = c.repository.allSubscriptions()
                val bytes = com.jlees.mibudget.domain.UniversalSpreadsheetIO.exportAllToXlsx(
                    purchases, tree, incomes, debts, loans, subs, c.settings.current().currency,
                )
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                } ?: throw java.io.IOException("Couldn't open file")
                purchases.size + incomes.size + debts.size + loans.size + subs.size
            }
            say("Exported $count records to Excel (.xlsx)", done = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            say("Couldn't export Excel file")
        }
    }

    /** Exports ALL data types (Purchases, Income/Salary, Borrows & Lends, Loans, Subscriptions) as formula-safe CSV. */
    fun exportCsv(uri: Uri) = viewModelScope.launch {
        try {
            val count = withContext(Dispatchers.IO) {
                val purchases = c.repository.allPurchases()
                val tree = com.jlees.mibudget.domain.CategoryTree(c.repository.allCategories())
                val incomes = c.repository.allIncomes()
                val debts = c.repository.allDebts()
                val loans = c.repository.allLoans()
                val subs = c.repository.allSubscriptions()
                val csv = com.jlees.mibudget.domain.UniversalSpreadsheetIO.exportAllToCsv(
                    purchases, tree, incomes, debts, loans, subs, c.settings.current().currency,
                )
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                } ?: throw java.io.IOException("Couldn't open file")
                purchases.size + incomes.size + debts.size + loans.size + subs.size
            }
            say("Exported $count records to CSV", done = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            say("Couldn't export CSV")
        }
    }

    /** Imports Purchases, Income/Salary, Borrows & Lends, and Loans from an Excel (.xlsx) or CSV (.csv) file. */
    fun importSpreadsheet(uri: Uri) = viewModelScope.launch {
        try {
            val bundle = withContext(Dispatchers.IO) {
                val name = runCatching {
                    app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cur -> if (cur.moveToFirst()) cur.getString(0) else null }
                }.getOrNull()
                val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    com.jlees.mibudget.data.copyCapped(input, out, 25L * 1024 * 1024, "File is too large to import")
                    out.toByteArray()
                } ?: throw java.io.IOException("Couldn't open file")
                val parsed = com.jlees.mibudget.domain.UniversalSpreadsheetIO.parseExcelOrCsv(
                    bytes, name, c.settings.current().currency,
                )
                if (parsed.totalCount > 0) {
                    c.repository.runInTransaction {
                        // Resolve or create categories for imported purchases (supports "Groceries" or "Food > Groceries").
                        val existingCats = c.repository.allCategories().toMutableList()
                        suspend fun resolveCategoryId(rawPath: String?): String? {
                            val clean = rawPath?.trim().orEmpty()
                            if (clean.isEmpty()) return null
                            val parts = clean.split(">").map { it.trim() }.filter { it.isNotEmpty() }
                            if (parts.isEmpty()) return null
                            // First try exact leaf match when single segment
                            if (parts.size == 1) {
                                existingCats.firstOrNull { it.name.equals(parts[0], ignoreCase = true) }?.let { return it.id }
                            }
                            var parentId: String? = null
                            for (segment in parts) {
                                val found = existingCats.firstOrNull {
                                    it.parentId == parentId && it.name.equals(segment, ignoreCase = true)
                                } ?: existingCats.firstOrNull {
                                    parts.size == 1 && it.name.equals(segment, ignoreCase = true)
                                }
                                if (found != null) {
                                    parentId = found.id
                                } else {
                                    val created = com.jlees.mibudget.data.db.CategoryEntity(
                                        name = segment,
                                        parentId = parentId,
                                        sortOrder = existingCats.size,
                                    )
                                    c.repository.saveCategory(created)
                                    existingCats += created
                                    parentId = created.id
                                }
                            }
                            return parentId
                        }

                        for (p in parsed.purchases) {
                            val catId = resolveCategoryId(parsed.purchaseCategories[p.id])
                            c.repository.savePurchase(if (catId != null) p.copy(categoryId = catId) else p)
                        }
                        parsed.incomes.forEach { c.repository.saveIncome(it) }
                        parsed.debts.forEach { c.repository.saveDebt(it) }
                        parsed.loans.forEach { c.repository.saveLoan(it) }
                    }
                }
                parsed
            }
            if (bundle.totalCount == 0) {
                say("No recognizable rows found in that file")
            } else {
                val parts = buildList {
                    if (bundle.purchases.isNotEmpty()) add("${bundle.purchases.size} purchases")
                    if (bundle.incomes.isNotEmpty()) add("${bundle.incomes.size} incomes")
                    if (bundle.debts.isNotEmpty()) add("${bundle.debts.size} borrows")
                    if (bundle.loans.isNotEmpty()) add("${bundle.loans.size} loans")
                }.joinToString(", ")
                say("Imported $parts", done = true)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            say("Couldn't import that Excel/CSV file")
        }
    }

    /** Exports all active purchases as QIF (Quicken Interchange Format) for YNAB, Actual Budget, GnuCash & Firefly III. */
    fun exportQif(uri: Uri) = viewModelScope.launch {
        try {
            val count = withContext(Dispatchers.IO) {
                val purchases = c.repository.allPurchases()
                val tree = com.jlees.mibudget.domain.CategoryTree(c.repository.allCategories())
                val qif = com.jlees.mibudget.domain.DataExport.toQif(purchases, tree, c.settings.current().currency)
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(qif.toByteArray(Charsets.UTF_8))
                } ?: throw java.io.IOException("Couldn't open file")
                purchases.size
            }
            say("Exported ${com.jlees.mibudget.domain.plural(count, "purchase")} to QIF", done = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            say("Couldn't export QIF")
        }
    }

    fun checkRemindersNow() {
        RenewalReminders.checkNow(app)
    }

    // ---------------------------------------------------------------- tools: currency rates

    /** The rates the converter uses (built in, or the daily-updates pack). */
    val fxInfo = MutableStateFlow<com.jlees.mibudget.data.FxRepository.Rates?>(null)
    val fxBusy = MutableStateFlow(false)

    fun loadFxInfo() = viewModelScope.launch {
        fxInfo.value = try { c.fx.current() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { null }
    }

    /** Download (or update) the daily-updates pack. */
    fun downloadFxPack() = viewModelScope.launch {
        if (fxBusy.value) return@launch
        fxBusy.value = true
        try {
            val it = c.fx.downloadPack()
            fxInfo.value = it
            say("Rates updated to ${fxDate(it.table.date)}", done = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            say("Couldn't download rates")
        } finally {
            fxBusy.value = false
        }
    }

    fun deleteFxPack() = viewModelScope.launch {
        try { c.fx.deletePack() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) {}
        fxInfo.value = try { c.fx.current() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { null }
        say("Using the built-in rates")
    }


    fun restoreSafetyBackup() {
        if (dataJob?.isActive == true) return
        val vmRef = java.lang.ref.WeakReference(this)
        dataJob = c.appScope.launch {
            try {
                val loaded = c.backup.load(Uri.fromFile(safetyFile))
                val r = try {
                    // Exactly as it was: original ids, icons and colors, no merging with the new defaults.
                    c.backup.restoreExact(loaded)
                } finally {
                    withContext(Dispatchers.IO) { loaded.release() }
                }
                withContext(Dispatchers.IO) { com.jlees.mibudget.data.SafetyCopy.delete(app) }
                vmRef.get()?._safety?.value = null
                val msg = "Restored ${r.purchasesAdded} purchases and ${r.subscriptionsAdded} subscriptions"
                vmRef.get()?.say(msg, done = true) ?: com.jlees.mibudget.ui.common.Notices.show(msg, done = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                val msg = "Couldn't restore the safety copy"
                vmRef.get()?.say(msg) ?: com.jlees.mibudget.ui.common.Notices.show(msg)
            }
        }
    }

    fun eraseAll() {
        if (dataJob?.isActive == true) return
        val vmRef = java.lang.ref.WeakReference(this)
        dataJob = c.appScope.launch {
            // Safety net: write to a temp file and commit atomically so an existing safety copy is never corrupted.
            val tmp = withContext(Dispatchers.IO) { com.jlees.mibudget.data.SafetyCopy.tempFile(app) }
            try {
                c.backup.export(Uri.fromFile(tmp))
                withContext(Dispatchers.IO) { com.jlees.mibudget.data.SafetyCopy.commit(app, tmp) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(Dispatchers.IO) { tmp.delete() }
                throw e
            } catch (_: Throwable) {
                withContext(Dispatchers.IO) { tmp.delete() }
                val msg = "Nothing was wiped: couldn't make a safety copy"
                vmRef.get()?.say(msg) ?: com.jlees.mibudget.ui.common.Notices.show(msg)
                return@launch
            }
            vmRef.get()?._safety?.value = withContext(Dispatchers.IO) { safetyInfo() }
            c.repository.eraseEverything()
            // Their photos were just erased too, so unfinished adds can't be resumed any more.
            com.jlees.mibudget.scan.ScanKind.entries.forEach { c.pendingAdds.clear(it, deleteReceipt = false) }
            // and the settings: the app starts fresh (but the walkthrough and What's New aren't shown again)
            c.settings.update { it.reset().copy(defaultsSeeded = false, searchHistory = emptyList()) }
            app.startupTasks() // re-seed default categories
            val msg = "Wiped all data"
            vmRef.get()?.say(msg) ?: com.jlees.mibudget.ui.common.Notices.show(msg)
        }
    }
}
