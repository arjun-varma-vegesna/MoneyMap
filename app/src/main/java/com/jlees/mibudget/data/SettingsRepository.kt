package com.jlees.mibudget.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * The settings, saved as JSON (filesDir/settings.json). Loaded once off the main thread; every change goes through
 * [update] and is written whole (to a temporary file first, so a crash mid-write can't damage it).
 */
class SettingsRepository(
    context: Context,
    /** A change couldn't be written (the phone is out of space, say): it still applies until mi. Budget closes. */
    private val onSaveFailed: () -> Unit = {},
) {
    private val file = File(context.filesDir, "settings.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val state = MutableStateFlow<AppSettings?>(null)
    private val lock = Mutex()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        io.launch {
            val loaded = if (!file.isFile) null else runCatching { decodeSettings(file.readText()) }
                // a damaged file is moved aside once so it can still be recovered without piling up copies on every launch
                .onFailure {
                    runCatching {
                        val aside = File(file.parentFile, "settings.json.broken-${System.currentTimeMillis()}")
                        if (!file.renameTo(aside)) {
                            file.copyTo(aside, overwrite = true)
                            file.delete()
                        }
                    }
                    keptAside = true
                }
                .getOrNull()
            val first = (loaded ?: AppSettings()).sanitized().migrated()
            com.jlees.mibudget.domain.Money.currencyCode = first.currency // before anything shows an amount
            com.jlees.mibudget.domain.Money.hideAmounts = first.hideAmounts
            state.compareAndSet(null, first)
        }
    }

    /** Decodes JSON, treating a missing `settingsVersion` key as version 0 so migrations still run on legacy files. */
    internal fun decodeSettings(raw: String): AppSettings {
        val elem = json.parseToJsonElement(raw)
        val normalized = if (elem is JsonObject && "settingsVersion" !in elem) {
            JsonObject(elem + ("settingsVersion" to JsonPrimitive(0)))
        } else elem
        return json.decodeFromJsonElement(AppSettings.serializer(), normalized)
    }

    /** True when the saved settings couldn't be read this launch and were kept aside (the defaults apply). */
    @Volatile var keptAside = false
        private set

    /** The settings, once loaded. */
    val settings = state.filterNotNull()

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        // Run inside the repository's own app-lifetime scope so popping a screen (e.g. Currency / Walkthrough) never
        // cancels flushing settings.json to disk.
        io.async {
            lock.withLock {
                val next = transform(current()).sanitized()
                com.jlees.mibudget.domain.Money.currencyCode = next.currency
                com.jlees.mibudget.domain.Money.hideAmounts = next.hideAmounts
                state.value = next
                // A failed save never crashes whoever changed a setting (a toggle, a search, the reminder job): it says so instead
                runCatching { writeAtomically(file, json.encodeToString(AppSettings.serializer(), next)) }
                    .onFailure { onSaveFailed() }
            }
        }.await()
    }

    suspend fun sentReminders(): Set<String> = current().sentReminders

    /** Keeps the set small: only the most recent 300 keys matter. */
    suspend fun markRemindersSent(keys: Collection<String>) {
        if (keys.isNotEmpty()) update { it.copy(sentReminders = (it.sentReminders + keys).toList().takeLast(300).toSet()) }
    }

    suspend fun sentBudgetAlerts(): Set<String> = current().sentBudgetAlerts

    suspend fun markBudgetAlertsSent(keys: Collection<String>) {
        if (keys.isNotEmpty()) update { it.copy(sentBudgetAlerts = (it.sentBudgetAlerts + keys).toList().takeLast(300).toSet()) }
    }

    /** Remembers a search typed in the Pill (newest first; at most 10), when Recent Searches is on. */
    suspend fun rememberSearch(q: String) {
        val t = q.trim()
        if (t.length < 2) return
        update { s -> if (!s.recentSearches) s else s.copy(searchHistory = (listOf(t) + s.searchHistory.filter { !it.equals(t, true) }).take(AppSettings.MAX_SEARCHES)) }
    }

    suspend fun forgetSearch(q: String) = update { s -> s.copy(searchHistory = s.searchHistory - q) }
}

