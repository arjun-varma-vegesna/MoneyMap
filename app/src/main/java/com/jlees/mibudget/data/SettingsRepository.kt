package com.jlees.mibudget.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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
            val loaded = if (!file.exists()) null else runCatching { json.decodeFromString<AppSettings>(file.readText()) }
                // a damaged file is kept aside (the next save would overwrite it), so it can still be recovered, and the
                // app says so once
                .onFailure {
                    runCatching { file.copyTo(File(file.parentFile, "settings.json.broken-${System.currentTimeMillis()}")) }
                    keptAside = true
                }
                .getOrNull()
            val first = (loaded ?: AppSettings()).sanitized().migrated()
            com.jlees.mibudget.domain.Money.currencyCode = first.currency // before anything shows an amount
            state.compareAndSet(null, first)
        }
    }

    /** True when the saved settings couldn't be read this launch and were kept aside (the defaults apply). */
    @Volatile var keptAside = false
        private set

    /** The settings, once loaded. */
    val settings = state.filterNotNull()

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) = lock.withLock {
        val next = transform(current())
        com.jlees.mibudget.domain.Money.currencyCode = next.currency
        state.value = next
        // A failed save never crashes whoever changed a setting (a toggle, a search, the reminder job): it says so instead
        withContext(Dispatchers.IO) { runCatching { writeAtomically(file, json.encodeToString(AppSettings.serializer(), next)) } }
            .onFailure { onSaveFailed() }
    }

    suspend fun sentReminders(): Set<String> = current().sentReminders

    /** Keeps the set small: only the most recent 300 keys matter. */
    suspend fun markRemindersSent(keys: Collection<String>) {
        if (keys.isNotEmpty()) update { it.copy(sentReminders = (it.sentReminders + keys).toList().takeLast(300).toSet()) }
    }

    /** Remembers a search typed in the Pill (newest first; at most 10), when Recent Searches is on. */
    suspend fun rememberSearch(q: String) {
        val t = q.trim()
        if (t.length < 2) return
        update { s -> if (!s.recentSearches) s else s.copy(searchHistory = (listOf(t) + s.searchHistory.filter { !it.equals(t, true) }).take(AppSettings.MAX_SEARCHES)) }
    }

    suspend fun forgetSearch(q: String) = update { s -> s.copy(searchHistory = s.searchHistory - q) }
}

