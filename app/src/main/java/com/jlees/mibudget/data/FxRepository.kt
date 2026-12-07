package com.jlees.mibudget.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import android.content.Context
import com.jlees.mibudget.MiApp
import com.jlees.mibudget.domain.FxTable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Exchange rates for the currency converter.
 *
 *  • Built in: a snapshot of ~160 currencies ships inside the app (assets/fx_rates.json, refresh it
 *    with `./gradlew :app:fetchFxRates`). By default that's all the converter uses — it never goes
 *    online for rates.
 *  • Optional "daily updates" pack (Settings → Tools): downloads today's rates (~10 KB) and keeps
 *    them up to date once a day whenever the phone is online. Delete it to go back to the built-in
 *    rates.
 *
 * Rates come from Frankfurter (frankfurter.dev): free, no account or key, data from the European
 * Central Bank and other central banks. The request carries no personal data.
 */
class FxRepository(private val context: Context) {
    private val pack get() = File(context.filesDir, "fx/rates.json")
    private val packLock = Mutex()
    @Volatile private var packGeneration = 0L

    enum class Source { BUILT_IN, PACK }

    data class Rates(val table: FxTable, val source: Source, val fetchedAt: Long?)

    @Volatile private var builtInCache: FxTable? = null

    /** The rates that ship with the app. */
    suspend fun builtIn(): FxTable = withContext(Dispatchers.IO) {
        builtInCache ?: (runCatching {
            context.assets.open("fx_rates.json").bufferedReader().use { FxTable.parse(it.readText()) }
        }.getOrNull() ?: FxTable("EUR", "", mapOf("USD" to 1.13))).also { builtInCache = it }
    }

    fun hasPack(): Boolean = pack.isFile

    /** What the converter uses: the update pack if it's installed and readable, otherwise the built-in rates. */
    suspend fun current(): Rates = withContext(Dispatchers.IO) {
        if (pack.isFile) {
            runCatching { FxTable.parse(pack.readText()) }.getOrNull()?.let {
                return@withContext Rates(it, Source.PACK, pack.lastModified())
            }
        }
        Rates(builtIn(), Source.BUILT_IN, null)
    }

    /** Installs or updates the daily-updates pack. Throws with a readable message on failure. */
    suspend fun downloadPack(): Rates = withContext(Dispatchers.IO) {
        val gen = packGeneration
        // v2 covers ~160 currencies; v1 (ECB's ~30) is the fallback.
        val text = try {
            get("https://api.frankfurter.dev/v2/rates")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            try {
                get("https://api.frankfurter.dev/v1/latest")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                throw IllegalStateException("Couldn't download rates — check your connection")
            }
        }
        val table = FxTable.parse(text) ?: throw IllegalStateException("The rate service sent something unexpected")
        packLock.withLock {
            // If the user deleted the pack while this download was in flight, don't resurrect it or re-enable daily polling.
            if (packGeneration != gen) throw CancellationException("Rate pack was removed during download")
            writeAtomically(pack, text)
            schedule(context, true)
            Rates(table, Source.PACK, pack.lastModified())
        }
    }

    /** Removes the pack and stops the daily updates; the built-in rates are used again. */
    suspend fun deletePack() = withContext(Dispatchers.IO) {
        packLock.withLock {
            packGeneration++
            schedule(context, false)
            pack.delete()
            pack.parentFile?.listFiles()?.filter { it.name.startsWith("rates.json") && it.name.endsWith(".tmp") }?.forEach { it.delete() }
            // Leftover from an earlier version that kept a temporary copy.
            File(context.cacheDir, "fx").deleteRecursively()
        }
        Unit
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "mi. Budget (Android)")
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val out = ByteArrayOutputStream()
            conn.inputStream.use { copyCapped(it, out, MAX_RESPONSE_BYTES, "Rate response too large") }
            return out.toString(Charsets.UTF_8.name())
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 1L * 1024 * 1024
        private const val JOB_DAILY = 1001
        private const val JOB_RETRY = 1002

        /**
         * Daily refresh while the pack is installed, as a JobScheduler job (about every 24 hours, with 2 hours of
         * flex so Android can batch it). No "needs network" constraint on purpose: that requires the network-state
         * permission, which mi. Budget doesn't have — and asking for it is what crashed an earlier version. An offline
         * run retries once 30 minutes later, then waits a day. Launch schedules it again (it isn't kept over a reboot,
         * which would need the boot permission).
         */
        fun schedule(context: Context, on: Boolean) {
            runCatching {
                val js = context.getSystemService(android.app.job.JobScheduler::class.java) ?: return
                if (!on) { js.cancel(JOB_DAILY); js.cancel(JOB_RETRY); return }
                if (js.getPendingJob(JOB_DAILY) != null) return // already scheduled: keep its timing
                js.schedule(
                    android.app.job.JobInfo.Builder(JOB_DAILY, android.content.ComponentName(context, FxRatesJob::class.java))
                        .setPeriodic(TimeUnit.HOURS.toMillis(24), TimeUnit.HOURS.toMillis(2))
                        .build()
                )
            }
        }

        /** One more try, 30 minutes after a daily run that couldn't download (offline, say). */
        internal fun scheduleRetry(context: Context) {
            runCatching {
                context.getSystemService(android.app.job.JobScheduler::class.java)?.schedule(
                    android.app.job.JobInfo.Builder(JOB_RETRY, android.content.ComponentName(context, FxRatesJob::class.java))
                        .setMinimumLatency(TimeUnit.MINUTES.toMillis(30))
                        .setOverrideDeadline(TimeUnit.MINUTES.toMillis(90))
                        .build()
                )
            }
        }

        internal fun isDaily(jobId: Int) = jobId == JOB_DAILY
    }
}

/**
 * Refreshes the daily-updates pack (if it's installed). onStartJob returns at once and the download runs on the app's
 * background scope; a failed daily run gets one retry (scheduleRetry), a failed retry waits for tomorrow.
 */
class FxRatesJob : android.app.job.JobService() {
    private val works = ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: android.app.job.JobParameters): Boolean {
        val container = (application as MiApp).container
        works.put(params.jobId, container.appScope.launch {
            try {
                val fx = container.fx
                val ok = if (!fx.hasPack()) true else try {
                    fx.downloadPack()
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (!ok && FxRepository.isDaily(params.jobId)) FxRepository.scheduleRetry(applicationContext)
                jobFinished(params, false)
            } finally {
                works.remove(params.jobId)
            }
        })?.cancel()
        return true
    }

    override fun onStopJob(params: android.app.job.JobParameters): Boolean {
        works.remove(params.jobId)?.cancel()
        return false
    }
}
